import type { ReleaseUpdateInfo } from '../shared/api'

const RELEASES_BASE = 'https://github.com/goodnighttt335/InkMemo/releases'
const VERSION_JSON_URL = `${RELEASES_BASE}/latest/download/version.json`
const MAX_POLICY_BYTES = 16 * 1024

export function compareVersions(a: string, b: string): number {
  const pa = a.replace(/^v/i, '').split('.').map((n) => Number.parseInt(n, 10) || 0)
  const pb = b.replace(/^v/i, '').split('.').map((n) => Number.parseInt(n, 10) || 0)
  const len = Math.max(pa.length, pb.length, 3)
  for (let i = 0; i < len; i++) {
    const diff = (pa[i] ?? 0) - (pb[i] ?? 0)
    if (diff !== 0) return diff
  }
  return 0
}

export function parseVersionJson(raw: string, currentVersion: string): ReleaseUpdateInfo {
  const parsed = JSON.parse(raw) as Record<string, unknown>
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error('更新清单格式无效')
  const tag = typeof parsed.tag === 'string' ? parsed.tag.trim() : ''
  if (!/^v[0-9]+\.[0-9]+\.[0-9]+$/.test(tag)) throw new Error('更新标签格式无效')
  const latestVersion = tag.slice(1)
  const notes = typeof parsed.notes === 'string' ? parsed.notes.trim() : ''
  return {
    currentVersion,
    latestTag: tag,
    latestVersion,
    hasUpdate: compareVersions(latestVersion, currentVersion) > 0,
    notes,
    downloadUrl: `${RELEASES_BASE}/tag/${tag}`,
  }
}

export async function fetchLatestUpdate(currentVersion: string): Promise<ReleaseUpdateInfo> {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 15000)
  try {
    const res = await fetch(VERSION_JSON_URL, {
      headers: { 'Cache-Control': 'no-cache' },
      signal: controller.signal,
    })
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    const text = await res.text()
    if (Buffer.byteLength(text, 'utf8') > MAX_POLICY_BYTES) throw new Error('更新清单过大')
    return parseVersionJson(text, currentVersion)
  } finally {
    clearTimeout(timer)
  }
}
