import { app, BrowserWindow, dialog, ipcMain, safeStorage, shell, type IpcMainInvokeEvent } from 'electron'
import fs from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { AudioPack, names } from './audioPack'
import { core, fromJson } from './core'
import { Importer } from './importer'
import { atomicWrite, DesktopStore } from './store'
import { syncAudio, syncLibrary } from './sync'
import { fetchLatestUpdate } from './update'
import { validateDav, WebDav } from './webdav'
import type { DavConfig, ExportRequest, Library, PublicSettings, StudyOptions, StudyState } from '../shared/api'

const testData = process.env.INKMEMO_TEST_DATA
if (testData && !app.isPackaged) app.setPath('userData', path.resolve(testData))
else if (process.env.PORTABLE_EXECUTABLE_DIR) {
  const portableData = path.join(process.env.PORTABLE_EXECUTABLE_DIR, 'InkMemoData')
  if (fs.existsSync(portableData)) app.setPath('userData', portableData)
}

const renderer = path.resolve(__dirname, '../renderer/index.html')
const trusted = pathToFileURL(renderer).href
let win: BrowserWindow | null = null

function createWindow() {
  const isMac = process.platform === 'darwin'
  win = new BrowserWindow({
    title: '墨记 InkMemo', width: 1360, height: 850, minWidth: 900, minHeight: 630,
    ...(isMac ? { titleBarStyle: 'hidden', trafficLightPosition: { x: 14, y: 15 } } : { frame: false }),
    show: false, backgroundColor: '#f7f5f0',
    icon: path.join(app.getAppPath(), 'assets', 'icon.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), sandbox: true, contextIsolation: true, nodeIntegration: false },
  })
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  win.webContents.on('will-navigate', (event) => event.preventDefault())
  win.webContents.session.setPermissionRequestHandler((_sender, _permission, callback) => callback(false))
  win.once('ready-to-show', () => win?.show())
  win.on('closed', () => { win = null })
  void win.loadFile(renderer)
}

function register(store: DesktopStore, audio: AudioPack) {
  const imports = new Importer(store, audio)
  let session: InstanceType<typeof core.DesktopStudy> | null = null
  let lastRatedDay: number | null = null
  let syncBusy = false
  let importing = false
  const library = () => fromJson<Library>(store.library)
  const keep = () => new Set(core.audioEntries(store.library))
  function handle<T extends unknown[], R>(key: string, fn: (...args: T) => R) {
    ipcMain.handle(key, (event: IpcMainInvokeEvent, ...args: T) => {
      if (!win || event.sender !== win.webContents || event.senderFrame?.url !== trusted ||
          event.senderFrame !== event.sender.mainFrame) throw new Error('无效的窗口请求。')
      return fn(...args)
    })
  }

  handle('snapshot', () => ({
    library: library(), settings: store.publicSettings(), today: core.localStudyDay(Date.now()),
    recordings: names(audio.open()).length, recovery: store.recovery,
  }))
  handle('change', (operation: string, payload: Record<string, unknown>) => {
    const result = fromJson<{ library: string; id: string }>(core.editLibrary(store.library, operation, JSON.stringify(payload), Date.now()))
    store.setLibrary(result.library)
    return result.id
  })
  handle('search', (query: string) => fromJson(core.searchLibrary(store.library, query)))
  handle('describe', (front: string, back: string) => fromJson(core.describeCard(front, back)))
  handle('audio', (front: string, back: string) => audio.read(core.audioEntry(front, back)))

  function study(command: string, input: string) {
    if (!session) throw new Error('学习尚未开始。')
    const now = Date.now()
    const result = fromJson<StudyState & { library: string; rated: boolean }>(session.action(store.library, command, input, now))
    const { library: next, rated, ...view } = result
    const changed = next !== store.library
    store.setLibrary(next)
    const day = core.localStudyDay(now)
    if (rated) {
      const activity = { ...store.settings.activity, [day]: (store.settings.activity[day] ?? 0) + 1 }
      store.setSettings({ ...store.settings, activity })
    } else if (command === 'undo' && changed && lastRatedDay !== null) {
      const day = lastRatedDay
      const activity = { ...store.settings.activity, [day]: Math.max(0, (store.settings.activity[day] ?? 0) - 1) }
      store.setSettings({ ...store.settings, activity })
    }
    if (command === 'rate') lastRatedDay = rated ? day : null
    if (command === 'undo' || rated && command === 'check') lastRatedDay = null
    return view
  }

  handle('start-study', (options: StudyOptions) => {
    lastRatedDay = null
    session = new core.DesktopStudy(store.library, JSON.stringify({
      ...options, shuffle: store.settings.shuffle, dailyLimit: store.settings.dailyLimit, dailyLimits: store.settings.dailyLimits,
    }), Date.now())
    return study('state', '')
  })
  handle('study', study)

  async function importPaths(files: string[]) {
    if (!files.length) return null
    if (importing) throw new Error('另一批文件正在导入。')
    if (!Array.isArray(files) || files.length > 100 || files.some((file) => typeof file !== 'string' || !path.isAbsolute(file))) {
      throw new Error('请选择有效的导入文件。')
    }
    importing = true
    try {
      const messages: string[] = []
      for (const file of files) {
        try { messages.push(await imports.import(file)) }
        catch (error) { messages.push(`${path.basename(file)} · ${error instanceof Error ? error.message : '导入失败'}`) }
      }
      return messages.join('\n')
    } finally {
      importing = false
    }
  }

  handle('import-files', async () => {
    const chosen = await dialog.showOpenDialog(win!, {
      properties: ['openFile', 'multiSelections'],
      filters: [{ name: 'InkMemo / Anki', extensions: ['apkg', 'txt', 'csv', 'json', 'zip', 'tsv', 'md'] }],
    })
    return chosen.canceled ? null : importPaths(chosen.filePaths)
  })
  handle('import-dropped', importPaths)
  handle('export-files', async (request: ExportRequest) => {
    const data = library()
    const entity = request.kind === 'backup' ? null : request.kind === 'folder'
      ? data.folders.find((folder) => folder.id === request.id)
      : data.decks.find((deck) => deck.id === request.id)
    if (request.kind !== 'backup' && !entity) throw new Error('要导出的项目不存在。')
    const ext = request.kind === 'txt' ? 'txt' : 'zip'
    const title = entity?.name ?? `InkMemo-${new Date().toISOString().slice(0, 10)}`
    const name = title.replace(/[\\/:*?"<>|\x00-\x1f]/g, '-').replace(/[. ]+$/g, '') || 'InkMemo'
    const choice = await dialog.showSaveDialog(win!, { defaultPath: name + '.' + ext, filters: [{ name: ext.toUpperCase(), extensions: [ext] }] })
    if (choice.canceled || !choice.filePath) return null
    const bytes = request.kind === 'backup' ? imports.backup() :
      request.kind === 'txt' ? core.deckTextExport(store.library, request.id) :
      Buffer.from(core.deckZipExport(store.library, request.id, request.kind === 'folder'))
    atomicWrite(choice.filePath, bytes)
    return `已导出 ${path.basename(choice.filePath)}`
  })
  handle('scan-audio', () => {
    const list = audio.orphaned(keep())
    return { count: list.length, bytes: list.reduce((size, name) => size + (audio.open().getEntry(name)?.header.size ?? 0), 0) }
  })
  handle('clean-audio', () => {
    if (syncBusy || importing) throw new Error('请等待同步和导入完成后再清理。')
    return audio.clean(keep())
  })

  handle('save-settings', (patch: Partial<PublicSettings>) => {
    const next = { ...store.settings }
    for (const key of ['pureWhite', 'shuffle', 'autoPronounce'] as const) {
      if (typeof patch[key] === 'boolean') next[key] = patch[key]
    }
    if (patch.fontScale === 1 || patch.fontScale === 1.15 || patch.fontScale === 1.3) next.fontScale = patch.fontScale
    if (typeof patch.dailyLimit === 'number' && Number.isSafeInteger(patch.dailyLimit) && patch.dailyLimit >= 0) next.dailyLimit = patch.dailyLimit
    if (patch.dailyLimits) {
      next.dailyLimits = Object.fromEntries(library().decks.flatMap(({ id }) => {
        const n = patch.dailyLimits?.[id]
        return n != null && Number.isSafeInteger(n) && n >= 0 ? [[id, n]] : []
      }))
    }
    store.setSettings(next)
  })
  handle('save-dav', async (config: DavConfig) => {
    if (syncBusy) throw new Error('请等待当前同步结束。')
    const validated = validateDav(config)
    const current = store.settings.dav
    const sameAccount = current.username === validated.username && current.serverUrl === validated.serverUrl
    const supplied = validated.password
    if (!supplied && !(sameAccount && current.secret)) throw new Error('请填写第三方应用密码。')
    if (supplied && !await safeStorage.isAsyncEncryptionAvailable()) throw new Error('系统的凭据加密服务不可用。')
    const secret = supplied ? (await safeStorage.encryptStringAsync(supplied)).toString('base64') : current.secret
    if (syncBusy) throw new Error('请等待当前同步结束。')
    const { serverUrl, username, remoteFolder } = validated
    const sameFolder = sameAccount && current.remoteFolder === remoteFolder
    store.setSettings({ ...store.settings, dav: { serverUrl, username, remoteFolder, secret },
      catalog: sameFolder ? store.settings.catalog : undefined, audio: sameFolder ? store.settings.audio : undefined,
      observedAudioPacks: sameFolder ? store.settings.observedAudioPacks : undefined })
  })
  handle('sync', async (track: 'library' | 'audio') => {
    if (syncBusy) throw new Error('同步正在运行。')
    if (track !== 'audio' && track !== 'library') throw new Error('未知同步内容。')
    const { secret, ...config } = store.settings.dav
    if (!secret) throw new Error('请先在设置中保存 WebDAV 配置。')
    syncBusy = true
    try {
      const { result: password } = await safeStorage.decryptStringAsync(Buffer.from(secret, 'base64'))
      const dav = new WebDav({ ...config, password })
      return track === 'library' ? await syncLibrary(store, dav) : await syncAudio(store, audio, dav)
    } finally {
      syncBusy = false
    }
  })
  handle('check-update', () => fetchLatestUpdate(app.getVersion()))
  handle('open-external', async (url: string) => {
    if (!url.startsWith('https://github.com/goodnighttt335/InkMemo/releases')) throw new Error('不支持的下载链接。')
    await shell.openExternal(url)
  })
  handle('window', (action: 'minimize' | 'maximize' | 'close') => {
    if (action === 'minimize') win?.minimize()
    if (action === 'maximize') win?.isMaximized() ? win.unmaximize() : win?.maximize()
    if (action === 'close') win?.close()
  })
}

if (!app.requestSingleInstanceLock()) app.quit()
else {
  app.on('second-instance', () => { if (win?.isMinimized()) win.restore(); win?.focus() })
  void app.whenReady().then(() => {
    const dataDir = app.getPath('userData')
    register(new DesktopStore(dataDir), new AudioPack(path.join(dataDir, 'word-audio.zip')))
    createWindow()
    app.on('activate', () => { if (!win) createWindow() })
  }).catch((error: Error) => {
    dialog.showErrorBox('墨记无法启动', error.message)
    app.quit()
  })
}
app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit() })
