export interface Review {
  due: number; s: number; d: number; reps: number; lapses: number; last: number; relearn: boolean; firstDay: number
}
export interface Card extends Review {
  id: string; deck: string; front: string; back: string; star: boolean; mastered?: boolean; spellReview?: Review
}
export interface Deck { id: string; folder?: string; name: string; pos: number; spell?: boolean }
export interface Folder { id: string; parent?: string; name: string; pos: number }
export interface Library {
  decks: Deck[]; folders: Folder[]; cards: Card[]; newStudyDay: number; newCardsStudied: number;
  newCardsStudiedByDeck: Record<string, number>
}
export interface DavConfig { serverUrl: string; username: string; remoteFolder: string; password?: string }
export interface PublicSettings {
  pureWhite: boolean; fontScale: number; shuffle: boolean; autoPronounce: boolean; dailyLimit: number;
  dailyLimits: Record<string, number>; activity: Record<string, number>;
  dav: DavConfig & { hasPassword: boolean }
}
export interface Snapshot { library: Library; settings: PublicSettings; today: number; recordings: number; recovery: string | null }
export interface CardDescription {
  reading: string | null; meaning: string; examples: string[]; definitions: string[]; speech: string | null; language: 'ja' | 'en' | null
}
export interface StudyOptions { decks?: string[]; filters?: string[]; free?: boolean; spelling?: boolean }
export type StudyCard = Pick<Card, 'id' | 'deck' | 'front' | 'back' | 'star' | 'mastered'>
export interface StudyState {
  card: StudyCard | null; kind: 'RECOGNITION' | 'SPELLING' | null; revealed: boolean; correcting: boolean; spellPassed?: boolean;
  notice: string | null; speak: string | null; free: boolean; remaining: number; completed: number; paused: boolean;
  section: string; canUndo: boolean; intervals: string[]; spell: { meaning: string; isJapanese: boolean; length: number; tiles: string[] } | null
}
export type ExportRequest = { kind: 'backup' } | { kind: 'txt' | 'deck' | 'folder'; id: string }
export interface ReleaseUpdateInfo {
  currentVersion: string; latestTag: string; latestVersion: string;
  hasUpdate: boolean; notes: string; downloadUrl: string;
}
export interface DesktopApi {
  snapshot(): Promise<Snapshot>;
  change(operation: string, payload: Record<string, unknown>): Promise<string>;
  search(query: string): Promise<{ cards: StudyCard[]; decks: Deck[]; folders: Folder[] }>;
  describe(front: string, back: string): Promise<CardDescription>;
  startStudy(options: StudyOptions): Promise<StudyState>;
  study(command: string, input?: string): Promise<StudyState>;
  audio(front: string, back: string): Promise<string | null>;
  importFiles(): Promise<string | null>;
  importDropped(files: File[]): Promise<string | null>;
  exportFiles(request: ExportRequest): Promise<string | null>;
  scanAudio(): Promise<{ count: number; bytes: number }>;
  cleanAudio(): Promise<number>;
  saveSettings(settings: Partial<Pick<PublicSettings, 'pureWhite' | 'fontScale' | 'shuffle' | 'autoPronounce' | 'dailyLimit' | 'dailyLimits'>>): Promise<void>;
  saveDav(settings: DavConfig): Promise<void>;
  sync(track: 'library' | 'audio'): Promise<string>;
  checkUpdate(): Promise<ReleaseUpdateInfo>;
  openExternal(url: string): Promise<void>;
  window(action: 'minimize' | 'maximize' | 'close'): Promise<void>;
}
