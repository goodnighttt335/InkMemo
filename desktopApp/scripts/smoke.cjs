const { app, dialog } = require('electron')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const AdmZip = require('adm-zip')
const initSqlJs = require('sql.js')

const temporary = fs.mkdtempSync(path.join(os.tmpdir(), 'inkmemo-electron-'))
const data = path.join(temporary, 'data')
fs.mkdirSync(data)
process.env.INKMEMO_TEST_DATA = data
app.commandLine.appendSwitch('disable-gpu')
app.commandLine.appendSwitch('disable-features', 'CalculateNativeWinOcclusion')

const apkg = path.join(temporary, 'smoke.apkg')
const exported = path.join(temporary, 'InkMemo-test.zip')
const server = new Map()
let version = 0
const requests = []
const errorLog = []
const screenshotDir = process.env.INKMEMO_SMOKE_SCREENSHOTS
globalThis.fetch = async (url, request) => {
  assert.equal(new URL(url).hostname, 'dav.inkmemo.test', 'smoke must stay local')
  const { pathname } = new URL(url)
  const method = request.method
  const headers = new Headers(request.headers)
  requests.push([method, pathname, headers])
  const current = server.get(pathname)
  if (method === 'MKCOL') return new Response(null, { status: 201 })
  if (method === 'GET') {
    if (!current) return new Response(null, { status: 404 })
    const head = { ETag: current.etag }
    return headers.get('If-None-Match') === current.etag ? new Response(null, { status: 304, headers: head })
      : new Response(current.bytes, { headers: head })
  }
  if (method === 'PUT') {
    if (current ? headers.get('If-Match') !== current.etag : headers.get('If-None-Match') !== '*') {
      return new Response(null, { status: 412 })
    }
    const etag = `"fixture-${++version}"`
    server.set(pathname, { etag, bytes: new Uint8Array(request.body) })
    return new Response(null, { status: 201, headers: { ETag: etag } })
  }
  return new Response(null, { status: 405 })
}
dialog.showOpenDialog = async () => ({ canceled: false, filePaths: [apkg] })
dialog.showSaveDialog = async () => ({ canceled: false, filePath: exported })

async function buildFixture() {
  const SQL = await initSqlJs()
  const db = new SQL.Database()
  db.run('CREATE TABLE col(decks TEXT,models TEXT); CREATE TABLE cards(id INT,did INT,nid INT); CREATE TABLE notes(id INT,mid INT,flds TEXT);')
  db.run('INSERT INTO col VALUES (?,?)', [JSON.stringify({ 1: { name: '日语学习::初级日语' }, 2: { name: '英语备考::常用英语' } }), '{}'])
  db.run('INSERT INTO notes VALUES (1,1,?), (2,1,?)', [
    '町民\u001fちょうみん<br>城镇居民<br><br>町民が集まった。\u001f[sound:town.mp3]',
    'habitat\u001f/hæbɪtæt/ noun<br>栖息地<br><br>the natural home of an animal<br><br>Wetlands provide a habitat.',
  ])
  db.run('INSERT INTO cards VALUES (1,1,1), (2,2,2)')
  const zip = new AdmZip()
  zip.addFile('collection.anki21', Buffer.from(db.export()))
  db.close()
  zip.addFile('media', Buffer.from('{"0":"town.mp3"}'))
  zip.addFile('0', Buffer.from('fixture clip'))
  zip.writeZip(apkg)
}

