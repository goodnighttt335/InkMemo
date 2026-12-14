import { describe, expect, it } from 'vitest'
import { compareVersions, parseVersionJson } from '../src/main/update'

describe('release update policy', () => {
  it('compares semantic versions properly', () => {
    expect(compareVersions('0.2.1', '0.2.0')).toBeGreaterThan(0)
    expect(compareVersions('0.2.0', '0.2.0')).toBe(0)
    expect(compareVersions('0.10.0', '0.2.0')).toBeGreaterThan(0)
    expect(compareVersions('0.1.9', '0.2.0')).toBeLessThan(0)
  })

  it('parses version.json and detects updates', () => {
    const info = parseVersionJson(
      JSON.stringify({ versionCode: 3, minVersionCode: 1, tag: 'v0.2.1', sha256: 'a'.repeat(64), notes: '修复同步\n优化界面', extra: 1 }),
      '0.2.0',
    )
    expect(info.hasUpdate).toBe(true)
    expect(info.latestTag).toBe('v0.2.1')
    expect(info.notes).toBe('修复同步\n优化界面')
    expect(info.downloadUrl).toBe('https://github.com/goodnighttt335/InkMemo/releases/tag/v0.2.1')
  })

  it('rejects malformed tags', () => {
    expect(() => parseVersionJson(JSON.stringify({ tag: '../evil' }), '0.2.0')).toThrow()
  })
})
