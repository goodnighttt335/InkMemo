const assert = require('node:assert/strict')
const { spawn } = require('node:child_process')
const fs = require('node:fs')
const net = require('node:net')
const os = require('node:os')
const path = require('node:path')

async function reservePort() {
  const portProbe = net.createServer()
  return new Promise((resolve, reject) => {
    portProbe.once('error', reject)
    portProbe.listen(0, '127.0.0.1', () => {
      const { port } = portProbe.address()
      portProbe.close((error) => error ? reject(error) : resolve(port))
    })
  })
}

async function run() {
  const source = process.argv[2]
  if (!source) throw new Error('Pass the path to the packaged portable EXE.')
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'inkmemo-portable-'))
  fs.mkdirSync(path.join(dir, 'InkMemoData'))
  const executable = path.join(dir, 'InkMemo-test.exe')
  fs.copyFileSync(source, executable)
  const port = await reservePort()
  const child = spawn(executable, [`--remote-debugging-port=${port}`, '--remote-debugging-address=127.0.0.1'], {
    cwd: dir, windowsHide: true, stdio: 'ignore',
  })
  const exited = new Promise((resolve) => child.once('exit', resolve))
  let socket
  const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
  try {
    let page
    for (let i = 0; i < 100 && !page; i++) {
      try {
        const entries = await (await fetch(`http://127.0.0.1:${port}/json/list`, { signal: AbortSignal.timeout(1000) })).json()
        page = entries.find((item) => item.url.endsWith('/app.asar/dist/renderer/index.html'))
      } catch { /* The portable extraction can take a few seconds. */ }
      if (!page) await delay(500)
    }
    assert(page, 'The packaged renderer did not launch')
    const url = new URL(page.webSocketDebuggerUrl)
    assert.equal(url.host, `127.0.0.1:${port}`)
    socket = new WebSocket(url)
    await new Promise((resolve, reject) => {
      socket.addEventListener('open', resolve, { once: true })
      socket.addEventListener('error', reject, { once: true })
    })
    let nextId = 0
    const evaluate = (expression) => new Promise((resolve, reject) => {
      const id = ++nextId
      const ensureResponse = setTimeout(() => reject(new Error('Packaged app did not answer')), 5000)
      function response(event) {
        const result = JSON.parse(event.data)
        if (result.id !== id) return
        clearTimeout(ensureResponse)
        socket.removeEventListener('message', response)
        if (result.error || result.result?.exceptionDetails) reject(new Error(JSON.stringify(result)))
        else resolve(result.result?.result?.value)
      }
      socket.addEventListener('message', response)
      socket.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression, returnByValue: true, awaitPromise: true } }))
    })
    let opened = false
    for (let i = 0; i < 20 && !opened; i++) {
      opened = await evaluate('!!document.querySelector(".sidebar")')
      if (!opened) await delay(200)
    }
    assert.equal(opened, true, 'React renders the installed IPC-backed library')
    const snapshot = await evaluate('window.inkMemo.snapshot()')
    assert.deepEqual(snapshot.library.cards, [])
    assert(fs.existsSync(path.join(dir, 'InkMemoData', 'library.json')))
    await evaluate('setTimeout(() => void window.inkMemo.window("close"), 100); true')
    await Promise.race([exited, delay(5000)])
    console.log('Windows portable EXE launched and rendered using its isolated InkMemoData directory.')
  } finally {
    socket?.close()
    if (child.exitCode === null) child.kill()
    if (path.dirname(dir) === path.resolve(os.tmpdir())) {
      try { fs.rmSync(dir, { recursive: true, force: true }) } catch { /* Launcher may temporarily hold its extracted files. */ }
    }
  }
}
run().catch((error) => { console.error(error); process.exitCode = 1 })
