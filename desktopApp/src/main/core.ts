import path from 'node:path'
import type { app } from '../../dist/core/InkMemo-shared'

type Core = typeof app.kompakt.flashcards.core
const generated = require(path.join(__dirname, '../../dist/core/InkMemo-shared.js')) as {
  app: { kompakt: { flashcards: { core: Core } } }
}
export const core = generated.app.kompakt.flashcards.core
export const fromJson = <T>(text: string): T => JSON.parse(text) as T
