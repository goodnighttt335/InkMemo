import React, { useMemo, useState } from 'react'
import { useVirtualizer } from '@tanstack/react-virtual'
import type { Card, Deck, Folder, Snapshot, StudyCard } from '../shared/api'
import { Header, Hole, IconButton, epochDay, firstLine, folderPath, reviewCount } from './ui'

export type View = 'home' | 'today' | 'starred' | 'all' | 'deck' | 'study' | 'settings'
const views = [['home', '词库总览'], ['today', '今日已学'], ['starred', '收藏夹'], ['all', '全部卡片']] as const

export function activityByDay(snapshot: Snapshot): Record<string, number> {
  const inferred: Record<string, number> = {}
  for (const card of snapshot.library.cards) {
    const days = new Set([card.firstDay, card.last ? epochDay(card.last) : 0, card.spellReview?.last ? epochDay(card.spellReview.last) : 0])
    for (const day of days) if (day > 0) inferred[day] = (inferred[day] ?? 0) + 1
  }
  for (const [day, count] of Object.entries(snapshot.settings.activity)) inferred[day] = Math.max(inferred[day] ?? 0, count)
  return inferred
}

function Heatmap({ snapshot, activity }: { snapshot: Snapshot; activity: Record<string, number> }) {
  return <section className="heatmap-wrap" aria-label="近 12 周学习活动">
    <div className="heatmap-top"><span><Hole /> 近 12 周墨点打卡热力图</span><span>少 □ ▤ ▦ ■ 多</span></div>
    <div className="heatmap-grid">{Array.from({ length: 84 }, (_, index) => {
      const day = snapshot.today - 83 + index
      const count = activity[day] ?? 0
      const label = `${new Date(day * 86400000).toISOString().slice(0, 10)} · ${count} 次`
      return <div key={day} className={`hm-cell l${count === 0 ? 0 : count < 5 ? 1 : count < 15 ? 2 : 3}`} title={label} aria-label={label} />
    })}</div>
  </section>
}

export function Sidebar({ snapshot, view, deck, open, navigate, newDeck, importFiles, folderMenu }: {
  snapshot: Snapshot; view: View; deck: string | null; open: (id: string) => void; navigate: (view: View) => void;
  newDeck: () => void; importFiles: () => void; folderMenu: (folder: Folder) => void
}) {
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set())
  const { cards, decks, folders } = snapshot.library
  const byDeck = useMemo(() => groupCards(cards), [cards])
  const folderIds = new Set(folders.map((folder) => folder.id))
  const live = (parent?: string | null) => parent && folderIds.has(parent) ? parent : null
  const counts = [reviewCount(cards), cards.filter((c) => c.last && epochDay(c.last) === snapshot.today).length,
    cards.filter((c) => c.star).length, cards.length]

  function branch(parent: string | null, visited = new Set<string>()): React.ReactNode {
    return <>
      {folders.filter((item) => live(item.parent) === parent && !visited.has(item.id)).sort((a, b) => a.pos - b.pos).map((folder) => {
        const closed = collapsed.has(folder.id)
        return <div key={folder.id}>
          <div className="folder-toolbar">
            <button className="folder-row" aria-expanded={!closed} onClick={() => setCollapsed((current) => {
              const next = new Set(current)
              if (next.has(folder.id)) next.delete(folder.id); else next.add(folder.id)
              return next
            })}><span>{closed ? '▸' : '▾'} {folder.name}</span></button>
            <button className="folder-more" aria-label={`管理文件夹 ${folder.name}`} onClick={() => folderMenu(folder)}>⋯</button>
          </div>
          {!closed && <div className="folder-children">{branch(folder.id, new Set([...visited, folder.id]))}</div>}
        </div>
      })}
      {decks.filter((item) => live(item.folder) === parent).sort((a, b) => a.pos - b.pos).map((item) =>
        <button key={item.id} className={`tree-deck ${view === 'deck' && deck === item.id ? 'active' : ''}`} onClick={() => open(item.id)}>
          <span className="tree-deck-name"><Hole /><span>{item.name}</span></span><span className="side-badge">{reviewCount(byDeck.get(item.id) ?? [])}</span>
        </button>,
      )}
    </>
  }
  return <aside className="sidebar">
    <nav className="side-nav" aria-label="工作区">{views.map(([id, label], index) =>
      <button key={id} className={`side-nav-btn ${view === id ? 'active' : ''}`} onClick={() => navigate(id)}>
        <span>{id === 'home' && <><Hole /> </>}{label}</span><span className="side-badge">{counts[index]}</span>
      </button>,
    )}</nav>
    <div className="side-dashed" />
    <div className="side-tree-head"><span>牌组目录</span><button className="pill" onClick={newDeck}>+ 新建</button></div>
    <nav className="side-tree" aria-label="牌组目录">{branch(null)}</nav>
    <div className="side-footer">
      <div className="side-footer-row"><button className="btn sm" onClick={importFiles}>↓ 导入词库</button><button className="btn sm" onClick={newDeck}>+ 新牌组</button></div>
      <button className={`side-nav-btn ${view === 'settings' ? 'active' : ''}`} onClick={() => navigate('settings')}>设置与 WebDAV 同步</button>
    </div>
  </aside>
}

