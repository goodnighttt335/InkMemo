import { createHash, randomUUID } from 'node:crypto'
import { gzipSync, gunzipSync } from 'node:zlib'
import { AudioPack, clips, encodeAudioZip, MAX_PACK, mergeClips, names, newAudioZip, parseAudioZip } from './audioPack'
import { core, fromJson } from './core'
import { DesktopStore } from './store'
import { WebDav } from './webdav'

const JSON_LIMIT = 32 * 1024 * 1024
const CATALOG = 'catalog.json.gz'
const PROGRESS = 'progress.json.gz'
const PACK = 'word-audio.zip'
const MANIFEST = 'audio-manifest.json.gz'
const SUBFOLDER = 'audio-packs'
const utf8 = new TextDecoder('utf-8', { fatal: true })
interface Split { catalog: string; progress: string; hash: string }
interface Merge extends Split { library: string; added: number; updated: number; writeCatalog: boolean; writeProgress: boolean }
interface Pack { file: string; size: number; entries: string[] }

function unpack(bytes: Buffer, fields: string[]): string {
  const json = utf8.decode(gunzipSync(bytes, { maxOutputLength: JSON_LIMIT }))
  const data = fromJson<Record<string, unknown>>(json)
  if (data?.version !== 1 || !fields.every((key) => Array.isArray(data[key]))) throw new Error('远端同步文件格式无效。')
  return json
}
const signature = (entries: string[]) => createHash('sha256').update([...entries].sort().join('\n')).digest('hex')

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

function transferNote(downloaded: number, uploaded: number): string {
  const parts: string[] = []
  if (downloaded > 0) parts.push(`下载 ${formatBytes(downloaded)}`)
  if (uploaded > 0) parts.push(`上传 ${formatBytes(uploaded)}`)
  return parts.length ? parts.join(' · ') : '无传输（已最新）'
}

export async function syncLibrary(store: DesktopStore, dav: WebDav) {
  const original = store.library
  const local = fromJson<Split>(core.splitLibrary(original))
  const checkpoint = store.settings.catalog
  const catalog = await dav.read(CATALOG, JSON_LIMIT, checkpoint?.hash === local.hash ? checkpoint.etag : undefined)
  const progress = await dav.read(PROGRESS, JSON_LIMIT)
  const legacy = catalog ? null : await dav.read('library.json', JSON_LIMIT)
  const downloaded = (catalog?.body?.length ?? 0) + (progress?.body?.length ?? 0) + (legacy?.body?.length ?? 0)
  const remoteCatalog = catalog?.body ? unpack(catalog.body, ['cards', 'decks', 'folders']) : catalog ? local.catalog : null
  const remoteProgress = progress?.body ? unpack(progress.body, ['entries']) : null
  const oldLibrary = legacy?.body ? utf8.decode(legacy.body) : null
  const next = fromJson<Merge>(core.mergeSplitLibrary(original, remoteCatalog, remoteProgress, oldLibrary))
  if (!catalog) await dav.ensureFolder()
  let uploaded = 0
  if (next.writeProgress) {
    const body = gzipSync(next.progress)
    uploaded += body.length
    await dav.write(PROGRESS, body, progress)
  }
  let saved: { etag: string | null } | null = catalog
  if (next.writeCatalog) {
    const body = gzipSync(next.catalog)
    uploaded += body.length
    saved = await dav.write(CATALOG, body, catalog)
  }
  const applied = original === store.library ? next : fromJson<Merge>(
    core.mergeSplitLibrary(store.library, remoteCatalog, remoteProgress, oldLibrary),
  )
  store.setLibrary(applied.library)
  store.setSettings({ ...store.settings, catalog: saved?.etag ? { hash: next.hash, etag: saved.etag } : undefined })
  return `词库同步完成 · 新增 ${applied.added} 张 · 更新 ${applied.updated} 张 · ${transferNote(downloaded, uploaded)}`
}

