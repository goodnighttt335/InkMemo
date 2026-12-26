import React, { useEffect, useMemo, useState } from 'react'
import { useVirtualizer } from '@tanstack/react-virtual'
import type { Card, Deck, Review, Snapshot, StudyCard } from '../shared/api'
import { Hole, IconButton, Modal, firstLine, folderPath, reviewCount, useDescription } from './ui'

type Change = (operation: string, payload: Record<string, unknown>) => Promise<string | undefined>
type Confirm = (title: string, message: string, action: () => void) => void
const filters = [['all', '全部'], ['learned', '已学单词'], ['due', '到期复习'], ['new', '未学新词'], ['starred', '已收藏'], ['mastered', '已斩']] as const
type Filter = typeof filters[number][0]

export function Workshop({ snapshot, deck, initialCard, speak, review, change, confirm, start, practice, more }: {
  snapshot: Snapshot; deck: Deck; initialCard?: string | null;
  speak: (card: StudyCard) => void; review: (id: string) => void; change: Change; confirm: Confirm;
  start: (spelling?: boolean) => void; practice: () => void; more: () => void;
}) {
  const cards = snapshot.library.cards.filter((card) => deck.id === card.deck)
  const [filter, setFilter] = useState<Filter>('all')
  const [shuffleOrder, setShuffleOrder] = useState<Map<string, number> | null>(null)
  const [query, setQuery] = useState('')
  const [selected, setSelected] = useState<string | null>(initialCard ?? null)
  const [explicitNew, setExplicitNew] = useState(false)
  const [checked, setChecked] = useState<Set<string>>(new Set())
  const [moving, setMoving] = useState(false)
  const [destination, setDestination] = useState('')
  const [scroll, setScroll] = useState<HTMLDivElement | null>(null)
  const current = selected ? cards.find((card) => card.id === selected) ?? null : null
  const inspectorOpen = explicitNew || current != null
  const q = query.trim().toLowerCase()
  const now = Date.now()
  const learned = cards.filter((card) => card.mastered || card.reps > 0)
  const source = filter === 'learned' ? learned : cards
  const visible = source.filter((card) => (filter === 'all' || filter === 'learned' || filter === 'new' && !card.mastered && !card.reps ||
    filter === 'due' && !card.mastered && card.reps > 0 && (card.due <= now || card.relearn) ||
    filter === 'starred' && card.star || filter === 'mastered' && card.mastered) &&
    (!q || `${card.front}\n${card.back}`.toLowerCase().includes(q)))
  if (filter === 'learned') {
    visible.sort((a, b) => shuffleOrder
      ? (shuffleOrder.get(a.id) ?? 1) - (shuffleOrder.get(b.id) ?? 1)
      : b.last - a.last)
  }
  const virtual = useVirtualizer({
    count: visible.length, getScrollElement: () => scroll, estimateSize: () => 58, overscan: 7,
    getItemKey: (index) => visible[index].id,
  })

  const ids = [...checked].filter((id) => cards.some((card) => card.id === id))
  function select(card: string | null) {
    setExplicitNew(card == null)
    setSelected(card)
  }
  function closeEditor() {
    setExplicitNew(false)
    setSelected(null)
  }
  function check(id: string, enabled: boolean) {
    setChecked((current) => {
      const next = new Set(current)
      if (enabled) next.add(id); else next.delete(id)
      return next
    })
  }
  function batch(op: string, extra: Record<string, unknown> = {}) {
    void change(op, { ids, ...extra }).then((result) => { if (result !== undefined) setChecked(new Set()) })
  }
  const completed = snapshot.library.newStudyDay === snapshot.today ? snapshot.library.newCardsStudiedByDeck[deck.id] ?? 0 : 0
  const limit = snapshot.settings.dailyLimits[deck.id] ?? snapshot.settings.dailyLimit
  const spellDue = deck.spell ? cards.filter((card) => !card.mastered && card.spellReview && card.spellReview.due <= now).length : 0

  return <section className="workshop-layout">
    <div className="workshop-main">
      <header className="deck-banner">
        <div><div className="deck-path">{folderPath(snapshot, deck.folder)}</div><h1 className="view-title"><Hole />{deck.name}</h1>
          <p className="view-sub">总计 {cards.length} 张 · 到期 {reviewCount(cards, now)}{spellDue > 0 ? ` · 默写 ${spellDue}` : ''} · 今日新学 {completed}/{limit || '不限'}</p></div>
        <div className="header-actions">
          <button className="btn" disabled={!cards.length} onClick={practice}>自由练习</button>
          <button className="btn" disabled={!cards.length} onClick={() => start(true)}>拼写自测</button>
          <button className="btn solid" disabled={!cards.length} onClick={() => start()}>继续学习</button>
          <button className="btn" aria-label="牌组操作" onClick={more}>⋯</button>
        </div>
      </header>
      <div className="workshop-toolbar">
        <div className="filter-pills">{filters.map(([key, label]) => <button key={key}
          className={`pill ${filter === key ? 'solid' : ''}`} onClick={() => { setFilter(key); setShuffleOrder(null); scroll?.scrollTo(0, 0) }}>
          {label}{key === 'learned' && ` (${learned.length})`}</button>)}
          {filter === 'learned' && visible.length > 1 && <button className="pill" onClick={() => {
            setShuffleOrder(new Map(learned.map((card) => [card.id, Math.random()])))
            scroll?.scrollTo(0, 0)
          }}>打乱</button>}
        </div>
        <div className="inline-actions"><input className="ink-input workshop-filter" aria-label="筛选词面、读音或释义"
          placeholder="筛选词面 / 读音 / 释义…" value={query} onChange={(e) => { setQuery(e.target.value); scroll?.scrollTo(0, 0) }} />
          <button className="btn sm solid" onClick={() => select(null)}>+ 新建卡片</button></div>
      </div>
      {ids.length > 0 && <div className="batch-bar"><span>已选中 {ids.length} 张卡片</span><div className="inline-actions">
        <button className="pill" onClick={() => { setDestination(''); setMoving(true) }}>批量移动</button>
        <button className="pill" onClick={() => batch('starCards')}>批量收藏</button>
        <button className="pill" onClick={() => batch('masterCards')}>批量斩词</button>
        <button className="pill" onClick={() => confirm('批量删除确认', `确定删除选中的 ${ids.length} 张卡片？`, () => batch('deleteCards'))}>批量删除</button>
      </div></div>}
      <div className="card-table-wrap" ref={setScroll}>
        <div className="card-row card-row-head">
          <input type="checkbox" aria-label="选中所有筛选结果" checked={visible.length > 0 && visible.every((card) => checked.has(card.id))}
            onChange={(event) => setChecked((old) => {
              const next = new Set(old)
              for (const card of visible) if (event.target.checked) next.add(card.id); else next.delete(card.id)
              return next
            })} />
          <span>词面 / 读音</span><span>释义与例句</span><span>FSRS 状态</span><span>操作</span>
        </div>
        {visible.length === 0 && <p className="empty-note">{filter === 'learned' && !learned.length ? '这个牌组还没有已学单词。' : '没有符合条件的卡片。'}</p>}
        <div className="virtual-list" style={{ height: virtual.getTotalSize() }}>
          {virtual.getVirtualItems().map((item) => {
            const card = visible[item.index]
            return <div className={`card-row virtual-row ${current?.id === card.id ? 'selected' : ''}`}
              key={card.id} data-index={item.index} ref={virtual.measureElement}
              style={{ transform: `translateY(${item.start}px)` }} onClick={() => review(card.id)}>
              <input type="checkbox" aria-label={`选中 ${card.front}`} checked={checked.has(card.id)}
                onClick={(e) => e.stopPropagation()} onChange={(e) => check(card.id, e.target.checked)} />
              <button className="row-word text-button" onClick={(e) => { e.stopPropagation(); review(card.id) }}>{firstLine(card.front)}</button>
              <div className="row-sub" title={card.back}>{firstLine(card.back)}</div>
              <span className="row-status">{card.mastered ? '已斩' : !card.reps ? '新卡' : card.relearn ? '重学' : card.due <= now ? '到期' : '已学'}</span>
              <div className="inline-actions row-actions">
                <IconButton icon="speaker" small label="朗读" onClick={() => speak(card)} />
                <IconButton icon="edit" small label="编辑词卡" onClick={() => select(card.id)} />
              </div>
            </div>
          })}
        </div>
      </div>
    </div>
    {inspectorOpen && <Modal title={current ? '词卡编辑器' : '新建词卡'} close={closeEditor} wide>
      <Inspector key={current?.id ?? 'new'} card={current} deck={deck} snapshot={snapshot} speak={speak}
        save={async (payload) => {
          const id = await change('saveCard', payload)
          if (id != null) closeEditor()
          return id !== undefined
        }} remove={() => current && confirm('删除卡片确认', `确定删除「${firstLine(current.front)}」及其学习进度？`, () => {
          void change('deleteCards', { ids: [current.id] }).then((result) => { if (result !== undefined) closeEditor() })
        })} />
    </Modal>}
    {moving && <Modal title="批量移动" close={() => setMoving(false)}>
      <label className="field"><span>目标牌组</span><select className="ink-select" value={destination} onChange={(e) => setDestination(e.target.value)}>
        <option value="">选择牌组</option>{snapshot.library.decks.filter((item) => item.id !== deck.id).map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}
      </select></label>
      <button className="btn sharp solid" disabled={!destination} onClick={() => { batch('moveCards', { deck: destination }); setMoving(false) }}>移动</button>
    </Modal>}
  </section>
}

