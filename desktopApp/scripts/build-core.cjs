const { spawnSync } = require('node:child_process')
const { copyFileSync, mkdirSync, readdirSync } = require('node:fs')
const { resolve, join } = require('node:path')

const repo = resolve(__dirname, '../..')
const task = ':shared:jsNodeProductionLibraryDistribution'
const windows = process.platform === 'win32'
const result = spawnSync(windows ? 'cmd.exe' : 'sh',
  windows ? ['/d', '/s', '/c', 'gradlew.bat', task, '--console=plain'] : ['gradlew', task, '--console=plain'],
  { cwd: repo, stdio: 'inherit' })
if (result.error) throw result.error
if (result.status !== 0) process.exit(result.status ?? 1)

const source = join(repo, 'shared', 'build', 'dist', 'js', 'productionLibrary')
const destination = resolve(__dirname, '../dist/core')
mkdirSync(destination, { recursive: true })
for (const name of readdirSync(source)) {
  if (name.endsWith('.js') || name.endsWith('.d.ts')) copyFileSync(join(source, name), join(destination, name))
}
