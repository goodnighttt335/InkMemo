import fs from 'node:fs'
import path from 'node:path'
import AdmZip from 'adm-zip'
import initSqlJs, { type Database } from 'sql.js'
import { AudioPack, encodeAudioZip, MAX_CLIP, MAX_PACK, parseAudioZip } from './audioPack'
import { core, fromJson } from './core'
import { DesktopStore } from './store'

const MAX_TEXT = 32 * 1024 * 1024
const csvField = (text: string) => '"' + text.replaceAll('"', '""') + '"'
const sound = /\[sound:([^\]]+)\]/i

function cleanAnkiText(value: string): string {
  const entities: Record<string, string> = { nbsp: ' ', amp: '&', lt: '<', gt: '>', quot: '"', '#39': "'" }
  return value.replace(/\[sound:[^\]]*\]/gi, '').replace(/<br\s*\/?\s*>|<\/(p|div|li)>/gi, '\n')
    .replace(/<[^>]+>/g, '').replace(/&(nbsp|amp|lt|gt|quot|#39);/g, (_, key: string) => entities[key])
    .replace(/\r\n?/g, '\n').replace(/\n{3,}/g, '\n\n').trim()
}

function fileBytes(file: string, limit: number) {
  const stat = fs.statSync(file)
  if (!stat.isFile() || stat.size > limit) throw new Error(`${path.basename(file)} 不是可读取的文件，或超过大小限制。`)
  return fs.readFileSync(file)
}

function readText(bytes: Buffer) { return new TextDecoder('utf-8', { fatal: true }).decode(bytes) }

function rows(db: Database, sql: string): Record<string, string>[] {
  const [result] = db.exec(sql)
  return result?.values.map((values) => Object.fromEntries(result.columns.map((key, i) => [key, String(values[i] ?? '')]))) ?? []
}

export async function unpackApkg(bytes: Buffer) {
  const source = new AdmZip(bytes)
  const entry = source.getEntry('collection.anki21') ?? (!source.getEntry('collection.anki21b') ? source.getEntry('collection.anki2') : null)
  if (!entry) throw new Error('请选择 Anki 导出的「兼容旧版」.apkg 牌组。')
  if (entry.header.size > 256 * 1024 * 1024) throw new Error('Anki 数据库超过 256 MB。')
  const sql = await initSqlJs({ locateFile: (name) => require.resolve(`sql.js/dist/${name}`) })
  const db = new sql.Database(entry.getData())
  try {
    const meta = rows(db, 'SELECT decks, models FROM col LIMIT 1')[0]
    if (!meta) throw new Error('Anki 牌组数据库为空。')
    const decks = fromJson<Record<string, {name?: string}>>(meta.decks)
    const models = fromJson<Record<string, {flds?: {name: string}[]}>>(meta.models)
    const media = source.getEntry('media')
    if (media && media.header.size > MAX_TEXT) throw new Error('Anki 媒体索引过大。')
    const mediaByName = new Map(Object.entries(media ? fromJson<Record<string, string>>(readText(media.getData())) : {})
      .map(([index, name]) => [name, index]))
    const grouped = new Map<string, string[]>()
    const audio = new Map<string, Buffer>()
    for (const note of rows(db, 'SELECT c.did, n.mid, n.flds FROM cards c JOIN notes n ON c.nid = n.id GROUP BY c.did, n.id ORDER BY MIN(c.id)')) {
      const raw = note.flds.split('\u001f')
      const fields = new Map(models[note.mid]?.flds?.map((field, i) => [field.name, raw[i] ?? '']))
      const value = (name: string) => cleanAnkiText(fields.get(name) ?? '')
      const named = fields.has('VocabKanji') && fields.has('VocabFurigana') && fields.has('VocabDefSC')
      const plain = raw.map(cleanAnkiText).filter(Boolean)
      const front = named ? value('VocabKanji') || value('VocabFurigana') : plain[0]
      const back = named ? [
        [value('VocabFurigana'), value('VocabDefSC') || value('VocabDefTC')].filter(Boolean).join('\n'),
        [value('SentKanji1'), value('SentDefSC1') || value('SentDefTC1')].filter(Boolean).join('\n'),
      ].filter(Boolean).join('\n\n') : plain.slice(1).join('\n')
      if (!front || !back) continue
      const name = (decks[note.did]?.name ?? '').split('::')
        .map((part) => part.trim().replace(/[/\\]/g, '-')).filter((part) => part && part !== '..' && part !== '.').join('/') || 'Anki'
      const lines = grouped.get(name) ?? ['front,back']
      lines.push(`${csvField(front)},${csvField(back)}`)
      grouped.set(name, lines)
      const clipRef = sound.exec(fields.get('VocabAudio') ?? '')?.[1] ?? raw.map((field) => sound.exec(field)?.[1]).find(Boolean)
      const mediaIndex = clipRef ? mediaByName.get(clipRef.trim()) : undefined
      const clip = mediaIndex ? source.getEntry(mediaIndex) : null
      if (clip && clip.header.size > 0 && clip.header.size <= MAX_CLIP) {
        const key = core.audioEntry(front, back)
        if (!audio.has(key)) audio.set(key, clip.getData())
      }
    }
    if (!grouped.size) throw new Error('Anki 牌组没有可导入的文字卡片。')
    return { files: [...grouped].map(([name, lines]) => ({ path: name + '.csv', content: lines.join('\n') })), audio }
  } finally {
    db.close()
  }
}

export class Importer {
  constructor(private readonly store: DesktopStore, private readonly audio: AudioPack) {}

  async import(file: string): Promise<string> {
    const name = path.basename(file)
    const ext = path.extname(name).toLowerCase()
    if (ext === '.apkg') {
      const data = await unpackApkg(fileBytes(file, MAX_PACK))
      const result = this.parseDecks(data.files)
      const clips = this.audio.merge(data.audio)
      this.store.setLibrary(result.library)
      return `${name} · ${result.summary} · 新增 ${clips} 条录音`
    }
    if (ext === '.json') {
      const merged = this.mergeLibrary(readText(fileBytes(file, MAX_TEXT)))
      this.store.setLibrary(merged.library)
      return `词库已合并 · 新增 ${merged.added} 张 · 更新 ${merged.updated} 张`
    }
    if (ext === '.zip') {
      const bytes = fileBytes(file, MAX_PACK)
      const zip = new AdmZip(bytes)
      const json = zip.getEntry('library.json')
      if (!json) return `已合并 ${this.audio.mergeZip(bytes)} 条离线录音`
      if (json.header.size > MAX_TEXT) throw new Error('备份词库超过大小限制。')
      const inlineAudio = zip.getEntry('word-audio.zip')
      if (inlineAudio && inlineAudio.header.size > MAX_PACK) throw new Error('备份音频包超过大小限制。')
      const merged = this.mergeLibrary(readText(json.getData()))
      const count = inlineAudio ? this.audio.mergeZip(inlineAudio.getData()) : 0
      this.store.setLibrary(merged.library)
      return `备份已合并 · 新增 ${merged.added} 张 · 更新 ${merged.updated} 张 · 新增录音 ${count} 条`
    }
    if (!['.txt', '.csv', '.tsv', '.md', '.markdown', '.text'].includes(ext)) throw new Error(`不支持导入 ${name}。`)
    const result = this.parseDecks([{ path: name, content: readText(fileBytes(file, MAX_TEXT)) }])
    this.store.setLibrary(result.library)
    return [result.summary, result.warnings[0]].filter(Boolean).join(' · ')
  }

  backup(): Buffer {
    const zip = new AdmZip()
    zip.addFile('library.json', Buffer.from(this.store.library))
    const pack = this.audio.open()
    const bytes = fs.existsSync(this.audio.file) ? fs.readFileSync(this.audio.file) : encodeAudioZip(pack)
    parseAudioZip(bytes)
    zip.addFile('word-audio.zip', bytes)
    return zip.toBuffer()
  }

  private parseDecks(files: { path: string; content: string }[]) {
    return fromJson<{library: string; summary: string; warnings: string[]}>(core.importDeckFiles(this.store.library, JSON.stringify(files), Date.now()))
  }

  private mergeLibrary(incoming: string) {
    const data = core.validateLibrary(incoming)
    return fromJson<{library: string; added: number; updated: number}>(core.mergeSplitLibrary(this.store.library, null, null, data))
  }
}
