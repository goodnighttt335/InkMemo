import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { gunzipSync, gzipSync } from 'node:zlib'
import AdmZip from 'adm-zip'
import initSqlJs from 'sql.js'
import { afterEach, expect, test } from 'vitest'
import { AudioPack, names, newAudioZip } from '../src/main/audioPack'
import { core, fromJson } from '../src/main/core'
import { Importer } from '../src/main/importer'
import { DesktopStore } from '../src/main/store'
import { syncAudio, syncLibrary } from '../src/main/sync'
import { WebDav } from '../src/main/webdav'

const dirs: string[] = []
const sandbox = () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'inkmemo-test-'))
  dirs.push(dir)
  const store = new DesktopStore(dir)
  const audio = new AudioPack(path.join(dir, 'word-audio.zip'))
  return { dir, store, audio, importer: new Importer(store, audio) }
}
afterEach(() => { for (const dir of dirs.splice(0)) fs.rmSync(dir, { recursive: true, force: true }) })

test('imports CSV and TXT via Kotlin and restores the previous valid snapshot when the main file is damaged', async () => {
  const { dir, store, importer } = sandbox()
  const csv = path.join(dir, 'English.csv')
  fs.writeFileSync(csv, 'front,back\nink,墨\n')
  await importer.import(csv)
  const txt = path.join(dir, 'Japan.txt')
  fs.writeFileSync(txt, '町民 :: 居民')
  await importer.import(txt)
  expect(fromJson<{cards: unknown[]}>(store.library).cards).toHaveLength(2)
  fs.writeFileSync(path.join(dir, 'library.json'), 'damaged')
  const recovered = new DesktopStore(dir)
  expect(recovered.recovery).toContain('library.json')
  expect(fromJson<{cards: unknown[]}>(recovered.library).cards).toHaveLength(1)
})

test('imports a legacy Anki package with a stable recording key and round trips a complete backup', async () => {
  const { dir, store, audio, importer } = sandbox()
  const SQL = await initSqlJs()
  const db = new SQL.Database()
  db.run('CREATE TABLE col(decks TEXT,models TEXT); CREATE TABLE cards(id INT,did INT,nid INT); CREATE TABLE notes(id INT,mid INT,flds TEXT);')
  db.run('INSERT INTO col VALUES (?,?)', [JSON.stringify({ 1: { name: '日语::入门' } }), '{}'])
  db.run('INSERT INTO notes VALUES (1,1,?)', ['町民\u001fちょうみん<br>城镇居民\u001f[sound:town.mp3]'])
  db.run('INSERT INTO cards VALUES (1,1,1)')
  const file = path.join(dir, 'words.apkg')
  const zip = new AdmZip()
  zip.addFile('collection.anki21', Buffer.from(db.export()))
  db.close()
  zip.addFile('media', Buffer.from('{"0":"town.mp3"}'))
  zip.addFile('0', Buffer.from('recording'))
  zip.writeZip(file)
  await importer.import(file)
  const key = core.audioEntry('町民', 'ちょうみん\n城镇居民')
  expect(audio.read(key)).toContain(Buffer.from('recording').toString('base64'))
  expect(fromJson<{folders: {name: string}[]}>(store.library).folders[0].name).toBe('日语')
  const backup = path.join(dir, 'backup.zip')
  fs.writeFileSync(backup, importer.backup())
  const second = sandbox()
  await second.importer.import(backup)
  expect(second.store.library).toBe(store.library)
  expect(second.audio.read(key)).toBe(audio.read(key))
  second.audio.merge([[key, Buffer.from('overwrite')]])
  expect(second.audio.read(key)).toBe(audio.read(key))
  expect(second.audio.clean(new Set(core.audioEntries(second.store.library)))).toBe(0)
  expect(second.audio.clean(new Set())).toBe(1)
})

