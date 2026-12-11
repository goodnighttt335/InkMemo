import type { DavConfig } from '../shared/api'

export interface Version { etag: string | null; modified: string | null }
export interface Download extends Version { body: Buffer | null }

export function validateDav(config: DavConfig): DavConfig {
  let url: URL
  try { url = new URL(config.serverUrl.trim()) } catch { throw new Error('请输入有效的 HTTPS 服务器地址。') }
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) {
    throw new Error('服务器必须使用不含凭据或参数的 HTTPS 地址。')
  }
  const folders = config.remoteFolder.split('/').map((segment) => segment.trim()).filter(Boolean)
  if (folders.some((segment) => segment === '.' || segment === '..' || segment.includes('\\'))) throw new Error('远端目录包含无效路径。')
  const username = config.username.trim()
  if (!username || username.includes(':')) throw new Error('请输入有效的 WebDAV 账号。')
  return { serverUrl: url.href.replace(/\/*$/, '/'), username, remoteFolder: folders.join('/'), password: config.password }
}

export class WebDav {
  private readonly config: DavConfig
  constructor(config: DavConfig, private readonly transport: typeof fetch = fetch) {
    this.config = validateDav(config)
    if (!config.password) throw new Error('请先保存 WebDAV 第三方应用密码。')
  }

  private url(parts: string[]) {
    return this.config.serverUrl + parts.map(encodeURIComponent).join('/')
  }

  private async request(url: string, method: string, headers: Record<string, string> = {}, bytes?: Buffer) {
    const auth = Buffer.from(`${this.config.username}:${this.config.password}`).toString('base64')
    const response = await this.transport(url, {
      method, redirect: 'error', signal: AbortSignal.timeout(120_000),
      headers: { Authorization: `Basic ${auth}`, 'Accept-Encoding': 'identity', ...headers },
      body: bytes ? new Uint8Array(bytes) : undefined,
    })
    if ([401, 403].includes(response.status)) throw new Error('WebDAV 认证或权限错误，请检查第三方应用密码和远端目录。')
    if (response.status === 412) throw new Error('远端文件已被其他设备更新，请重试同步。')
    return response
  }

  private folders() { return this.config.remoteFolder.split('/').filter(Boolean) }
  private file(name: string) { return this.url([...this.folders(), ...name.split('/')]) }

  async ensureFolder(extra: string[] = []) {
    const parent: string[] = []
    for (const segment of [...this.folders(), ...extra]) {
      parent.push(segment)
      const response = await this.request(this.url(parent) + '/', 'MKCOL')
      await response.body?.cancel()
      if (!response.ok && response.status !== 405) throw new Error(`无法创建远端目录（HTTP ${response.status}）。`)
    }
  }

  async read(name: string, limit: number, etag?: string): Promise<Download | null> {
    const response = await this.request(this.file(name), 'GET', etag ? { 'If-None-Match': etag } : {})
    const version = this.version(response)
    if (response.status === 304) return { ...version, etag: version.etag ?? etag ?? null, body: null }
    if (response.status === 404) {
      await response.body?.cancel()
      return null
    }
    if (response.status !== 200 || !response.body) {
      await response.body?.cancel()
      throw new Error(`无法下载 ${name}（HTTP ${response.status}）。`)
    }
    const reader = response.body.getReader()
    let size = 0
    const chunks: Uint8Array[] = []
    try {
      for (;;) {
        const { value, done } = await reader.read()
        if (done) break
        size += value.byteLength
        if (size > limit) throw new Error(`${name} 超过下载大小限制。`)
        chunks.push(value)
      }
    } finally {
      await reader.cancel()
    }
    return { ...version, body: Buffer.concat(chunks, size) }
  }

  async write(name: string, bytes: Buffer, prior: Version | null) {
    const headers: Record<string, string> = { 'Content-Type': name.endsWith('.gz') ? 'application/gzip' : 'application/zip' }
    if (!prior) headers['If-None-Match'] = '*'
    else if (prior.etag && !prior.etag.startsWith('W/')) headers['If-Match'] = prior.etag
    else if (prior.modified) headers['If-Unmodified-Since'] = prior.modified
    else throw new Error(`服务器未提供可安全更新 ${name} 的版本信息。`)
    const response = await this.request(this.file(name), 'PUT', headers, bytes)
    await response.body?.cancel()
    if (!response.ok) throw new Error(`无法上传 ${name}（HTTP ${response.status}）。`)
    return this.version(response)
  }

  private version(response: Response): Version {
    return { etag: response.headers.get('etag'), modified: response.headers.get('last-modified') }
  }
}
