const { app, BrowserWindow } = require('electron')
const fs = require('node:fs')
const path = require('node:path')

const root = path.join(__dirname, '..', '..')
const htmlPath = path.join(root, 'prototype', 'mockup.html')
const outDir = path.join(root, 'docs')
const outFile = path.join(outDir, 'mockup.png')

app.commandLine.appendSwitch('force-device-scale-factor', '2')
app.disableHardwareAcceleration()
app.whenReady().then(async () => {
  const win = new BrowserWindow({
    show: false,
    width: 1120,
    height: 672,
    useContentSize: true,
    frame: false,
    webPreferences: { offscreen: true },
  })
  await win.loadFile(htmlPath)
  win.webContents.setZoomFactor(0.8)
  await new Promise((r) => setTimeout(r, 300))
  const image = await win.webContents.capturePage({ x: 0, y: 0, width: 1120, height: 672 })
  fs.mkdirSync(outDir, { recursive: true })
  fs.writeFileSync(outFile, image.toPNG())
  console.log('Saved mockup to:', outFile, image.getSize())
  app.quit()
}).catch((err) => {
  console.error(err)
  process.exit(1)
})
