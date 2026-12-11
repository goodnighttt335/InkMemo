import fs from 'node:fs'
import path from 'node:path'
import { randomUUID } from 'node:crypto'
import { core, fromJson } from './core'
import type { DavConfig, PublicSettings } from '../shared/api'

export function atomicWrite(file: string, contents: string | Uint8Array) {
  fs.mkdirSync(path.dirname(file), { recursive: true })
  const temp = path.join(path.dirname(file), `.${randomUUID()}.tmp`)
  const handle = fs.openSync(temp, 'wx', 0o600)
  try {
    try {
      fs.writeFileSync(handle, contents)
      fs.fsyncSync(handle)
    } finally {
      fs.closeSync(handle)
    }
    fs.renameSync(temp, file)
  } finally {
    fs.rmSync(temp, { force: true })
  }
}

type Preferences = Omit<PublicSettings, 'dav'> & {
  dav: Omit<DavConfig, 'password'> & { secret: string };
  catalog?: { etag: string; hash: string };
  audio?: { etag: string; hash: string };
  observedAudioPacks?: Record<string, string[]>;
}
const defaults = (): Preferences => ({
  pureWhite: false, fontScale: 1, shuffle: true, autoPronounce: true, dailyLimit: 20, dailyLimits: {}, activity: {},
  dav: { serverUrl: 'https://dav.jianguoyun.com/dav/', username: '', remoteFolder: 'InkMemoSync', secret: '' },
})

export class DesktopStore {
  private readonly libraryFile: string
  private readonly settingsFile: string
  library: string
  settings: Preferences
  recovery: string | null = null

  constructor(dir: string) {
    this.libraryFile = path.join(dir, 'library.json')
    this.settingsFile = path.join(dir, 'settings.json')
    this.library = this.load(this.libraryFile, core.validateLibrary, core.emptyLibrary)
    this.settings = this.load(this.settingsFile, (text) => {
      const saved = fromJson<Partial<Preferences>>(text)
      if (!saved || typeof saved !== 'object' || Array.isArray(saved)) throw new Error('设置格式无效')
      return { ...defaults(), ...saved, dav: { ...defaults().dav, ...saved.dav } }
    }, defaults)
    if (!fs.existsSync(this.libraryFile)) atomicWrite(this.libraryFile, this.library)
    if (!fs.existsSync(this.settingsFile)) atomicWrite(this.settingsFile, JSON.stringify(this.settings))
  }

  private load<T>(file: string, decode: (text: string) => T, initial: () => T): T {
    if (!fs.existsSync(file) && !fs.existsSync(file + '.bak')) return initial()
    try {
      return decode(fs.readFileSync(file, 'utf8'))
    } catch {
      try {
        const backup = fs.readFileSync(file + '.bak', 'utf8')
        const decoded = decode(backup)
        if (fs.existsSync(file)) fs.copyFileSync(file, `${file}.${randomUUID()}.unreadable`)
        atomicWrite(file, backup)
        this.recovery = `已从上一份备份恢复 ${path.basename(file)}。`
        return decoded
      } catch {
        throw new Error(`${path.basename(file)} 无法读取，且没有有效的本地备份。`)
      }
    }
  }

  setLibrary(text: string) {
    if (text === this.library) return
    atomicWrite(this.libraryFile + '.bak', this.library)
    atomicWrite(this.libraryFile, text)
    this.library = text
  }

  setSettings(next: Preferences) {
    atomicWrite(this.settingsFile + '.bak', JSON.stringify(this.settings))
    atomicWrite(this.settingsFile, JSON.stringify(next))
    this.settings = next
  }

  publicSettings(): PublicSettings {
    const { pureWhite, fontScale, shuffle, autoPronounce, dailyLimit, dailyLimits, activity, dav } = this.settings
    const { serverUrl, username, remoteFolder, secret } = dav
    return { pureWhite, fontScale, shuffle, autoPronounce, dailyLimit, dailyLimits, activity,
      dav: { serverUrl, username, remoteFolder, hasPassword: !!secret } }
  }
}
