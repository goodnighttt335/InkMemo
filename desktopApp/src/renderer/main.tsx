import React, { useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import type { DavConfig, ExportRequest, PublicSettings, ReleaseUpdateInfo, Snapshot, StudyCard, StudyOptions, StudyState } from '../shared/api'
import { Overview, Sidebar, WordViews, type View } from './Overview'
import { Settings } from './Settings'
import { Study } from './Study'
import { Workshop } from './Workshop'
import { Actions, DictionaryBody, Hole, IconButton, Key, Logo, Modal, api, displayText, firstLine, folderPath, useDescription } from './ui'
import './style.css'

type Panel =
  | { type: 'search' | 'new' | 'import' | 'practice' }
  | { type: 'item' | 'rename' | 'move' | 'review' | 'limit'; id: string; folder?: boolean }
  | { type: 'confirm'; title: string; text: string; action: () => void }
  | { type: 'update'; info: ReleaseUpdateInfo }

function App() {
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null)
  const [view, setView] = useState<View>('home')
  const [deckId, setDeckId] = useState<string | null>(null)
  const [cardId, setCardId] = useState<string | null>(null)
  const [study, setStudy] = useState<StudyState | null>(null)
  const [panel, setPanel] = useState<Panel | null>(null)
  const [message, setMessage] = useState('')
  const [fatal, setFatal] = useState('')
  const [busy, setBusy] = useState<'library' | 'audio' | null>(null)
  const [syncLabel, setSyncLabel] = useState('')
  const toastTimer = useRef<number | undefined>()
  const utterance = useRef(0)
  const playback = useRef<HTMLAudioElement | null>(null)
  const started = useRef(false)
  const deck = snapshot?.library.decks.find((item) => item.id === deckId)
  const mac = /Mac/.test(navigator.platform)
  const close = () => setPanel(null)

  function toast(note: string) {
    window.clearTimeout(toastTimer.current)
    setMessage(note)
    toastTimer.current = window.setTimeout(() => setMessage(''), 6000)
  }
  const messageOf = (error: unknown) => (error instanceof Error ? error.message : String(error))
    .replace(/^Error invoking remote method '[^']+': (?:Error: )?/, '')
  async function refresh() {
    const current = await api.snapshot()
    setSnapshot(current)
    return current
  }
  async function attempt<T>(operation: () => Promise<T>): Promise<T | undefined> {
    try { return await operation() } catch (error) { toast(messageOf(error)); return undefined }
  }
  useEffect(() => {
    void refresh().then((data) => {
      if (data.recovery) toast(data.recovery)
      void api.checkUpdate().then((info) => {
        if (info.hasUpdate) setPanel((current) => current ?? { type: 'update', info })
      }).catch(() => {})
    }).catch((error) => setFatal(messageOf(error)))
    return () => { window.clearTimeout(toastTimer.current) }
  }, [])
  useEffect(() => {
    document.body.classList.toggle('pure-white', !!snapshot?.settings.pureWhite)
    document.body.classList.toggle('size-lg', snapshot?.settings.fontScale === 1.15)
    document.body.classList.toggle('size-xl', snapshot?.settings.fontScale === 1.3)
    document.body.classList.toggle('os-mac', mac)
  }, [snapshot?.settings.pureWhite, snapshot?.settings.fontScale, mac])
  useEffect(() => {
    const shortcuts = (event: KeyboardEvent) => {
      if (event.key.toLowerCase() === 'k' && (event.ctrlKey || event.metaKey)) {
        event.preventDefault()
        setPanel({ type: 'search' })
      } else if (event.key === 'Escape' && !panel && view === 'study') {
        event.preventDefault()
        navigate('home')
      }
    }
    document.addEventListener('keydown', shortcuts)
    return () => document.removeEventListener('keydown', shortcuts)
  }, [view, panel])

  function stopAudio() {
    utterance.current++
    playback.current?.pause()
    playback.current = null
    window.speechSynthesis.cancel()
  }
  function navigate(next: View) {
    stopAudio()
    close()
    setView(next)
  }
  function openDeck(id: string, selected: string | null = null) {
    setDeckId(id)
    setCardId(selected)
    navigate('deck')
  }
  function confirm(title: string, text: string, action: () => void) { setPanel({ type: 'confirm', title, text, action }) }

  function speak(card: StudyCard, automatic = false) {
    stopAudio()
    const token = utterance.current
    void (async () => {
      try {
        const data = await api.audio(card.front, card.back)
        if (token !== utterance.current) return
        if (data) {
          try {
            const player = new Audio(data)
            playback.current = player
            await player.play()
            return
          } catch { /* Try a local system voice if the recording cannot be decoded. */ }
        }
        const detail = await api.describe(card.front, card.back)
        if (token !== utterance.current) return
        const voice = speechSynthesis.getVoices().find((item) => item.localService && item.lang.toLowerCase().startsWith(detail.language ?? '—'))
        if (voice && detail.speech) {
          const message = new SpeechSynthesisUtterance(detail.speech)
          message.voice = voice
          message.lang = voice.lang
          speechSynthesis.speak(message)
        } else if (!automatic) toast('此词条没有录音，系统也没有可用的离线语音。')
      } catch (error) { if (!automatic && token === utterance.current) toast(messageOf(error)) }
    })()
  }
  useEffect(() => { speechSynthesis.getVoices() }, [])

  async function change(operation: string, payload: Record<string, unknown>) {
    return attempt(async () => {
      const id = await api.change(operation, payload)
      const current = await refresh()
      if (view === 'deck' && !current.library.decks.some((item) => item.id === deckId)) navigate('home')
      return id
    })
  }
  function star(card: StudyCard) {
    void change('star', { id: card.id }).then((result) => {
      if (view === 'study' && result !== undefined) setStudy((state) =>
        state?.card?.id === card.id ? { ...state, card: { ...state.card, star: !state.card.star } } : state)
    })
  }
  function start(options: StudyOptions = {}) {
    if (started.current) return
    started.current = true
    stopAudio()
    close()
    void attempt(async () => {
      const state = await api.startStudy(options)
      setDeckId(options.decks?.length === 1 ? options.decks[0] : null)
      setStudy(state)
      setView('study')
    }).finally(() => { started.current = false })
  }
  async function studyAction(command: string, input?: string) {
    return attempt(async () => {
      const state = await api.study(command, input)
      setStudy(state)
      if (command === 'rate' || command === 'undo' || command === 'check') {
        const current = await refresh()
        if (current.settings.autoPronounce && state.speak) {
          const card = current.library.cards.find((item) => item.id === state.speak)
          if (card) speak(card, true)
        }
      } else if (snapshot?.settings.autoPronounce && state.speak && state.card?.id === state.speak) speak(state.card, true)
      if (state.notice && !state.spell) toast(state.notice)
      return state
    })
  }
  async function importFlow(files?: File[]) {
    if (panel?.type === 'import') close()
    await attempt(async () => {
      const note = files ? await api.importDropped(files) : await api.importFiles()
      if (note) { await refresh(); toast(note) }
    })
  }
  function exportFiles(request: ExportRequest) {
    void attempt(async () => { const note = await api.exportFiles(request); if (note) toast(note) })
  }
  function cleanup() {
    void attempt(async () => {
      const found = await api.scanAudio()
      if (!found.count) return toast('没有需要清理的离线录音。')
      confirm('清理废弃离线音频', `发现 ${found.count} 条不再对应词卡的录音（约 ${Math.ceil(found.bytes / 1024)} KB）。清理仅作用于本机，远端仍有这些录音时，同步可再次下载。`, () => {
        void attempt(async () => { const count = await api.cleanAudio(); await refresh(); toast(`已清理 ${count} 条离线录音`) })
      })
    })
  }
  function saveSettings(patch: Partial<PublicSettings>) {
    void attempt(async () => { await api.saveSettings(patch); await refresh() })
  }
  async function saveDav(config: DavConfig) {
    return !!await attempt(async () => { await api.saveDav(config); await refresh(); setSyncLabel(''); toast('WebDAV 配置已保存'); return true })
  }
  function sync(track: 'library' | 'audio') {
    if (!snapshot?.settings.dav.hasPassword) { navigate('settings'); return toast('请先填写坚果云账号和应用密码。') }
    if (busy) return
    setBusy(track)
    void attempt(async () => {
      try {
        const result = await api.sync(track)
        await refresh()
        setSyncLabel(track === 'library' ? '词库已同步' : '录音已同步')
        toast(result)
      } catch (error) { setSyncLabel('同步失败'); throw error }
      finally { setBusy(null) }
    })
  }

  function showPanel() {
    if (!snapshot || !panel) return null
    const library = snapshot.library
    if (panel.type === 'confirm') return <Modal key="confirm" title={panel.title} close={close}>
      <div className="modal-body">{panel.text}</div><div className="modal-actions">
        <button className="btn sharp" onClick={close}>取消</button>
        <button className="btn sharp solid" onClick={() => { close(); panel.action() }}>确认</button></div>
    </Modal>
    if (panel.type === 'update') return <Modal key="update" title="发现新版本" close={close}>
      <div className="modal-body">
        <div>当前版本 v{panel.info.currentVersion} → {panel.info.latestTag}</div>
        {panel.info.notes && <div style={{ marginTop: 8, whiteSpace: 'pre-wrap' }}>{panel.info.notes}</div>}
      </div>
      <div className="modal-actions">
        <button className="btn sharp" onClick={close}>稍后</button>
        <button className="btn sharp solid" onClick={() => {
          close(); void attempt(() => api.openExternal(panel.info.downloadUrl))
        }}>前往下载</button>
      </div>
    </Modal>
    if (panel.type === 'search') return <Search close={close} openDeck={openDeck} review={(id) => setPanel({ type: 'review', id })} speak={(card) => speak(card)} />
    if (panel.type === 'import') return <Modal title="导入词库与发音" close={close}>
      <button className="import-drop-box" onClick={() => void importFlow()}><strong>拖入文件，或点击选择</strong>
        <span>.apkg / .txt / .csv / library.json / word-audio.zip</span></button>
    </Modal>
    if (panel.type === 'practice') return <Modal title="自由练习" close={close}>
      <div className="modal-body">练习结果不写入排期，也不计入今日新学。</div>
      {([['', '全部卡片'], ['DUE', '到期复习'], ['NEW', '未学新词'], ['STARRED', '已收藏']] as const).map(([filter, label]) =>
        <button key={label} className="btn sharp" onClick={() => start({ decks: deckId ? [deckId] : [], free: true, filters: filter ? [filter] : [] })}>{label}</button>)}
    </Modal>
    if (panel.type === 'review') {
      const card = library.cards.find((item) => item.id === panel.id)
      return card ? <ReviewModal card={card} close={close} speak={speak} star={star}
        master={() => void change('master', { id: card.id })} edit={() => openDeck(card.deck, card.id)} /> : null
    }
    if (panel.type === 'new') return <ItemForm key="new" snapshot={snapshot} close={close} save={async (name, folder, kind) => {
      const id = await change(kind === 'folder' ? 'addFolder' : 'addDeck', { folder, name })
      if (id) { if (kind === 'deck') openDeck(id); else close() }
    }} />
    if (!('id' in panel)) return null
    const item = panel.folder ? library.folders.find((entry) => entry.id === panel.id) : library.decks.find((entry) => entry.id === panel.id)
    if (!item) return null
    if (panel.type === 'rename') return <ItemForm key="rename" snapshot={snapshot} close={close} name={item.name} save={async (name) => {
      const id = await change(panel.folder ? 'renameFolder' : 'renameDeck', { id: item.id, name })
      if (id !== undefined) close()
    }} />
    if (panel.type === 'move') return <MoveForm snapshot={snapshot} close={close} save={async (folder) => {
      if (await change('moveDeck', { id: item.id, folder }) !== undefined) close()
    }} />
    if (panel.type === 'limit') return <LimitForm initial={snapshot.settings.dailyLimits[item.id] ?? snapshot.settings.dailyLimit} close={close} save={(value) => {
      saveSettings({ dailyLimits: { ...snapshot.settings.dailyLimits, [item.id]: value } }); close()
    }} />
    return <Modal title={item.name} close={close}>
      <button className="btn sharp" onClick={() => setPanel({ ...panel, type: 'rename' })}>重命名</button>
      {!panel.folder && 'spell' in item && <>
        <button className="btn sharp" onClick={() => void change('deckSpelling', { id: item.id, enabled: !item.spell })}>
          学习中默写：{item.spell ? '已开启' : '已关闭'}</button>
        <button className="btn sharp" onClick={() => setPanel({ ...panel, type: 'move' })}>移动牌组</button>
        <button className="btn sharp" onClick={() => setPanel({ ...panel, type: 'limit' })}>每日新卡目标</button>
        <button className="btn sharp" onClick={() => confirm('重置进度', '清除该牌组的认词及默写排期？', () => void change('resetDeck', { id: item.id }))}>重置进度</button>
        <button className="btn sharp" onClick={() => { close(); exportFiles({ kind: 'txt', id: item.id }) }}>导出 TXT</button>
      </>}
      <button className="btn sharp" onClick={() => { close(); exportFiles({ kind: panel.folder ? 'folder' : 'deck', id: item.id }) }}>导出 ZIP</button>
      <button className="btn sharp" onClick={() => confirm('删除确认', `删除「${item.name}」及其中卡片和学习进度？`,
        () => void change(panel.folder ? 'deleteFolder' : 'deleteDeck', { id: item.id }))}>删除{panel.folder ? '文件夹' : '牌组'}</button>
    </Modal>
  }

  if (!snapshot) return <main className="loading-page"><Logo /><h1>墨记 InkMemo</h1>
    {fatal ? <><p role="alert">{fatal}</p><button className="btn" onClick={() => void refresh().catch((error) => setFatal(messageOf(error)))}>重试</button></> : <p>正在读取词库…</p>}</main>
  const importPanel = () => setPanel({ type: 'import' })
  return <div className="window-shell" onDragOver={(event) => {
    if (event.dataTransfer.types.includes('Files')) { event.preventDefault(); event.dataTransfer.dropEffect = 'copy' }
  }} onDrop={(event) => { event.preventDefault(); if (event.dataTransfer.files.length) void importFlow([...event.dataTransfer.files]) }}>
    <div className="titlebar">
      <div className="tb-left">
        <Logo /><span className="app-name">墨记</span><span className="app-tag">DESKTOP</span>
      </div>
      <div className="tb-center"><button className="cmd-trigger" onClick={() => setPanel({ type: 'search' })}>
        <span>搜索词条、释义或跳转牌组…</span><Key>{mac ? '⌘ K' : 'Ctrl K'}</Key></button></div>
      <div className="tb-right"><button className="sync-pill" disabled={busy != null} onClick={() => sync('library')}>
        <span>●</span><span>{busy ? '同步中…' : syncLabel || (snapshot.settings.dav.hasPassword ? '坚果云 · 同步词库' : '坚果云未配置')}</span></button>
        <div className="win-controls">{([['minimize', '─', '最小化'], ['maximize', '□', '最大化'], ['close', '✕', '关闭']] as const).map(([action, icon, label]) =>
          <button key={action} className="win-btn" title={label} aria-label={label} onClick={() => void api.window(action)}>{icon}</button>)}</div>
      </div>
    </div>
    <div className="app-body">
      <Sidebar snapshot={snapshot} view={view} deck={deckId} open={openDeck} navigate={navigate} newDeck={() => setPanel({ type: 'new' })}
        importFiles={importPanel} folderMenu={(folder) => setPanel({ type: 'item', id: folder.id, folder: true })} />
      <main className="main-pane">
        {(view === 'home' || view === 'deck' && !deck) && <Overview snapshot={snapshot} open={openDeck} importFiles={importPanel}
          start={(id) => start(id ? { decks: [id] } : {})} spell={(id) => start({ decks: [id], spelling: true })} />}
        {view === 'deck' && deck && <Workshop key={`${deck.id}/${cardId ?? ''}`} deck={deck} snapshot={snapshot} initialCard={cardId}
          speak={speak} review={(id) => setPanel({ type: 'review', id })} change={change} confirm={confirm} start={(spelling) => start({ decks: [deck.id], spelling })}
          practice={() => setPanel({ type: 'practice' })} more={() => setPanel({ type: 'item', id: deck.id })} />}
        {view === 'study' && study && <Study state={study} deck={deck?.name ?? '全库学习'} speak={speak} star={star}
          exit={() => navigate('home')} action={studyAction} />}
        {(view === 'today' || view === 'starred' || view === 'all') && <WordViews key={view} view={view} snapshot={snapshot} speak={speak}
          review={(id) => setPanel({ type: 'review', id })} practice={() => start({ free: true, filters: ['STARRED'] })} />}
        {view === 'settings' && <Settings snapshot={snapshot} settings={saveSettings} saveDav={saveDav} sync={(track) =>
          track === 'audio' ? confirm('同步离线音频', '与坚果云合并缺少的录音，保留本机已有的同键录音。', () => sync(track)) : sync(track)}
          busy={busy} importFiles={importPanel} backup={() => exportFiles({ kind: 'backup' })} cleanup={cleanup}
          checkUpdate={() => void attempt(async () => {
            const info = await api.checkUpdate()
            if (info.hasUpdate) setPanel({ type: 'update', info })
            else toast(`当前已是最新版 v${info.currentVersion}`)
          })} />}
        {message && <div className="toast-bar" role="status"><span>{message}</span><button className="toast-close" aria-label="关闭提示" onClick={() => setMessage('')}>✕</button></div>}
      </main>
    </div>
    {showPanel()}
  </div>
}

