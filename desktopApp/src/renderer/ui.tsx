import React, { useEffect, useId, useRef, useState, type ReactNode } from 'react'
import type { Card, CardDescription, DesktopApi, Snapshot, StudyCard } from '../shared/api'
import logo from '../../assets/icon.svg'

declare global { interface Window { inkMemo: DesktopApi } }
export const api = window.inkMemo

export function Logo() { return <img className="app-icon-sm" src={logo} alt="" /> }
export function Hole() { return <span className="hole" aria-hidden="true" /> }
export function Key({ children }: { children: ReactNode }) { return <kbd className="kbd">{children}</kbd> }
export function Icon({ name }: { name: 'speaker' | 'star' | 'backspace' | 'edit' | 'close' }) {
  return <svg className={name === 'star' ? 'star-svg' : undefined} viewBox="0 0 24 24" aria-hidden="true">
    {name === 'speaker' && <>
      <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
      <path d="M15.54 8.46a5 5 0 0 1 0 7.07m3.53-10.6a10 10 0 0 1 0 14.14" />
    </>}
    {name === 'star' && <polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2" />}
    {name === 'backspace' && <path d="M21 4H8l-7 8 7 8h13a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zM18 9l-6 6m0-6 6 6" />}
    {name === 'edit' && <>
      <path d="M12 20h9" />
      <path d="M16.5 3.5a2.121 2.121 0 1 1 3 3L7 19l-4 1 1-4L16.5 3.5z" />
    </>}
    {name === 'close' && <path d="M18 6L6 18M6 6l12 12" />}
  </svg>
}

export function IconButton({ icon, label, onClick, pressed, small = false }: {
  icon: 'speaker' | 'star' | 'backspace' | 'edit' | 'close'; label: string; onClick: () => void; pressed?: boolean; small?: boolean
}) {
  return <button type="button" className={`icon-btn ${small ? 'sm' : ''} ${pressed ? 'solid' : ''}`}
    title={label} aria-label={label} aria-pressed={pressed} onClick={(event) => { event.stopPropagation(); onClick() }}>
    <Icon name={icon} />
  </button>
}
export function Actions({ card, speak, star, small }: {
  card: StudyCard; speak: (card: StudyCard) => void; star: (card: StudyCard) => void; small?: boolean
}) {
  return <div className="dict-icons">
    <IconButton icon="speaker" label="朗读" small={small} onClick={() => speak(card)} />
    <IconButton icon="star" label={card.star ? '取消收藏' : '收藏'} small={small} pressed={card.star} onClick={() => star(card)} />
  </div>
}

export function Header({ title, sub, children }: { title: string; sub?: ReactNode; children?: ReactNode }) {
  return <header className="view-header">
    <div><h1 className="view-title"><Hole />{title}</h1>{sub && <p className="view-sub">{sub}</p>}</div>
    {children && <div className="header-actions">{children}</div>}
  </header>
}
export function IndexCard({ title, stamp, children }: { title: string; stamp?: string; children: ReactNode }) {
  return <section className="index-card thin"><div className="index-card-head">
    <span><Hole /> {title}</span>{stamp && <span>{stamp}</span>}
  </div>{children}</section>
}

export function Modal({ title, close, wide, children }: { title: string; close: () => void; wide?: boolean; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  const heading = useId()
  useEffect(() => { const dialog = ref.current; if (dialog && !dialog.open) dialog.showModal() }, [])
  return <dialog className={`modal-box ${wide ? 'wide' : ''}`} ref={ref} aria-labelledby={heading}
    onCancel={(event) => { event.preventDefault(); close() }}>
    <div className="modal-head"><strong id={heading} className="modal-title">{title}</strong>
      <button type="button" aria-label="关闭" className="btn sm sharp" onClick={close}>✕</button></div>
    {children}
  </dialog>
}

export function useDescription(card: Pick<Card, 'front' | 'back'> | null) {
  const [detail, setDetail] = useState<CardDescription | null>(null)
  const front = card?.front
  const back = card?.back
  useEffect(() => {
    let current = true
    setDetail(null)
    if (front != null && back != null) void api.describe(front, back).then((value) => {
      if (current) setDetail(value)
    }).catch(() => undefined)
    return () => { current = false }
  }, [front, back])
  return detail
}
export const displayText = (text: string) => text.replace(/\*\*([^*]+)\*\*|\*([^*]+)\*/g, '$1$2')
export const firstLine = (text: string) => displayText(text).split('\n').find((line) => line.trim()) ?? ''
export const epochDay = (time: number) => {
  const date = new Date(time)
  return Math.floor(Date.UTC(date.getFullYear(), date.getMonth(), date.getDate()) / 86400000)
}
export function reviewCount(cards: Card[], now = Date.now()) {
  return cards.filter((card) => !card.mastered && card.reps > 0 && (card.due <= now || card.relearn)).length
}
export function folderPath(snapshot: Snapshot, id?: string | null) {
  const result: string[] = []
  const visited = new Set<string>()
  while (id && !visited.has(id)) {
    visited.add(id)
    const folder = snapshot.library.folders.find((item) => item.id === id)
    if (!folder) break
    result.unshift(folder.name)
    id = folder.parent
  }
  return result.join(' / ') || '根目录'
}

export function DictionaryBody({ card, detail }: { card: StudyCard; detail: CardDescription | null }) {
  return <div className="dictionary-entry">
    <div className="sec-label">释义</div>
    <div className="dict-def">{detail?.meaning || displayText(card.back)}</div>
    {!!detail?.definitions.length && <details className="dict-en-toggle">
      <summary>英文释义</summary><div className="dict-en-body">{detail.definitions.join('\n')}</div>
    </details>}
    {!!detail?.examples.length && <div className="dictionary-examples">
      <div className="sec-label">例句</div>
      {detail.examples.map((example, i) => <div className="dict-example" key={i}>{example}</div>)}
    </div>}
  </div>
}
