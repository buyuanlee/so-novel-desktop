import { invoke } from '@tauri-apps/api/core'
import { open } from '@tauri-apps/plugin-dialog'
import { openPath, revealItemInDir } from '@tauri-apps/plugin-opener'
import type {
  AppConfig,
  BatchResolveResult,
  BookProbeResult,
  DownloadRequest,
  HealthInfo,
  JsonResponse,
  LocalBookItem,
  LogsPayload,
  RulesSummary,
  SearchResult,
  SourceInfo,
  TaskSnapshot,
} from '../types'

let resolvedBaseUrl: string | null = null

export function isTauriEnv(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window
}

export async function getBaseUrl(): Promise<string> {
  if (resolvedBaseUrl) return resolvedBaseUrl
  const url = isTauriEnv()
    ? await invoke<string>('get_backend_url')
    : import.meta.env.VITE_API_BASE || 'http://127.0.0.1:7765'
  resolvedBaseUrl = url
  return url
}

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const baseUrl = await getBaseUrl()
  const resp = await fetch(`${baseUrl}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers || {}),
    },
  })
  const payload = (await resp.json()) as JsonResponse<T>
  if (!resp.ok || payload.code >= 400) {
    throw new Error(payload.message || `请求失败 (${resp.status})`)
  }
  return payload.data
}

export const Api = {
  getHealth: () => requestJson<HealthInfo>('/api/health'),
  getConfig: () => requestJson<AppConfig>('/api/config'),
  saveConfig: (config: Partial<AppConfig>) =>
    requestJson<AppConfig>('/api/config', {
      method: 'POST',
      body: JSON.stringify(config),
    }),

  aggregatedSearch: (kw: string, searchLimit?: number | null) => {
    const params = new URLSearchParams({ kw })
    if (searchLimit && searchLimit > 0) {
      params.set('searchLimit', String(searchLimit))
    }
    return requestJson<SearchResult[]>(`/search/aggregated?${params.toString()}`)
  },

  singleSearch: (opts: { sourceId?: number; kw?: string; bookUrl?: string }) => {
    const params = new URLSearchParams()
    if (opts.sourceId) params.set('sourceId', String(opts.sourceId))
    if (opts.kw) params.set('kw', opts.kw)
    if (opts.bookUrl) params.set('bookUrl', opts.bookUrl)
    return requestJson<SearchResult[]>(`/api/search/single?${params.toString()}`)
  },

  getSuggestions: (kw: string) =>
    requestJson<string[]>(`/suggestion?kw=${encodeURIComponent(kw)}`),

  probeBook: (url: string, sourceId?: number) => {
    const params = new URLSearchParams({ url })
    if (sourceId) params.set('sourceId', String(sourceId))
    return requestJson<BookProbeResult>(`/api/book/probe?${params.toString()}`)
  },

  submitDownload: (reqs: DownloadRequest | DownloadRequest[]) =>
    requestJson<TaskSnapshot | TaskSnapshot[]>('/api/tasks/download', {
      method: 'POST',
      body: JSON.stringify(reqs),
    }),

  batchResolve: (sourceId: number, lines: string[]) =>
    requestJson<BatchResolveResult>('/api/tasks/batch-resolve', {
      method: 'POST',
      body: JSON.stringify({ sourceId, lines }),
    }),

  getTasks: () => requestJson<TaskSnapshot[]>('/api/tasks'),
  pauseTask: (taskId: string) =>
    requestJson<TaskSnapshot>(`/api/tasks/pause?taskId=${encodeURIComponent(taskId)}`, {
      method: 'POST',
    }),
  resumeTask: (taskId: string) =>
    requestJson<TaskSnapshot>(`/api/tasks/resume?taskId=${encodeURIComponent(taskId)}`, {
      method: 'POST',
    }),
  cancelTask: (taskId: string) =>
    requestJson<TaskSnapshot>(`/api/tasks/cancel?taskId=${encodeURIComponent(taskId)}`, {
      method: 'POST',
    }),
  clearFinishedTasks: () =>
    requestJson<{ removed: number }>('/api/tasks/clear', { method: 'POST' }),

  getLocalBooks: () => requestJson<LocalBookItem[]>('/local-books'),
  deleteLocalBook: (filename: string) =>
    requestJson<null>(`/book-delete?filename=${encodeURIComponent(filename)}`),

  getSources: () => requestJson<SourceInfo[]>('/sources'),
  checkSources: () => requestJson<SourceInfo[]>('/sources/check'),
  getSourceDetail: (id: number) =>
    requestJson<Record<string, unknown>>(`/api/sources/detail?id=${id}`),

  getRules: () => requestJson<RulesSummary>('/api/rules'),
  switchRules: (activeRules: string) =>
    requestJson<RulesSummary & { sources: SourceInfo[] }>('/api/rules/switch', {
      method: 'POST',
      body: JSON.stringify({ activeRules }),
    }),

  getLogs: (file?: string, lines = 200) => {
    const params = new URLSearchParams({ lines: String(lines) })
    if (file) params.set('file', file)
    return requestJson<LogsPayload>(`/api/logs?${params.toString()}`)
  },

  async pickDirectory(defaultPath?: string): Promise<string | null> {
    if (!isTauriEnv()) return null
    const selected = await open({
      directory: true,
      multiple: false,
      defaultPath,
      title: '选择小说导出目录',
    })
    return typeof selected === 'string' ? selected : null
  },

  async revealInFinder(path: string): Promise<void> {
    if (!isTauriEnv()) return
    await revealItemInDir(path)
  },

  async openFile(path: string): Promise<void> {
    if (!isTauriEnv()) return
    await openPath(path)
  },
}