function Search({ close, openDeck, review, speak }: { close: () => void; openDeck: (id: string) => void; review: (id: string) => void; speak: (card: StudyCard) => void }) {
  const [query, setQuery] = useState('')
  const [results, setResults] = useState<Awaited<ReturnType<typeof api.search>> | null>(null)
  useEffect(() => {
    let active = true
    setResults(null)
    if (query.trim()) void api.search(query).then((result) => { if (active) setResults(result) }).catch(() => undefined)
    return () => { active = false }
  }, [query])
  return <Modal title="全局搜索" close={close} wide>
    <input className="ink-input" autoFocus aria-label="搜索词条、释义或牌组" placeholder="搜索词条、释义或牌组…" value={query}
      onChange={(event) => setQuery(event.target.value)} onKeyDown={(event) => {
        if (event.key === 'Enter') {
          if (results?.cards[0]) review(results.cards[0].id)
          else if (results?.decks[0]) openDeck(results.decks[0].id)
        }
      }} />
    <div className="search-results">
      {results?.decks.map((deck) => <button className="btn" key={deck.id} onClick={() => openDeck(deck.id)}><Hole /> {deck.name}</button>)}
      {results?.cards.map((card) => <div className="word-card" key={card.id}><button className="word-card-main text-button" onClick={() => review(card.id)}>
        <div className="word-card-front">{firstLine(card.front)}</div><div className="word-card-sub">{firstLine(card.back)}</div>
      </button><IconButton icon="speaker" label="朗读" small onClick={() => speak(card)} /></div>)}
      {query.trim() && results && results.cards.length + results.decks.length === 0 && <p className="view-sub">没有找到词条或牌组。</p>}
    </div>
  </Modal>
}

