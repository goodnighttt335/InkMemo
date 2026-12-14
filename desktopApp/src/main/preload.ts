import { contextBridge, ipcRenderer, webUtils } from 'electron'
import type { DesktopApi } from '../shared/api'

const api: DesktopApi = {
  snapshot: () => ipcRenderer.invoke('snapshot'),
  change: (operation, payload) => ipcRenderer.invoke('change', operation, payload),
  search: (query) => ipcRenderer.invoke('search', query),
  describe: (front, back) => ipcRenderer.invoke('describe', front, back),
  startStudy: (options) => ipcRenderer.invoke('start-study', options),
  study: (command, input = '') => ipcRenderer.invoke('study', command, input),
  audio: (front, back) => ipcRenderer.invoke('audio', front, back),
  importFiles: () => ipcRenderer.invoke('import-files'),
  importDropped: (files) => ipcRenderer.invoke('import-dropped', files.map((file) => webUtils.getPathForFile(file)).filter(Boolean)),
  exportFiles: (request) => ipcRenderer.invoke('export-files', request),
  scanAudio: () => ipcRenderer.invoke('scan-audio'),
  cleanAudio: () => ipcRenderer.invoke('clean-audio'),
  saveSettings: (settings) => ipcRenderer.invoke('save-settings', settings),
  saveDav: (config) => ipcRenderer.invoke('save-dav', config),
  sync: (track) => ipcRenderer.invoke('sync', track),
  checkUpdate: () => ipcRenderer.invoke('check-update'),
  openExternal: (url) => ipcRenderer.invoke('open-external', url),
  window: (action) => ipcRenderer.invoke('window', action),
}
contextBridge.exposeInMainWorld('inkMemo', api)
