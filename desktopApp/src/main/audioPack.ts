import fs from 'node:fs'
import AdmZip from 'adm-zip'
import { atomicWrite } from './store'

export const MAX_PACK = 512 * 1024 * 1024
export const MAX_CLIP = 1024 * 1024
const marker = 'cards-audio-v1'
const clipName = /^words\/[a-f0-9]{64}\.mp3$/

export function newAudioZip() {
  const zip = new AdmZip()
  zip.addFile(marker, Buffer.from('1'))
  return zip
}

export function parseAudioZip(bytes: Buffer) {
  if (bytes.length > MAX_PACK) throw new Error('音频包超过 512 MB。')
  const zip = new AdmZip(bytes)
  if (!zip.getEntry(marker)) throw new Error('该文件不是墨记离线音频包。')
  const entries = zip.getEntries().filter((entry) => clipName.test(entry.entryName))
  if (entries.length > 50_000 || new Set(entries.map((entry) => entry.entryName)).size !== entries.length ||
      entries.some((entry) => entry.header.size < 1 || entry.header.size > MAX_CLIP)) {
    throw new Error('离线音频包含无效条目。')
  }
  return zip
}

export function names(zip: AdmZip): string[] {
  return zip.getEntries().filter((entry) => clipName.test(entry.entryName)).map((entry) => entry.entryName)
}

export function mergeClips(target: AdmZip, incoming: Iterable<readonly [string, Buffer]>): number {
  let added = 0
  for (const [name, data] of incoming) {
    if (clipName.test(name) && data.length > 0 && data.length <= MAX_CLIP && !target.getEntry(name)) {
      target.addFile(name, data)
      added++
    }
  }
  return added
}

export function* clips(zip: AdmZip, missingFrom = new Set<string>()): Iterable<[string, Buffer]> {
  for (const name of names(zip)) {
    if (!missingFrom.has(name)) yield [name, zip.getEntry(name)!.getData()]
  }
}

export function encodeAudioZip(zip: AdmZip) {
  const bytes = zip.toBuffer()
  if (bytes.length > MAX_PACK) throw new Error('合并后的音频包超过 512 MB。')
  return bytes
}

export class AudioPack {
  private cached: AdmZip | null = null
  constructor(readonly file: string) {}

  open(): AdmZip {
    if (this.cached) return this.cached
    if (fs.existsSync(this.file) && fs.statSync(this.file).size > MAX_PACK) throw new Error('本地音频包超过 512 MB。')
    return this.cached = fs.existsSync(this.file) ? parseAudioZip(fs.readFileSync(this.file)) : newAudioZip()
  }

  merge(incoming: Iterable<readonly [string, Buffer]>): number {
    // Work on a separate index until the replacement is durable.
    const old = this.open()
    const additions = [...incoming].filter(([name, bytes]) => clipName.test(name) && bytes.length > 0 && bytes.length <= MAX_CLIP && !old.getEntry(name))
    if (!additions.length) return 0
    const next = parseAudioZip(encodeAudioZip(old))
    const count = mergeClips(next, additions)
    this.save(next)
    return count
  }

  mergeZip(bytes: Buffer): number {
    return this.merge(clips(parseAudioZip(bytes), new Set(names(this.open()))))
  }

  read(name: string): string | null {
    if (!clipName.test(name)) return null
    const entry = this.open().getEntry(name)
    return entry ? 'data:audio/mpeg;base64,' + entry.getData().toString('base64') : null
  }

  orphaned(keep: ReadonlySet<string>): string[] {
    return names(this.open()).filter((name) => !keep.has(name))
  }

  clean(keep: ReadonlySet<string>): number {
    const orphans = this.orphaned(keep)
    if (!orphans.length) return 0
    const next = parseAudioZip(encodeAudioZip(this.open()))
    for (const name of orphans) next.deleteFile(name)
    this.save(next)
    return orphans.length
  }

  private save(zip: AdmZip) {
    atomicWrite(this.file, encodeAudioZip(zip))
    this.cached = zip
  }
}
