import React, { useEffect, useRef, useState } from 'react'
import type { StudyCard, StudyState } from '../shared/api'
import { Actions, DictionaryBody, Hole, IconButton, Key, displayText, useDescription } from './ui'

const ratings = [['AGAIN', '不认识'], ['HARD', '模糊'], ['GOOD', '认识']] as const

export function Study({ state, deck, speak, star, exit, action }: {
  state: StudyState; deck: string; speak: (card: StudyCard) => void; star: (card: StudyCard) => void;
  exit: () => void; action: (cmd: string, input?: string) => Promise<StudyState | undefined>;
}) {
  const { card, spell } = state
  const detail = useDescription(card)
  const [mode, setMode] = useState<'tiles' | 'keyboard'>(spell?.isJapanese ? 'tiles' : 'keyboard')
  const [typed, setTyped] = useState('')
  const [picked, setPicked] = useState<number[]>([])
  const [hideNotice, setHideNotice] = useState(false)
  const [menuOpen, setMenuOpen] = useState(false)
  const pending = useRef(false)
  const [busy, setBusy] = useState(false)
  const input = mode === 'keyboard' ? typed : picked.map((id) => spell?.tiles[id]).join('')
  const recognition = state.kind === 'RECOGNITION'
  const current = !state.paused && card

  function clearInput() { setTyped(''); setPicked([]) }
  useEffect(() => {
    clearInput()
    setHideNotice(false)
    setMode(spell?.isJapanese ? 'tiles' : 'keyboard')
  }, [card?.id, state.kind, spell?.isJapanese])

  function switchMode() {
    if (mode === 'tiles') setTyped(input)
    else {
      const ids: number[] = []
      for (const letter of typed) {
        const index = spell?.tiles.findIndex((available, i) => available.toLowerCase() === letter.toLowerCase() && !ids.includes(i)) ?? -1
        if (index < 0) break
        ids.push(index)
      }
      setPicked(ids)
    }
    setMode(mode === 'tiles' ? 'keyboard' : 'tiles')
  }

  async function run(command: string, value?: string) {
    if (pending.current) return
    pending.current = true
    setBusy(true)
    try {
      const result = await action(command, value)
      if (result && (command === 'check' || command === 'hint')) {
        if (command === 'check' || result.correcting) clearInput()
        setHideNotice(false)
      }
    } finally {
      pending.current = false
      setBusy(false)
    }
  }

  useEffect(() => {
    const handler = (event: KeyboardEvent) => {
      if (event.repeat || event.isComposing || event.ctrlKey || event.metaKey || event.altKey ||
          document.querySelector('dialog[open]') || (event.target instanceof HTMLElement && event.target.closest('input,textarea,select,[contenteditable]'))) return
      const key = event.key.toLowerCase()
      if (key === 'z') { if (state.canUndo) { event.preventDefault(); void run('undo') }; return }
      if (key === 'enter' && state.paused) { event.preventDefault(); if (state.remaining) void run('continue'); else exit(); return }
      if (!current) return
      if (event.code === 'Space' && recognition && !state.revealed) { event.preventDefault(); void run('reveal') }
      else if (recognition && state.revealed && /^[1-3]$/.test(key)) { event.preventDefault(); void run('rate', ratings[Number(key) - 1][0]) }
      else if (key === 'r') { event.preventDefault(); speak(current) }
      else if (key === 's') { event.preventDefault(); star(current) }
      else if (key === 'x') { event.preventDefault(); setMenuOpen(false); void run('master') }
      else if (key === 'm' && spell && !state.spellPassed) { event.preventDefault(); switchMode() }
      else if (key === 'h' && spell && !state.spellPassed) { event.preventDefault(); void run('hint') }
      else if (key === 'backspace' && spell && !state.spellPassed && mode === 'tiles') { event.preventDefault(); setPicked((ids) => ids.slice(0, -1)) }
      else if ((key === 'enter' || event.code === 'Space') && state.spellPassed) { event.preventDefault(); void run('next') }
      else if (key === 'enter' && spell && !state.spellPassed && input.trim()) { event.preventDefault(); void run('check', input) }
    }
    document.addEventListener('keydown', handler)
    return () => document.removeEventListener('keydown', handler)
  })
  useEffect(() => {
    if (!menuOpen) return
    const closeMenu = () => setMenuOpen(false)
    document.addEventListener('click', closeMenu)
    return () => document.removeEventListener('click', closeMenu)
  }, [menuOpen])

  return <section className="study-wrap">
    <header className="study-topbar">
      <div className="inline-actions"><button className="btn sm" onClick={exit}>← 返回词库 <Key>Esc</Key></button>
        <strong>{deck}</strong><span className="pill">{state.free ? '自由练习' : '正常排期'}</span></div>
      <div className="inline-actions study-menu-anchor">
        <span className="pill solid">{state.completed} 已完成 · {state.remaining} 待做</span>
        {(current || state.canUndo) && <>
          <button className={`icon-btn sm ${menuOpen ? 'solid' : ''}`} title="词卡菜单" aria-label="词卡菜单"
            onClick={(event) => { event.stopPropagation(); setMenuOpen((v) => !v) }}>☰</button>
          {menuOpen && <div className="study-dropdown" onClick={(event) => event.stopPropagation()}>
            {current && <button className="study-dropdown-item" disabled={busy}
              onClick={() => { setMenuOpen(false); void run('master') }}>
              <span>斩（已掌握）</span><Key>X</Key></button>}
            {current && <div className="study-dropdown-sep" />}
            <button className="study-dropdown-item" disabled={!state.canUndo || busy}
              onClick={() => { setMenuOpen(false); void run('undo') }}>
              <span>撤销上次操作</span><Key>Z</Key></button>
          </div>}
        </>}
      </div>
    </header>

    <div className="study-stage">
      {!current ? <article className="study-card-desktop">
        <div className="index-card-head"><span><Hole /> {state.remaining ? '阶段小结' : '学习结束'}</span><span>{state.remaining ? '阶段印章' : '本轮完成'}</span></div>
        <div className="study-card-body">
          {state.completed > 0 && <div className="study-stamp">
            {state.remaining ? `✓ 阶段印章 · 完成 ${state.completed} 项` : `✓ 本轮印章 · 完成 ${state.completed} 项`}
          </div>}
          <h1 className="dict-word">{state.completed ? (state.remaining ? '这一组背完了' : '本轮学习已完成') : '当前没有待学卡片'}</h1>
          {state.completed > 0 && <p className="study-summary-meta">{state.section}</p>}
        </div>
        <button className="card-foot-reveal" onClick={() => state.remaining ? void run('continue') : exit()}>
          {state.remaining ? '继续学习' : '返回词库'} <Key>Enter</Key></button>
      </article> : <article className="study-card-desktop">
        <div className="index-card-head">
          <span><Hole /> {recognition ? '认词' : spell?.isJapanese ? '日语默写' : '英语默写'} · 剩 {state.remaining}</span>
          <span>{state.spellPassed ? '✓ 拼写正确' : state.correcting ? '纠错' : recognition ? 'FSRS-6' : mode === 'tiles' ? '拼块模式' : '键盘模式'}</span>
        </div>
        <div className="study-card-body" onClick={(event) => {
          if (recognition && !state.revealed && !busy && !(event.target instanceof HTMLElement && event.target.closest('button'))) {
            void run('reveal')
          }
        }}>
          <div className={`dict-word-row ${recognition && !state.revealed ? 'front-only' : ''}`}>
            {recognition || state.spellPassed ? <div className="dictionary-word">
              <h1 className="dict-word">{displayText(current.front)}</h1>
              {(state.revealed || state.spellPassed) && detail?.reading && <div className="dict-meta"><span className="dict-kana">{detail.reading}</span></div>}
            </div> : <div><div className="sec-label">根据释义回想拼写</div><div className="dict-def">{spell?.meaning}</div></div>}
            <div className="inline-actions">
              {spell && !state.spellPassed && <button className="pill" onClick={switchMode}>{mode === 'tiles' ? '改用键盘' : '改用拼块'} <Key>M</Key></button>}
              <Actions card={current} speak={speak} star={star} />
            </div>
          </div>
          {(recognition && state.revealed || state.spellPassed) && <DictionaryBody card={current} detail={detail} />}
          {recognition && !state.revealed && <p className="view-sub">按空格查看释义与例句</p>}
          {spell && !state.spellPassed && <>
            {mode === 'tiles' ? <>
              <div className="spell-picked-row"><div className="spell-picked-chars" aria-label="已选拼块">
                {picked.map((id) => <button type="button" className="picked-chip" key={id} onClick={() => setPicked((ids) => ids.filter((i) => i !== id))}>{spell.tiles[id]}</button>)}
                {picked.length === 0 && <span className="view-sub">点击下方拼块作答（{spell.length} 格）</span>}
              </div><IconButton icon="backspace" label="退格" onClick={() => setPicked((ids) => ids.slice(0, -1))} /></div>
              <div className="spell-tiles">{spell.tiles.map((letter, id) => <button type="button" className="spell-tile" key={id}
                disabled={picked.includes(id) || busy} onClick={() => { setPicked((ids) => [...ids, id]); setHideNotice(true) }}>{picked.includes(id) ? '·' : letter}</button>)}</div>
            </> : <form onSubmit={(event) => { event.preventDefault(); if (typed.trim()) void run('check', typed) }}>
              <input className="ink-input spell-input" aria-label="默写答案" autoComplete="off" spellCheck={false}
                placeholder={spell.isJapanese ? '输入假名读音…' : '输入英文拼写…'} value={typed} onChange={(event) => {
                  const value = event.target.value
                  setTyped(value)
                  if (value) setHideNotice(true)
                }} />
            </form>}
            {state.notice && !hideNotice && <div className="spell-feedback" role="status">{state.notice}</div>}
          </>}
        </div>
        {recognition ? state.revealed ? <div className="card-foot-ratings">{ratings.map(([id, label], i) =>
          <button className="card-rate-btn" key={id} disabled={busy} onClick={() => void run('rate', id)}>
            <strong><Key>{i + 1}</Key> {label}</strong><span>{state.intervals[i]}</span></button>,
        )}</div> : <button className="card-foot-reveal" disabled={busy} onClick={() => void run('reveal')}>显示答案 <Key>Space</Key></button> :
          state.spellPassed ? <button className="card-foot-reveal" disabled={busy} onClick={() => void run('next')}>下一题 <Key>Enter</Key></button> :
          <div className="spell-foot-2"><button className="spell-foot-btn" disabled={busy} onClick={() => void run('hint')}>{state.correcting ? '再看答案' : '看提示'} <Key>H</Key></button>
            <button className="spell-foot-btn solid" disabled={busy || !input.trim()} onClick={() => void run('check', input)}>检查 <Key>Enter</Key></button></div>}
      </article>}
    </div>
    <div className="shortcut-bar"><span><Key>Space</Key> 翻面</span><span><Key>1–3</Key> 评分</span><span><Key>R</Key> 朗读</span>
      <span><Key>S</Key> 收藏</span><span><Key>X</Key> 斩</span><span><Key>M</Key> 默写切换</span><span><Key>Z</Key> 撤销</span>
      <span><Key>Esc</Key> 返回</span></div>
  </section>
}
