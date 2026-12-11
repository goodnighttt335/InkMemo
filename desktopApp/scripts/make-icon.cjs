const { app, BrowserWindow } = require('electron')
const fs = require('node:fs')
const path = require('node:path')

const assetsDir = path.join(__dirname, '..', 'assets')
const svg = fs.readFileSync(path.join(assetsDir, 'icon.svg'), 'utf8')
const sizes = [16, 24, 32, 48, 64, 128, 256]

function buildIco(pngBuffers) {
  const count = pngBuffers.length
  const header = Buffer.alloc(6)
  header.writeUInt16LE(0, 0)
  header.writeUInt16LE(1, 2)
  header.writeUInt16LE(count, 4)

  const dir = Buffer.alloc(count * 16)
  let offset = 6 + count * 16
  for (let i = 0; i < count; i++) {
    const { size, buf } = pngBuffers[i]
    const entry = i * 16
    dir.writeUInt8(size >= 256 ? 0 : size, entry)
    dir.writeUInt8(size >= 256 ? 0 : size, entry + 1)
    dir.writeUInt8(0, entry + 2)
    dir.writeUInt8(0, entry + 3)
    dir.writeUInt16LE(1, entry + 4)
    dir.writeUInt16LE(32, entry + 6)
    dir.writeUInt32LE(buf.length, entry + 8)
    dir.writeUInt32LE(offset, entry + 12)
    offset += buf.length
  }
  return Buffer.concat([header, dir, ...pngBuffers.map((p) => p.buf)])
}

app.disableHardwareAcceleration()
app.whenReady().then(async () => {
  const win = new BrowserWindow({
    show: false,
    width: 512,
    height: 512,
    transparent: true,
    webPreferences: { offscreen: false },
  })
  await win.loadURL('about:blank')

  async function renderPng(size) {
    const dataUrl = await win.webContents.executeJavaScript(`
      new Promise((resolve, reject) => {
        const img = new Image();
        img.onload = () => {
          const canvas = document.createElement('canvas');
          canvas.width = ${size};
          canvas.height = ${size};
          const ctx = canvas.getContext('2d');
          ctx.clearRect(0, 0, ${size}, ${size});
          ctx.drawImage(img, 0, 0, ${size}, ${size});
          resolve(canvas.toDataURL('image/png'));
        };
        img.onerror = reject;
        img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(${JSON.stringify(svg)});
      })
    `)
    return Buffer.from(dataUrl.split(',')[1], 'base64')
  }

  const png512 = await renderPng(512)
  fs.writeFileSync(path.join(assetsDir, 'icon.png'), png512)

  const entries = []
  for (const size of sizes) {
    entries.push({ size, buf: await renderPng(size) })
  }
  fs.writeFileSync(path.join(assetsDir, 'icon.ico'), buildIco(entries))
  console.log('Generated icon.png and icon.ico successfully.')
  app.quit()
}).catch((err) => {
  console.error(err)
  process.exit(1)
})