const blankParts = { reading: '', pos: '', meaning: '', english: '', examples: '' }
type Parts = typeof blankParts

function Inspector({ card, deck, snapshot, speak, save, remove }: {
  card: Card | null; deck: Deck; snapshot: Snapshot; speak: (card: StudyCard) => void;
  save: (payload: Record<string, unknown>) => Promise<boolean>; remove: () => void
}) {
  const parsed = useDescription(card)
  const original = useMemo<Parts>(() => {
    const metadata = parsed?.reading?.trim() ?? ''
    const ipa = metadata.match(/^(\/[^/]+\/|\[[^\]]+\])\s*(.*)$/s)
    return card ? {
      reading: ipa?.[1] ?? metadata, pos: ipa?.[2] ?? '', meaning: parsed?.meaning ?? card.back,
      english: parsed?.definitions.join('\n') ?? '', examples: parsed?.examples.join('\n\n') ?? '',
    } : blankParts
  }, [card, parsed])
  const [front, setFront] = useState(card?.front ?? '')
  const [raw, setRaw] = useState(card?.back ?? '')
  const [parts, setParts] = useState<Partial<Parts>>({})
  const [rawMode, setRawMode] = useState(false)
  const [target, setTarget] = useState(card?.deck ?? deck.id)
  const [star, setStar] = useState(!!card?.star)
  const [busy, setBusy] = useState(false)
  const [saved, setSaved] = useState(false)
  useEffect(() => { setSaved(false) }, [front, raw, parts, target, star])
  const value = { ...original, ...parts }
  const metadata = [value.reading, value.pos].filter(Boolean).join(' ')
  const back = rawMode || !Object.keys(parts).length && card ? raw :
    [[metadata, value.meaning].filter(Boolean).join('\n'), value.english, value.examples].filter(Boolean).join('\n\n')
  const draft = { id: card?.id ?? '', deck: target, front, back, star }
  function field(key: keyof Parts, title: string, multiline = false) {
    const onChange = (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
      setParts({ ...parts, [key]: event.target.value })
    return <label className="field"><span>{title}</span>{multiline
      ? <textarea className="ink-textarea" value={value[key]} onChange={onChange} />
      : <input className="ink-input" value={value[key]} onChange={onChange} />}</label>
  }

  return <div className="editor-modal-content">
    <div className="editor-modal-tools">
      <span className="sec-label">{card ? '编辑卡片内容（保留双轨进度）' : '填写新卡片内容'}</span>
      <div className="inline-actions">
        <IconButton icon="speaker" label="朗读词卡" small onClick={() => speak(draft)} />
        <IconButton icon="star" label={star ? '取消收藏此卡' : '收藏此卡'} pressed={star} small onClick={() => setStar(!star)} />
      </div>
    </div>
    <form id="inspector-form" className="dialog-form editor-modal-form" onSubmit={async (e) => {
      e.preventDefault()
      if (busy || !front.trim() || !back.trim()) return
      setBusy(true)
      try {
        if (await save(draft)) {
          setRaw(back)
          setSaved(true)
        }
      } finally { setBusy(false) }
    }}>
      <label className="field"><span>正面词面（FRONT）</span><input autoFocus className="ink-input" value={front} onChange={(e) => setFront(e.target.value)} required /></label>
      {rawMode ? <label className="field"><span>原始背面</span><textarea className="ink-textarea raw-editor" value={raw} onChange={(e) => setRaw(e.target.value)} /></label> : <>
        <div className="two-fields">{field('reading', '读音 / 音标')}{field('pos', '词性')}</div>
        {field('meaning', '中文释义', true)}{field('english', '英文释义（可选）')}{field('examples', '例句与译文', true)}
      </>}
      <button type="button" className="btn sm" onClick={() => {
        if (!rawMode) { setRaw(back); setRawMode(true) }
        else { setParts({ meaning: raw, reading: '', pos: '', english: '', examples: '' }); setRawMode(false) }
      }}>{rawMode ? '返回分栏编辑' : '编辑原始背面'}</button>
      <label className="field"><span>所属牌组（改投保留进度）</span><select className="ink-select" value={target} onChange={(e) => setTarget(e.target.value)}>
        {snapshot.library.decks.map((item) => <option key={item.id} value={item.id}>{folderPath(snapshot, item.folder)} / {item.name}</option>)}
      </select></label>
      <div className="sec-label">FSRS-6 双轨调度快照</div>
      <div className="fsrs-box"><ReviewTrack label="认词" review={card ?? undefined} /><ReviewTrack label="默写" review={card?.spellReview} /></div>
      {saved && <div role="status" className="view-sub">已保存</div>}
    </form>
    <div className="modal-actions">
      <button type="button" className="btn sharp" disabled={!card} onClick={remove}>删除</button>
      <button form="inspector-form" className="btn sharp solid" disabled={busy || !front.trim() || !back.trim()}>{busy ? '保存中…' : '保存修改（保留进度）'}</button>
    </div>
  </div>
}

function ReviewTrack({ label, review }: { label: string; review?: Review }) {
  return <div><strong>{label}</strong>{review ? <>
    <div>次数 {review.reps} · 遗忘 {review.lapses}</div><div>S {review.s.toFixed(2)} · D {review.d.toFixed(2)}</div>
  </> : <div>尚未开始</div>}</div>
}
