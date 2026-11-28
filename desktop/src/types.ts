export type ExportFormat = 'epub' | 'txt' | 'html' | 'pdf'
export type SpeedMode = 'rule' | 'balanced' | 'turbo'

export interface JsonResponse<T> {
  code: number
  message: string
  data: T
}

export interface HealthInfo {
  status: string
  version: string
  activeRules: string
  sourceCount: number
  downloadPath: string
}

export interface AppConfig {
  version?: string
  autoUpdate: number
  ghProxy: string
  cfBypass: string
  downloadPath: string
  extName: ExportFormat | string
  txtEncoding: string
  preserveChapterCache: number
  enableProgressbar: number
  language: string
  activeRules: string
  sourceId: number
  searchLimit: number
  searchFilter: number
  concurrency: number
  minInterval: number
  maxInterval: number
  enableRetry: number
  maxRetries: number
  retryMinInterval: number
  retryMaxInterval: number
  overrideRuleCrawl: number
  maxConcurrentBooks: number
  webEnabled?: number
  webPort?: number
  qidianCookie: string
  proxyEnabled: number
  proxyHost: string
  proxyPort: number
}

export interface SearchResult {
  sourceId: number
  sourceName: string
  url: string
  bookName: string
  author?: string
  intro?: string
  category?: string
  latestChapter?: string
  lastUpdateTime?: string
  status?: string
  wordCount?: string
}

export interface BookProbeResult {
  url: string
  sourceId: number
  sourceName: string
  bookName: string
  author: string
  intro?: string
  latestChapter?: string
  chapterCount: number
  estimatedBytes: Record<ExportFormat, number>
}

export interface DownloadRequest {
  url: string
  sourceId?: number
  sourceName?: string
  bookName?: string
  author?: string
  format?: string
  language?: string
  concurrency?: number | null
  speedMode?: SpeedMode
}

export type TaskStatus = 'QUEUED' | 'RUNNING' | 'PAUSED' | 'DONE' | 'FAILED' | 'CANCELLED'

export interface TaskSnapshot {
  taskId: string
  url: string
  sourceId: number
  sourceName: string
  bookName: string
  author: string
  format: string
  language: string
  concurrency?: number | null
  speedMode?: SpeedMode | string
  effectiveConcurrency: number
  status: TaskStatus
  stage: string
  index: number
  total: number
  downloadedBytes: number
  estimatedTotalBytes: number
  outputSizeBytes: number
  chaptersPerSecond: number
  etaSeconds: number
  message: string
  outputFile?: string
  outputPath?: string
  elapsedSeconds?: number
  createdAt: number
  updatedAt: number
}

export interface BatchResolveResult {
  matched: SearchResult[]
  unmatched: string[]
  total: number
}

export interface LocalBookItem {
  name: string
  path?: string
  ext?: string
  size: number
  timestamp: number
}

export interface SourceInfo {
  id: number
  name: string
  url: string
  comment?: string
  needProxy: boolean
  disabled: boolean
  paginatedChapter?: boolean
  ruleConcurrency?: number | null
  delay?: number
  code?: number
}

export interface RuleFileInfo {
  fileName: string
  count: number
  active: boolean
}

export interface RulesSummary {
  activeRules: string
  files: RuleFileInfo[]
}

export interface LogsPayload {
  files: string[]
  lines: string[]
}