function groupCards(cards: Card[]) {
  const result = new Map<string, Card[]>()
  for (const card of cards) {
    if (!result.has(card.deck)) result.set(card.deck, [])
    result.get(card.deck)!.push(card)
  }
  return result
}

export function Overview({ snapshot, open, start, spell, importFiles }: {
  snapshot: Snapshot; open: (id: string) => void; start: (id?: string) => void; spell: (id: string) => void; importFiles: () => void
}) {
  const { library, settings, today } = snapshot
  const perDeck = useMemo(() => groupCards(library.cards), [library.cards])
  const activity = useMemo(() => activityByDay(snapshot), [snapshot])
  let streak = 0
  for (let day = activity[today] ? today : today - 1; activity[day] > 0; day--) streak++
  const learned = library.newStudyDay === today ? library.newCardsStudied : 0
  const spellDecks = new Set(library.decks.filter((deck) => deck.spell).map((deck) => deck.id))
  const now = Date.now()
  const reviewDue = reviewCount(library.cards, now)
  const spellDue = library.cards.filter((card) => card.spellReview && card.spellReview.due <= now &&
    spellDecks.has(card.deck)).length
  const relearnCount = library.cards.filter((c) => c.relearn).length
  const stats = [
    ['今日新学', settings.dailyLimit ? `${learned} / ${settings.dailyLimit}` : String(learned), settings.dailyLimit ? `距目标 ${Math.max(0, settings.dailyLimit - learned)} 张` : '每日新卡不限'],
    ['待复习', String(reviewDue), spellDue > 0 ? `重学 ${relearnCount} · 另默写到期 ${spellDue}` : `重学 ${relearnCount} 张`],
    ['已掌握卡片', String(library.cards.filter((c) => c.mastered || (c.reps > 0 && c.s > 21)).length), '含已斩与稳定性超 21 天'],
    ['连续打卡', `${streak} 天`, activity[today] ? '今日已打卡' : '今日待打卡'],
  ]
  return <section className="view-scroll">
    <Header title="词库总览" sub={new Intl.DateTimeFormat('zh-CN', { dateStyle: 'full' }).format(Date.now())}>
      <button className="btn" onClick={importFiles}>↓ 拖拽/选择导入</button>
      <button className="btn solid" onClick={() => start()} disabled={!library.cards.length}>继续刷词</button>
    </Header>
    <div className="kpi-grid">{stats.map(([label, count, note]) => <div className="stat-card" key={label}>
      <div className="stat-label">{label}</div><div className="stat-val">{count}</div><div className="stat-note">{note}</div>
    </div>)}</div>
    <section><div className="sec-label">全部牌组</div>
      {!library.decks.length && <p className="view-sub">导入现有词库，或从左侧新建牌组。</p>}
      <div className="deck-grid">{library.decks.map((deck) => {
        const owned = perDeck.get(deck.id) ?? []
        const limit = settings.dailyLimits[deck.id] ?? settings.dailyLimit
        const used = library.newStudyDay === today ? library.newCardsStudiedByDeck[deck.id] ?? 0 : 0
        const deckSpellDue = deck.spell ? owned.filter((card) => card.spellReview && card.spellReview.due <= now).length : 0
        return <article className="deck-card" key={deck.id} onClick={() => open(deck.id)}>
          <div className="deck-card-top"><div><button className="deck-title text-button" onClick={(e) => { e.stopPropagation(); open(deck.id) }}><Hole />{deck.name}</button>
            <div className="deck-path">{folderPath(snapshot, deck.folder)} / {owned.length} 张卡片</div></div>
            <button className="pill solid" disabled={!owned.length} onClick={(e) => { e.stopPropagation(); start(deck.id) }}>学习 →</button></div>
          <div className="deck-meta"><span>新学 {used}/{limit || '不限'} · 复习 {reviewCount(owned, now)}{deckSpellDue > 0 ? ` · 默写 ${deckSpellDue}` : deck.spell ? ' · 默写已开' : ' · 默写未开'}</span>
            <div className="inline-actions"><button className="pill" disabled={!owned.length} onClick={(e) => { e.stopPropagation(); spell(deck.id) }}>拼写自测</button>
              <button className="pill" onClick={(e) => { e.stopPropagation(); open(deck.id) }}>管理</button></div></div>
        </article>
      })}</div>
    </section>
    <Heatmap snapshot={snapshot} activity={activity} />
    <button className="dropzone-strip" onClick={importFiles}><span><strong>词库工坊 · 快捷拖拽导入</strong><br />
      <span className="view-sub">支持 .apkg、.txt、.csv、library.json 和 word-audio.zip</span></span><span className="pill">选择文件 →</span></button>
  </section>
}