export async function syncAudio(store: DesktopStore, audio: AudioPack, dav: WebDav) {
  const manifest = await dav.read(MANIFEST, JSON_LIMIT)
  let pulled = 0
  let pushed = 0
  let downloaded = manifest?.body?.length ?? 0
  let uploaded = 0
  if (manifest?.body) {
    const { packs } = fromJson<{ packs: Pack[] }>(unpack(manifest.body, ['packs']))
    const known = new Set(names(audio.open()))
    const remoteEntries = new Set<string>()
    const observed: Record<string, string[]> = {}
    for (const pack of packs) {
      if (!/^[a-zA-Z0-9_-]+\.zip$/.test(pack.file) || !Number.isSafeInteger(pack.size) || pack.size < 1 ||
          !Array.isArray(pack.entries) || pack.entries.some((name) => !/^words\/[a-f0-9]{64}\.mp3$/.test(name))) {
        throw new Error('远端音频包清单格式无效。')
      }
      const verified = store.settings.observedAudioPacks?.[pack.file]
      const expected = verified ?? pack.entries
      if (expected.every((name) => known.has(name))) {
        for (const name of expected) remoteEntries.add(name)
        if (verified) observed[pack.file] = verified
        continue
      }
      const download = await dav.read(`${SUBFOLDER}/${pack.file}`, MAX_PACK)
      if (!download?.body) throw new Error(`远端分包 ${pack.file} 不存在。`)
      downloaded += download.body.length
      const zip = parseAudioZip(download.body)
      const entries = new Set(names(zip))
      if (entries.size === 0 && pack.entries.length !== 0) throw new Error('音频分包和远端清单不匹配。')
      if (entries.size !== pack.entries.length || pack.entries.some((name) => !entries.has(name))) {
        observed[pack.file] = [...entries]
      }
      pulled += audio.merge(clips(zip, known))
      for (const name of entries) {
        known.add(name)
        remoteEntries.add(name)
      }
    }
    const delta = newAudioZip()
    pushed = mergeClips(delta, clips(audio.open(), remoteEntries))
    if (pushed) {
      await dav.ensureFolder([SUBFOLDER])
      const file = `pack-${randomUUID()}.zip`
      const buffer = encodeAudioZip(delta)
      uploaded += buffer.length
      await dav.write(`${SUBFOLDER}/${file}`, buffer, null)
      const entry = { file, size: buffer.length, entries: names(delta) }
      const manifestBody = gzipSync(JSON.stringify({ version: 1, packs: [...packs, entry] }))
      uploaded += manifestBody.length
      await dav.write(MANIFEST, manifestBody, manifest)
    }
    store.setSettings({ ...store.settings, observedAudioPacks: observed })
  } else {
    const checkpoint = store.settings.audio
    const unchanged = checkpoint?.hash === signature(names(audio.open()))
    const download = await dav.read(PACK, MAX_PACK, unchanged ? checkpoint?.etag : undefined)
    if (download?.body === null) return '离线录音已同步 · 远端音频包未变化'
    downloaded += download?.body?.length ?? 0
    const remote = download?.body ? parseAudioZip(download.body) : newAudioZip()
    pulled = audio.merge(clips(remote, new Set(names(audio.open()))))
    pushed = mergeClips(remote, clips(audio.open(), new Set(names(remote))))
    if (pushed && !download) await dav.ensureFolder()
    let saved: { etag: string | null } | null = download
    if (pushed) {
      const body = encodeAudioZip(remote)
      uploaded += body.length
      saved = await dav.write(PACK, body, download)
    }
    store.setSettings({ ...store.settings, observedAudioPacks: undefined,
      audio: saved?.etag ? { etag: saved.etag, hash: signature(names(remote)) } : undefined })
  }
  return `离线录音同步完成 · 下载 ${pulled} 条 · 上传 ${pushed} 条 · ${transferNote(downloaded, uploaded)}`
}
