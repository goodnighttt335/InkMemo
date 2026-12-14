import React, { useState } from 'react'
import type { DavConfig, PublicSettings, Snapshot } from '../shared/api'
import { Header, IndexCard } from './ui'

export function Settings({ snapshot, settings, saveDav, sync, busy, importFiles, backup, cleanup, checkUpdate }: {
  snapshot: Snapshot; settings: (patch: Partial<PublicSettings>) => void; saveDav: (config: DavConfig) => Promise<boolean>;
  sync: (track: 'library' | 'audio') => void; busy: 'library' | 'audio' | null;
  importFiles: () => void; backup: () => void; cleanup: () => void; checkUpdate: () => void;
}) {
  const prefs = snapshot.settings
  const [dav, setDav] = useState<DavConfig>({ ...prefs.dav, password: '' })
  const [saving, setSaving] = useState(false)
  const [limit, setLimit] = useState(String(prefs.dailyLimit))
  const configured = prefs.dav.hasPassword && !!prefs.dav.username
  const labels = { serverUrl: '服务器地址', username: '账号', password: '第三方应用密码', remoteFolder: '远端目录' }
  function toggle(key: 'autoPronounce' | 'shuffle' | 'pureWhite', title: string, description: string) {
    return <label className="opt-row"><span><strong>{title}</strong><span className="opt-desc">{description}</span></span>
      <input type="checkbox" checked={prefs[key]} onChange={(event) => settings({ [key]: event.target.checked })} /></label>
  }
  return <section className="view-scroll">
    <Header title="设置与 WebDAV 同步" sub={configured ? '坚果云已配置' : '坚果云未配置'} />
    <div className="settings-grid">
      <div className="panel-stack">
        <IndexCard title="显示与学习" stamp="PREFERENCES">
          {toggle('pureWhite', '纯白高对比', '关闭时使用暖纸白')}
          <label className="opt-row"><strong>字号大小</strong>
            <select className="ink-select control" value={prefs.fontScale} onChange={(event) => settings({ fontScale: Number(event.target.value) })}>
              <option value="1">标准</option><option value="1.15">偏大</option><option value="1.3">超大</option>
            </select>
          </label>
          <form className="opt-row" onSubmit={(event) => { event.preventDefault(); if (limit !== '') settings({ dailyLimit: Number(limit) }) }}>
            <label htmlFor="daily-limit"><strong>默认每日新卡目标</strong><span className="opt-desc">0 为不限</span></label>
            <div className="inline-actions"><input id="daily-limit" className="ink-input numeric" type="number" min="0" max="100000" step="1"
              value={limit} onChange={(event) => setLimit(event.target.value)} /><button className="btn sm">保存</button></div>
          </form>
          {toggle('shuffle', '随机学习顺序', '在共享内核的复习分桶内打乱')}
          {toggle('autoPronounce', '翻面 / 拼对后自动朗读', '优先播放本地录音')}
        </IndexCard>
        <IndexCard title="文件、备份与音频维护" stamp="FILES">
          <button className="opt-row opt-button" onClick={importFiles}><span><strong>导入词库 / 离线音频包</strong><span className="opt-desc">.apkg / .txt / .csv / library.json / word-audio.zip</span></span><span className="pill">打开 →</span></button>
          <button className="opt-row opt-button" onClick={backup}><span><strong>导出完整备份 ZIP</strong><span className="opt-desc">library.json 与 word-audio.zip</span></span><span className="pill">导出 →</span></button>
          <button className="opt-row opt-button" onClick={cleanup}><span><strong>清理废弃离线音频</strong><span className="opt-desc">本地录音 {snapshot.recordings} 条</span></span><span className="pill">扫描清理</span></button>
          <button className="opt-row opt-button" onClick={checkUpdate}><span><strong>检查软件更新</strong><span className="opt-desc">读取 GitHub Releases 最新版本</span></span><span className="pill">检查 →</span></button>
        </IndexCard>
      </div>
      <div className="panel-stack">
        <IndexCard title="WebDAV 坚果云账号配置" stamp="WEBDAV">
          <form className="panel-form" onSubmit={async (event) => {
            event.preventDefault()
            setSaving(true)
            try { if (await saveDav(dav)) setDav({ ...dav, password: '' }) } finally { setSaving(false) }
          }}>
            {(['serverUrl', 'username', 'password', 'remoteFolder'] as const).map((key) => <label className="field" key={key}><span>{labels[key]}</span>
              <input className="ink-input" type={key === 'password' ? 'password' : key === 'serverUrl' ? 'url' : 'text'}
                autoComplete="off" spellCheck={false} placeholder={key === 'password' && configured ? '已保存，留空沿用' : undefined}
                value={dav[key] ?? ''} onChange={(event) => setDav({ ...dav, [key]: event.target.value })} />
            </label>)}
            <button className="btn solid" disabled={saving || busy != null}>保存配置</button>
          </form>
        </IndexCard>
        <IndexCard title="独立双轨同步" stamp="SYNC ACTIONS">
          <div className="panel-form">
            <button className="btn solid sync-action" disabled={!configured || busy != null} onClick={() => sync('library')}>
              <span>同步词库与进度</span><span>{busy === 'library' ? '同步中…' : 'ETag 增量 →'}</span></button>
            <button className="btn sync-action" disabled={!configured || busy != null} onClick={() => sync('audio')}>
              <span>同步离线音频包</span><span>{busy === 'audio' ? '同步中…' : '按需增量 →'}</span></button>
          </div>
        </IndexCard>
      </div>
    </div>
  </section>
}