const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
let window
const evaluate = (code) => window.webContents.executeJavaScript(code)
async function waitFor(code, label = code) {
  for (let i = 0; i < 100; i++) {
    if (await evaluate(`Boolean(${code})`)) return
    await delay(50)
  }
  throw new Error(`Timed out: ${label}`)
}
async function click(label, scope = 'body') {
  const select = `[...document.querySelectorAll(${JSON.stringify(scope + ' button')})].find(b => b.textContent.trim() === ${JSON.stringify(label)})`
  await waitFor(`(() => { const b = ${select}; return !!b && !b.disabled })()`, label)
  await evaluate(`(${select}).click()`)
}
async function setField(selector, value) {
  await waitFor(`!!document.querySelector(${JSON.stringify(selector)})`)
  await evaluate(`(() => {
    const el = document.querySelector(${JSON.stringify(selector)});
    const proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, ${JSON.stringify(value)});
    el.dispatchEvent(new Event('input', { bubbles: true }));
  })()`)
}
async function key(value, code = '', mods = {}) {
  await evaluate(`document.body.dispatchEvent(new KeyboardEvent('keydown', ${JSON.stringify({ key: value, code, bubbles: true, ...mods })}))`)
}
async function checkSelection() {
  const bounds = await evaluate(`(() => {
    const title = document.querySelector('.view-title').getBoundingClientRect()
    return { x: Math.round(title.left + 22), y: Math.round(title.top + title.height / 2) }
  })()`)
  window.focus()
  const content = window.webContents
  const { x, y } = bounds
  content.sendInputEvent({ type: 'mouseDown', button: 'left', clickCount: 1, x, y })
  content.sendInputEvent({ type: 'mouseMove', modifiers: ['leftButtonDown'], x: x + 135, y })
  content.sendInputEvent({ type: 'mouseUp', button: 'left', clickCount: 1, x: x + 135, y })
  await delay(60)
  assert.equal(await evaluate('getSelection().toString()'), '', 'dragging cannot select settings labels')
  const selectAll = () => {
    content.sendInputEvent({ type: 'keyDown', keyCode: 'A', modifiers: ['control'] })
    content.sendInputEvent({ type: 'keyUp', keyCode: 'A', modifiers: ['control'] })
  }
  selectAll()
  await delay(60)
  assert.equal(await evaluate('getSelection().toString()'), '', 'Ctrl+A cannot select interface text')
  assert.deepEqual(await evaluate('[...document.querySelectorAll(".panel-form input")].map(input => input.spellcheck)'),
    [false, false, false, false], 'WebDAV fields disable Chromium spellcheck before the first focus')
  await evaluate('document.querySelector(".panel-form input[type=url]").focus()')
  assert.equal(await evaluate('document.activeElement.spellcheck'), false, 'focusing the server URL keeps spellcheck disabled')
  selectAll()
  await waitFor(`(() => {
    const input = document.activeElement
    return input.value && input.selectionStart === 0 && input.selectionEnd === input.value.length
  })()`, 'Ctrl+A selects the editable server address')
}
async function capture(name) {
  if (!screenshotDir) return
  fs.mkdirSync(screenshotDir, { recursive: true })
  const client = window.webContents.debugger
  try {
    client.attach('1.3')
    const { data } = await client.sendCommand('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false })
    fs.writeFileSync(path.join(screenshotDir, name + '.png'), Buffer.from(data, 'base64'))
  } catch (error) {
    console.warn('Optional screenshot was unavailable:', error.message)
  } finally {
    if (client.isAttached()) client.detach()
  }
}

async function run() {
  await waitFor('!!document.querySelector(".sidebar")', 'loaded desktop')
  await click('↓ 导入词库')
  await click('拖入文件，或点击选择.apkg / .txt / .csv / library.json / word-audio.zip', 'dialog')
  await waitFor('document.querySelectorAll(".deck-card").length === 2', 'Anki import and populated catalog')
  await evaluate('window.inkMemo.saveSettings({shuffle:false, autoPronounce:false})')
  await capture('overview')
  await click('初级日语', '.deck-card')
  await waitFor('!!document.querySelector(".inspector input")', 'workshop inspector')
  await setField('.inspector input', '町民（编辑）')
  await click('保存修改（保留进度）', '.inspector')
  await waitFor('document.querySelector(".card-row.selected")?.innerText.includes("町民（编辑）")', 'live edit')
  await capture('workshop')

  await click('继续学习')
  await waitFor('document.querySelector(".dict-word")?.textContent === "町民（编辑）"')
  await key(' ', 'Space')
  await waitFor('!!document.querySelector(".card-foot-ratings")')
  assert.equal(await evaluate('document.querySelectorAll(".card-foot-ratings button").length'), 4)
  await capture('review')
  await key('3', 'Digit3')
  await waitFor('document.querySelector(".study-stage")?.innerText.includes("学习结束")')
  const after = await evaluate('window.inkMemo.snapshot()')
  assert.equal(after.library.cards.find((card) => card.front === '町民（编辑）').reps, 1)
  await key('z', 'KeyZ')
  await waitFor('!!document.querySelector(".card-foot-ratings")', 'undo returns the revealed card')
  assert.equal((await evaluate('window.inkMemo.snapshot()')).library.cards.find((card) => card.front === '町民（编辑）').reps, 0)
  await key('s', 'KeyS')
  await waitFor('document.querySelector(".dict-icons [aria-pressed=true]")')
  await key('Escape')
  await waitFor('!!document.querySelector(".deck-grid")')

  await click('初级日语', '.deck-card')
  await click('拼写自测')
  await waitFor('!!document.querySelector(".spell-tiles")', 'Japanese defaults to tiles')
  await key('m', 'KeyM')
  await setField('.spell-input', 'ちょうみん')
  await evaluate('document.querySelector(".spell-input").form.requestSubmit()')
  await waitFor('document.querySelector(".study-stage")?.innerText.includes("学习结束")', 'validated Japanese typing')
  await key('Escape')
  await click('常用英语', '.deck-card')
  await click('拼写自测')
  await waitFor('!!document.querySelector(".spell-input")', 'English defaults to keyboard')
  await key('m', 'KeyM')
  await waitFor('!!document.querySelector(".spell-tiles")', 'English tiles')
  for (const letter of 'habitat') await click(letter, '.spell-tiles')
  await key('Enter')
  await waitFor('document.querySelector(".study-stage")?.innerText.includes("学习结束")', 'validated English tiles')
  await key('k', 'KeyK', { ctrlKey: true })
  await setField('dialog input', 'habitat')
  await waitFor('document.querySelector("dialog .word-card-front")?.textContent === "habitat"')
  await evaluate('document.querySelector("dialog .word-card-main").click()')
  await waitFor('document.querySelector(".modal-title")?.textContent === "词卡回顾"')
  await click('✕', 'dialog')

  await click('设置与 WebDAV 同步', '.sidebar')
  await checkSelection()
  await evaluate('window.inkMemo.saveDav({serverUrl:"https://dav.inkmemo.test/dav/", username:"smoke", password:"fixture-secret", remoteFolder:"InkMemo"})')
  await evaluate('window.inkMemo.sync("library")')
  await evaluate('window.inkMemo.sync("library")')
  await evaluate('window.inkMemo.sync("audio")')
  assert(server.has('/dav/InkMemo/catalog.json.gz'))
  assert(server.has('/dav/InkMemo/progress.json.gz'))
  assert(server.has('/dav/InkMemo/word-audio.zip'))
  assert(requests.some(([method, pathname, headers]) => method === 'GET' && pathname.endsWith('catalog.json.gz') && headers.has('If-None-Match')))
  await click('导出完整备份 ZIPlibrary.json 与 word-audio.zip导出 →')
  for (let i = 0; !fs.existsSync(exported) && i < 100; i++) await delay(50)
  const backup = new AdmZip(exported)
  assert(backup.getEntry('library.json'))
  assert(backup.getEntry('word-audio.zip'))

  const dropped = path.join(temporary, 'drag-test.txt')
  fs.writeFileSync(dropped, 'draft :: 拖入测试')
  await evaluate("document.body.insertAdjacentHTML('beforeend', '<input id=smoke-file type=file hidden>')")
  const debuggerClient = window.webContents.debugger
  try {
    debuggerClient.attach('1.3')
    const { root } = await debuggerClient.sendCommand('DOM.getDocument')
    const { nodeId } = await debuggerClient.sendCommand('DOM.querySelector', { nodeId: root.nodeId, selector: '#smoke-file' })
    await debuggerClient.sendCommand('DOM.setFileInputFiles', { nodeId, files: [dropped] })
    await evaluate(`(() => {
      const transfer = new DataTransfer()
      transfer.items.add(document.querySelector('#smoke-file').files[0])
      document.querySelector('.window-shell').dispatchEvent(new DragEvent('drop', { dataTransfer: transfer, bubbles: true, cancelable: true }))
    })()`)
  } finally {
    if (debuggerClient.isAttached()) debuggerClient.detach()
  }
  await waitFor('document.querySelector(".side-tree")?.innerText.includes("drag-test")', 'window-level file drop')
  assert.deepEqual(errorLog, [])
  console.log('Electron passed: Anki import, file drop, workshop edit, FSRS rating/undo, Japanese input, English tiles, search and review, text selection, independent DAV tracks, backup')
}

fs.writeFileSync(path.join(data, 'settings.json'), '{"shuffle":false,"autoPronounce":false}')
app.on('browser-window-created', (_event, created) => {
  window = created
  created.webContents.setBackgroundThrottling(false)
  created.webContents.on('console-message', (message) => { if (message.level === 'error') errorLog.push(message.message) })
  created.webContents.once('did-finish-load', () => { void run().then(() => app.exit(0)).catch(async (error) => {
    console.error(error)
    console.error(await evaluate('document.body.innerText').catch(() => '<unavailable>'))
    console.error(errorLog)
    app.exit(1)
  }) })
})
void buildFixture().then(() => require('../dist/main/main.js')).catch((error) => { console.error(error); app.exit(1) })
setTimeout(() => { console.error('Electron smoke timed out'); app.exit(2) }, 60000).unref()
process.on('exit', () => {
  if (path.dirname(temporary) === path.resolve(os.tmpdir())) {
    try { fs.rmSync(temporary, { recursive: true, force: true }) } catch { /* Electron can still hold its cache open. */ }
  }
})