function ReviewModal({ card, close, speak, star, master, edit }: {
  card: StudyCard; close: () => void; speak: (item: StudyCard) => void; star: (item: StudyCard) => void; master: () => void; edit: () => void
}) {
  const detail = useDescription(card)
  return <Modal title="词卡回顾" close={close} wide>
    <div className="dict-word-row"><div><h1 className="dict-word">{displayText(card.front)}</h1>
      {detail?.reading && <div className="dict-meta"><span className="dict-kana">{detail.reading}</span></div>}</div>
      <Actions card={card} speak={speak} star={star} /></div>
    <DictionaryBody card={card} detail={detail} />
    <div className="modal-actions">
      <button className="btn sharp" onClick={master}>{card.mastered ? '恢复学习' : '斩（已掌握）'}</button>
      <button className="btn sharp solid" onClick={edit}>编辑词卡</button>
    </div>
  </Modal>
}

function ItemForm({ snapshot, name, close, save }: {
  snapshot: Snapshot; name?: string; close: () => void;
  save: (title: string, folder: string, kind: 'deck' | 'folder') => Promise<void>;
}) {
  const [title, setTitle] = useState(name ?? '')
  const [folder, setFolder] = useState('')
  const [kind, setKind] = useState<'deck' | 'folder'>('deck')
  const [busy, setBusy] = useState(false)
  return <Modal title={name ? '重命名' : '新建牌组或文件夹'} close={close}>
    <form className="dialog-form" onSubmit={async (event) => {
      event.preventDefault()
      if (busy || !title.trim()) return
      setBusy(true)
      try { await save(title, folder, kind) } finally { setBusy(false) }
    }}>
      {name == null && <label className="field"><span>类型</span><select className="ink-select" value={kind}
        onChange={(event) => setKind(event.target.value === 'folder' ? 'folder' : 'deck')}><option value="deck">牌组</option><option value="folder">文件夹</option></select></label>}
      <label className="field"><span>名称</span><input autoFocus className="ink-input" value={title} onChange={(event) => setTitle(event.target.value)} /></label>
      {name == null && <FolderSelect snapshot={snapshot} value={folder} onChange={setFolder} />}
      <button className="btn sharp solid" disabled={busy || !title.trim()}>保存</button>
    </form>
  </Modal>
}
function FolderSelect({ snapshot, value, onChange }: { snapshot: Snapshot; value: string; onChange: (value: string) => void }) {
  return <label className="field"><span>所在文件夹</span><select className="ink-select" value={value} onChange={(event) => onChange(event.target.value)}>
    <option value="">根目录</option>{snapshot.library.folders.map((item) => <option key={item.id} value={item.id}>{folderPath(snapshot, item.id)}</option>)}
  </select></label>
}
function MoveForm({ snapshot, close, save }: { snapshot: Snapshot; close: () => void; save: (id: string) => Promise<void> }) {
  const [folder, setFolder] = useState('')
  return <Modal title="选择目标文件夹" close={close}><FolderSelect snapshot={snapshot} value={folder} onChange={setFolder} />
    <button className="btn sharp solid" onClick={() => void save(folder)}>移动</button></Modal>
}
function LimitForm({ initial, close, save }: { initial: number; close: () => void; save: (value: number) => void }) {
  const [value, setValue] = useState(String(initial))
  return <Modal title="牌组每日新卡目标" close={close}><form className="dialog-form" onSubmit={(event) => {
    event.preventDefault()
    if (value !== '') save(Number(value))
  }}><label className="field"><span>每日新卡数（0 为不限）</span>
    <input type="number" min="0" step="1" max="100000" autoFocus className="ink-input" value={value} onChange={(event) => setValue(event.target.value)} /></label>
    <button className="btn sharp solid" disabled={value === ''}>保存</button></form></Modal>
}

createRoot(document.getElementById('root')!).render(<App />)