export function WordViews({ view, snapshot, speak, review, practice }: {
  view: 'all' | 'today' | 'starred'; snapshot: Snapshot; speak: (card: StudyCard) => void;
  review: (id: string) => void; practice: () => void;
}) {
  const [segment, setSegment] = useState<'learned' | 'reviewed'>('learned')
  const [query, setQuery] = useState('')
  const [scroll, setScroll] = useState<HTMLElement | null>(null)
  const { library, today } = snapshot
  const learned = library.cards.filter((card) => card.reps > 0 && card.firstDay === today)
  const reviewed = library.cards.filter((card) => card.reps > 0 && card.firstDay !== today && card.last && epochDay(card.last) === today)
  const deckNames = new Map(library.decks.map((item) => [item.id, item.name]))
  const q = query.trim().toLowerCase()
  const cards = (view === 'today' ? segment === 'learned' ? learned : reviewed : view === 'starred' ? library.cards.filter((c) => c.star) : library.cards)
    .filter((c) => !q || `${c.front}\n${c.back}\n${deckNames.get(c.deck) ?? ''}`.toLowerCase().includes(q))
  const virtual = useVirtualizer({
    count: view === 'all' ? cards.length : 0, getScrollElement: () => scroll, estimateSize: () => 54, overscan: 7,
    getItemKey: (i) => cards[i].id,
  })
  const title = view === 'today' ? '今日已学 · 墨点打卡' : view === 'starred' ? '收藏夹' : '全部卡片与全局检索'
  function word(card: Card) {
    return <article className="word-card" key={card.id}>
      <button className="word-card-main text-button" onClick={() => review(card.id)}>
        <div className="word-card-front">{firstLine(card.front)}</div><div className="word-card-sub">{firstLine(card.back)} · {deckNames.get(card.deck)}</div>
      </button>
      <IconButton icon="speaker" label="朗读" small onClick={() => speak(card)} />
    </article>
  }
  return <section className={`view-scroll word-view ${view === 'all' ? 'all-view' : ''}`}>
    <Header title={title} sub={`共 ${cards.length} 张卡片`}>
      {view === 'starred' && <button className="btn solid" disabled={!cards.length} onClick={practice}>开始收藏练习</button>}
      {view !== 'today' && <input className="ink-input view-filter" aria-label="筛选卡片" placeholder="筛选词面或释义…" value={query} onChange={(e) => setQuery(e.target.value)} />}
    </Header>
    {view === 'today' && <>
      <Heatmap snapshot={snapshot} activity={activityByDay(snapshot)} />
      <div className="filter-pills"><button onClick={() => setSegment('learned')} className={`pill ${segment === 'learned' ? 'solid' : ''}`}>新学 ({learned.length})</button>
        <button onClick={() => setSegment('reviewed')} className={`pill ${segment === 'reviewed' ? 'solid' : ''}`}>复习 ({reviewed.length})</button></div>
    </>}
    {cards.length === 0 && <p className="view-sub">当前没有卡片。</p>}
    {view === 'all' ? <div className="card-table-wrap all-table" ref={setScroll}>
      <div className="card-row card-row-head"><span>词面</span><span>所属牌组</span><span>释义</span><span>状态</span><span>发音</span></div>
      <div className="virtual-list" style={{ height: virtual.getTotalSize() }}>
        {virtual.getVirtualItems().map((item) => {
          const card = cards[item.index]
          return <div key={card.id} className="card-row virtual-row" style={{ transform: `translateY(${item.start}px)` }}
            data-index={item.index} ref={virtual.measureElement} onClick={() => review(card.id)}>
            <button className="row-word text-button" onClick={(e) => { e.stopPropagation(); review(card.id) }}>{firstLine(card.front)}</button>
            <span className="row-sub">{deckNames.get(card.deck)}</span><span className="row-sub" title={card.back}>{firstLine(card.back)}</span>
            <span className="row-status">{!card.reps ? '新卡' : card.relearn ? '重学' : card.due <= Date.now() ? '到期' : '已学'}</span>
            <IconButton icon="speaker" label="朗读" small onClick={() => speak(card)} />
          </div>
        })}
      </div>
    </div> : <div className="word-grid">{cards.map(word)}</div>}
  </section>
}