class DavFixture {
  files = new Map<string, { bytes: Buffer; etag: string }>()
  requests: { method: string; name: string; headers: Headers }[] = []
  revision = 0
  put(name: string, bytes: Buffer) { this.files.set(name, { bytes, etag: `"${++this.revision}"` }) }
  client() {
    return new WebDav({ serverUrl: 'https://dav.example.test/dav/', remoteFolder: '墨记', username: 'test', password: 'test' },
      async (url, options) => {
        const name = new URL(url.toString()).pathname.split('/').at(-1) ?? ''
        const method = options?.method ?? 'GET'
        const headers = new Headers(options?.headers)
        this.requests.push({ method, name, headers })
        const stored = this.files.get(name)
        if (method === 'GET' && !stored) return new Response(null, { status: 404 })
        if (method === 'GET' && stored) return headers.get('If-None-Match') === stored.etag
          ? new Response(null, { status: 304 }) : new Response(new Uint8Array(stored.bytes), { headers: { ETag: stored.etag } })
        if (method === 'MKCOL') return new Response(null, { status: 201 })
        if (method === 'PUT') {
          const matches = stored ? headers.get('If-Match') === stored.etag : headers.get('If-None-Match') === '*'
          if (!matches) return new Response(null, { status: 412 })
          this.put(name, Buffer.from(options?.body as Uint8Array))
          return new Response(null, { status: 201, headers: { ETag: this.files.get(name)!.etag } })
        }
        return new Response(null, { status: 405 })
      })
  }
}

test('uses conditional catalog reads while syncing progress independently', async () => {
  const { dir, store, importer } = sandbox()
  const file = path.join(dir, 'Words.txt')
  fs.writeFileSync(file, 'ink :: 墨')
  await importer.import(file)
  const server = new DavFixture()
  await syncLibrary(store, server.client())
  expect(server.requests.filter((r) => r.method === 'PUT').map((r) => r.name)).toEqual(['progress.json.gz', 'catalog.json.gz'])
  server.requests.length = 0
  await syncLibrary(store, server.client())
  expect(server.requests.find((r) => r.name === 'catalog.json.gz')?.headers.get('If-None-Match')).toBeTruthy()
  expect(server.requests.some((r) => r.name === 'progress.json.gz' && r.method === 'GET')).toBe(true)
  expect(server.requests.some((r) => r.method === 'PUT')).toBe(false)
})

test('keeps each existing recording in both the legacy bundle and new delta format', async () => {
  const { store, audio } = sandbox()
  const shared = core.audioEntry('old', '旧')
  const local = core.audioEntry('local', '本地')
  const remote = core.audioEntry('remote', '远端')
  audio.merge([[shared, Buffer.from('local old')], [local, Buffer.from('local')]])
  const server = new DavFixture()
  const zip = newAudioZip()
  zip.addFile(shared, Buffer.from('remote old'))
  zip.addFile(remote, Buffer.from('remote'))
  server.put('word-audio.zip', zip.toBuffer())
  await syncAudio(store, audio, server.client())
  const legacy = new AdmZip(server.files.get('word-audio.zip')!.bytes)
  expect(legacy.getEntry(shared)!.getData().toString()).toBe('remote old')
  expect(audio.read(shared)).toContain(Buffer.from('local old').toString('base64'))
  expect(names(legacy)).toHaveLength(3)
  server.put('audio-manifest.json.gz', gzipSync(JSON.stringify({ version: 1, packs: [] })))
  await syncAudio(store, audio, server.client())
  const manifest = fromJson<{packs: {entries: string[]}[]}>(gunzipSync(server.files.get('audio-manifest.json.gz')!.bytes).toString())
  expect(new Set(manifest.packs[0].entries)).toEqual(new Set([shared, local, remote]))
})

test('takes valid recordings from legacy manifests with extra advertised entries and skips the verified pack later', async () => {
  const { store, audio } = sandbox()
  const present = core.audioEntry('real', '录音')
  const absent = core.audioEntry('missing', '缺失')
  const pack = newAudioZip()
  pack.addFile(present, Buffer.from('clip'))
  const data = pack.toBuffer()
  const server = new DavFixture()
  server.put('pack-old.zip', data)
  server.put('audio-manifest.json.gz', gzipSync(JSON.stringify({
    version: 1, packs: [{ file: 'pack-old.zip', size: data.length, entries: [present, absent] }],
  })))
  await syncAudio(store, audio, server.client())
  expect(names(audio.open())).toEqual([present])
  server.requests.length = 0
  await syncAudio(store, audio, server.client())
  expect(server.requests.map((request) => request.name)).toEqual(['audio-manifest.json.gz'])
})
