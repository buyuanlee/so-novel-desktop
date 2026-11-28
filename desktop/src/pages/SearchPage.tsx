import { useEffect, useMemo, useState } from 'react'
import {
  Search,
  Download,
  ExternalLink,
  Clock,
  Sparkles,
  Link2,
  BookOpen,
  ChevronDown,
  Loader2,
  X,
  Zap,
  Gauge,
} from 'lucide-react'
import { Api } from '../api/client'
import { estimateBytesFromWordCount, formatBytes } from '../utils/format'
import type {
  AppConfig,
  BookProbeResult,
  ExportFormat,
  LocalBookItem,
  SearchResult,
  SourceInfo,
  SpeedMode,
} from '../types'

interface SearchHistoryEntry {
  keyword: string
  results: SearchResult[]
  timestamp: number
}

interface SearchPageProps {
  config: AppConfig
  sources: SourceInfo[]
  localBooks: LocalBookItem[]
  onTaskQueued: () => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

const HISTORY_KEY = 'sonovel_desktop_search_history'
const SPEED_MODE_KEY = 'sonovel_desktop_speed_mode'
const FORMATS: ExportFormat[] = ['epub', 'txt', 'pdf', 'html']

export function SearchPage({
  config,
  sources,
  localBooks,
  onTaskQueued,
  onToast,
}: SearchPageProps) {
  const [mode, setMode] = useState<'aggregated' | 'single'>('aggregated')
  const [keyword, setKeyword] = useState('')
  const [selectedSourceId, setSelectedSourceId] = useState<number>(() => sources[0]?.id ?? 1)
  const [bookUrlInput, setBookUrlInput] = useState('')
  const [singleInputType, setSingleInputType] = useState<'keyword' | 'url'>('keyword')

  const [loading, setLoading] = useState(false)
  const [results, setResults] = useState<SearchResult[]>([])
  const [filterText, setFilterText] = useState('')
  const [onlyFastSources, setOnlyFastSources] = useState(false)
  const [suggestions, setSuggestions] = useState<string[]>([])
  const [showSuggestions, setShowSuggestions] = useState(false)
  const [probeCache, setProbeCache] = useState<Record<string, BookProbeResult>>({})
  const [probingUrls, setProbingUrls] = useState<Record<string, boolean>>({})

  const [speedMode, setSpeedMode] = useState<SpeedMode>(() => {
    const saved = localStorage.getItem(SPEED_MODE_KEY)
    return saved === 'rule' || saved === 'balanced' || saved === 'turbo' ? saved : 'balanced'
  })

  const [history, setHistory] = useState<SearchHistoryEntry[]>(() => {
    try {
      return JSON.parse(localStorage.getItem(HISTORY_KEY) || '[]')
    } catch {
      return []
    }
  })

  const [defaultFormat, setDefaultFormat] = useState<ExportFormat>(
    (config.extName as ExportFormat) || 'epub',
  )
  const [openMenuIdx, setOpenMenuIdx] = useState<number | null>(null)
  const [page, setPage] = useState(1)
  const pageSize = 20

  const sourceMap = useMemo(() => {
    const map = new Map<number, SourceInfo>()
    for (const s of sources) map.set(s.id, s)
    return map
  }, [sources])

  const localBookMap = useMemo(() => {
    const map = new Map<string, LocalBookItem>()
    for (const b of localBooks) {
      map.set(b.name.toLowerCase(), b)
    }
    return map
  }, [localBooks])

  useEffect(() => {
    if (sources.length > 0 && !sources.some((s) => s.id === selectedSourceId)) {
      setSelectedSourceId(sources[0].id)
    }
  }, [sources, selectedSourceId])

  useEffect(() => {
    if (config.extName && FORMATS.includes(config.extName as ExportFormat)) {
      setDefaultFormat(config.extName as ExportFormat)
    }
  }, [config.extName])

  useEffect(() => {
    if (mode !== 'aggregated' || !keyword.trim() || keyword.trim().length < 2) {
      setSuggestions([])
      return
    }
    const timer = setTimeout(async () => {
      try {
        const list = await Api.getSuggestions(keyword.trim())
        setSuggestions(list)
      } catch {
        setSuggestions([])
      }
    }, 260)
    return () => clearTimeout(timer)
  }, [keyword, mode])

  const isFastSource = (sourceId: number) => {
    const s = sourceMap.get(sourceId)
    if (!s) return true
    return !s.paginatedChapter && (!s.ruleConcurrency || s.ruleConcurrency >= 10)
  }

  const filteredResults = useMemo(() => {
    const q = filterText.trim().toLowerCase()
    return results.filter((r) => {
      if (onlyFastSources && !isFastSource(r.sourceId)) return false
      if (!q) return true
      return (
        r.bookName?.toLowerCase().includes(q) ||
        r.author?.toLowerCase().includes(q) ||
        r.sourceName?.toLowerCase().includes(q)
      )
    })
  }, [results, filterText, onlyFastSources, sourceMap])

  const totalPages = Math.max(1, Math.ceil(filteredResults.length / pageSize))
  const pageItems = useMemo(
    () => filteredResults.slice((page - 1) * pageSize, page * pageSize),
    [filteredResults, page],
  )

  const saveHistory = (kw: string, list: SearchResult[]) => {
    const next = [
      { keyword: kw, results: list.slice(0, 80), timestamp: Date.now() },
      ...history.filter((h) => h.keyword !== kw),
    ].slice(0, 12)
    setHistory(next)
    try {
      localStorage.setItem(HISTORY_KEY, JSON.stringify(next))
    } catch {
      // ignore storage quota errors
    }
  }

  const handleSpeedModeChange = (next: SpeedMode) => {
    setSpeedMode(next)
    localStorage.setItem(SPEED_MODE_KEY, next)
  }

  const handleProbe = async (item: SearchResult) => {
    if (probingUrls[item.url]) return
    setProbingUrls((prev) => ({ ...prev, [item.url]: true }))
    try {
      const probe = await Api.probeBook(item.url, item.sourceId)
      setProbeCache((prev) => ({ ...prev, [item.url]: probe }))
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setProbingUrls((prev) => ({ ...prev, [item.url]: false }))
    }
  }

  const handleSearch = async (overrideKw?: string) => {
    const kw = (overrideKw ?? keyword).trim()
    setShowSuggestions(false)

    if (mode === 'single' && singleInputType === 'url') {
      if (!bookUrlInput.trim()) {
        onToast('error', '请输入书籍详情页 URL')
        return
      }
      setLoading(true)
      try {
        const res = await Api.singleSearch({
          sourceId: selectedSourceId,
          bookUrl: bookUrlInput.trim(),
        })
        setResults(res)
        setPage(1)
        if (res.length === 0) onToast('info', '未能从该详情页提取到书籍信息')
      } catch (e) {
        onToast('error', (e as Error).message)
      } finally {
        setLoading(false)
      }
      return
    }

    if (!kw) {
      onToast('error', '请输入书名或作者关键词')
      return
    }
    setLoading(true)
    try {
      const res =
        mode === 'aggregated'
          ? await Api.aggregatedSearch(kw, config.searchLimit > 0 ? config.searchLimit : undefined)
          : await Api.singleSearch({ sourceId: selectedSourceId, kw })
      setResults(res)
      setPage(1)
      setFilterText('')
      if (res.length === 0) {
        onToast('info', '未搜索到相关书籍，可尝试切换书源或简化关键词')
      } else if (mode === 'aggregated') {
        saveHistory(kw, res)
      }
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setLoading(false)
    }
  }

  const handleDownload = async (item: SearchResult, format: ExportFormat) => {
    setOpenMenuIdx(null)
    try {
      await Api.submitDownload({
        url: item.url,
        sourceId: item.sourceId,
        sourceName: item.sourceName,
        bookName: item.bookName,
        author: item.author,
        format,
        language: config.language,
        speedMode,
      })
      onTaskQueued()
      onToast('success', `已加入下载队列：《${item.bookName}》(${format.toUpperCase()})`)
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const findLocalMatch = (item: SearchResult): LocalBookItem | undefined => {
    const ext = defaultFormat === 'html' ? 'zip' : defaultFormat
    const expected = `${item.bookName}(${item.author || ''}).${ext}`.toLowerCase()
    return localBookMap.get(expected)
  }

  return (
    <div className="space-y-5" onClick={() => setOpenMenuIdx(null)}>
      {/* 顶部模式切换与搜索区 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div className="inline-flex p-1 rounded-xl bg-stone-100 dark:bg-zinc-800 border border-stone-200/60 dark:border-zinc-700/60">
            <button
              type="button"
              onClick={() => setMode('aggregated')}
              className={`px-3.5 py-1.5 rounded-lg text-sm font-medium transition-colors flex items-center gap-1.5 ${
                mode === 'aggregated'
                  ? 'bg-white dark:bg-zinc-900 text-indigo-600 dark:text-indigo-400 shadow-xs'
                  : 'text-stone-600 dark:text-zinc-400 hover:text-stone-900 dark:hover:text-zinc-200'
              }`}
            >
              <Sparkles className="w-3.5 h-3.5" />
              聚合搜索
            </button>
            <button
              type="button"
              onClick={() => setMode('single')}
              className={`px-3.5 py-1.5 rounded-lg text-sm font-medium transition-colors flex items-center gap-1.5 ${
                mode === 'single'
                  ? 'bg-white dark:bg-zinc-900 text-indigo-600 dark:text-indigo-400 shadow-xs'
                  : 'text-stone-600 dark:text-zinc-400 hover:text-stone-900 dark:hover:text-zinc-200'
              }`}
            >
              <BookOpen className="w-3.5 h-3.5" />
              单源搜索 / 直连
            </button>
          </div>

          <div className="flex flex-wrap items-center gap-3 text-xs text-stone-500 dark:text-zinc-400">
            <div className="inline-flex items-center p-0.5 rounded-lg bg-stone-100 dark:bg-zinc-800 border border-stone-200/70 dark:border-zinc-700/70">
              <span className="px-2 flex items-center gap-1 text-stone-500 dark:text-zinc-400">
                <Zap className="w-3.5 h-3.5 text-amber-500" />
                速率
              </span>
              {(
                [
                  ['rule', '规则默认'],
                  ['balanced', '均衡 12线程'],
                  ['turbo', '极速 32线程'],
                ] as const
              ).map(([modeKey, label]) => (
                <button
                  key={modeKey}
                  type="button"
                  onClick={() => handleSpeedModeChange(modeKey)}
                  className={`px-2 py-1 rounded-md text-xs font-medium transition-colors cursor-pointer ${
                    speedMode === modeKey
                      ? 'bg-white dark:bg-zinc-900 text-indigo-600 dark:text-indigo-400 shadow-xs'
                      : 'text-stone-600 dark:text-zinc-400 hover:text-stone-900 dark:hover:text-zinc-200'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            <div className="flex items-center gap-1.5">
              <span>默认格式</span>
              <select
                value={defaultFormat}
                onChange={(e) => setDefaultFormat(e.target.value as ExportFormat)}
                className="px-2.5 py-1 rounded-lg bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-stone-700 dark:text-zinc-200 text-xs font-medium focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
              >
                {FORMATS.map((fmt) => (
                  <option key={fmt} value={fmt}>
                    {fmt.toUpperCase()}
                  </option>
                ))}
              </select>
            </div>
          </div>
        </div>

        {mode === 'single' && (
          <div className="flex flex-wrap items-center gap-3 mb-3">
            <select
              value={selectedSourceId}
              onChange={(e) => setSelectedSourceId(Number(e.target.value))}
              className="flex-1 min-w-[220px] px-3 py-2 rounded-xl bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
            >
              {sources.map((s) => (
                <option key={s.id} value={s.id}>
                  #{s.id} {s.name} {s.paginatedChapter ? '[分页]' : '[单页快源]'}{' '}
                  {s.ruleConcurrency ? `[限${s.ruleConcurrency}线程]` : ''} {s.disabled ? '[已禁用]' : ''}
                </option>
              ))}
            </select>
            <div className="inline-flex rounded-xl border border-stone-200 dark:border-zinc-700 overflow-hidden text-xs">
              <button
                type="button"
                onClick={() => setSingleInputType('keyword')}
                className={`px-3 py-2 font-medium ${
                  singleInputType === 'keyword'
                    ? 'bg-indigo-50 dark:bg-indigo-950/60 text-indigo-600 dark:text-indigo-300'
                    : 'bg-white dark:bg-zinc-900 text-stone-500 dark:text-zinc-400'
                }`}
              >
                按书名/作者
              </button>
              <button
                type="button"
                onClick={() => setSingleInputType('url')}
                className={`px-3 py-2 font-medium flex items-center gap-1 border-l border-stone-200 dark:border-zinc-700 ${
                  singleInputType === 'url'
                    ? 'bg-indigo-50 dark:bg-indigo-950/60 text-indigo-600 dark:text-indigo-300'
                    : 'bg-white dark:bg-zinc-900 text-stone-500 dark:text-zinc-400'
                }`}
              >
                <Link2 className="w-3 h-3" />
                直连详情页 URL
              </button>
            </div>
          </div>
        )}

        <div className="relative flex gap-2.5">
          {mode === 'single' && singleInputType === 'url' ? (
            <input
              type="url"
              value={bookUrlInput}
              onChange={(e) => setBookUrlInput(e.target.value)}
              onKeyDown={(e) => e.key === 'Enter' && handleSearch()}
              placeholder="粘贴书籍详情页网址，例如 https://www.shuhaige.net/12345/"
              className="flex-1 px-4 py-2.5 rounded-xl bg-stone-50 dark:bg-zinc-800/80 border border-stone-200 dark:border-zinc-700 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
            />
          ) : (
            <div className="relative flex-1">
              <Search className="w-4 h-4 text-stone-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
              <input
                type="text"
                value={keyword}
                onFocus={() => setShowSuggestions(true)}
                onBlur={() => setTimeout(() => setShowSuggestions(false), 180)}
                onChange={(e) => {
                  setKeyword(e.target.value)
                  setShowSuggestions(true)
                }}
                onKeyDown={(e) => e.key === 'Enter' && handleSearch()}
                placeholder="输入书名或作者名，例如：诡秘之主、凡人修仙传..."
                className="w-full pl-10 pr-9 py-2.5 rounded-xl bg-stone-50 dark:bg-zinc-800/80 border border-stone-200 dark:border-zinc-700 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
              />
              {keyword && (
                <button
                  type="button"
                  onClick={() => setKeyword('')}
                  className="absolute right-3 top-1/2 -translate-y-1/2 text-stone-400 hover:text-stone-600"
                >
                  <X className="w-4 h-4" />
                </button>
              )}

              {showSuggestions && suggestions.length > 0 && (
                <div className="absolute left-0 right-0 top-full mt-1.5 z-30 rounded-xl bg-white dark:bg-zinc-900 border border-stone-200 dark:border-zinc-700 shadow-xl py-1 max-h-60 overflow-y-auto">
                  {suggestions.map((sug) => (
                    <button
                      key={sug}
                      type="button"
                      onMouseDown={() => {
                        setKeyword(sug)
                        handleSearch(sug)
                      }}
                      className="w-full text-left px-3.5 py-2 text-sm hover:bg-stone-100 dark:hover:bg-zinc-800 flex items-center gap-2"
                    >
                      <Search className="w-3.5 h-3.5 text-stone-400" />
                      <span>{sug}</span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}

          <button
            type="button"
            disabled={loading}
            onClick={() => handleSearch()}
            className="px-5 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white text-sm font-medium transition-colors flex items-center gap-2 shrink-0 cursor-pointer"
          >
            {loading ? <Loader2 className="w-4 h-4 animate-spin" /> : <Search className="w-4 h-4" />}
            {loading ? '搜索中...' : '搜索'}
          </button>
        </div>

        {/* 最近搜索历史 */}
        {history.length > 0 && mode === 'aggregated' && (
          <div className="mt-3.5 flex flex-wrap items-center gap-1.5">
            <span className="text-xs text-stone-400 flex items-center gap-1 mr-1">
              <Clock className="w-3 h-3" />
              最近
            </span>
            {history.slice(0, 8).map((item) => (
              <button
                key={item.keyword}
                type="button"
                onClick={() => {
                  setKeyword(item.keyword)
                  setResults(item.results)
                  setPage(1)
                }}
                className="px-2.5 py-0.5 rounded-full text-xs bg-stone-100 dark:bg-zinc-800 text-stone-600 dark:text-zinc-300 hover:bg-indigo-50 hover:text-indigo-600 dark:hover:bg-indigo-950/60 dark:hover:text-indigo-300 transition-colors"
              >
                {item.keyword}
                <span className="ml-1 opacity-55">({item.results.length})</span>
              </button>
            ))}
          </div>
        )}
      </div>

      {/* 搜索结果列表 */}
      {results.length > 0 ? (
        <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 shadow-xs overflow-hidden">
          <div className="px-5 py-3.5 border-b border-stone-100 dark:border-zinc-800 flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <span className="text-sm font-medium">
                共找到 <span className="text-indigo-600 dark:text-indigo-400 font-semibold">{filteredResults.length}</span> 条结果
              </span>
              <label className="inline-flex items-center gap-1.5 text-xs text-stone-500 dark:text-zinc-400 cursor-pointer">
                <input
                  type="checkbox"
                  checked={onlyFastSources}
                  onChange={(e) => {
                    setOnlyFastSources(e.target.checked)
                    setPage(1)
                  }}
                  className="accent-indigo-600"
                />
                仅显示单页快源
              </label>
            </div>
            <input
              type="text"
              value={filterText}
              onChange={(e) => {
                setFilterText(e.target.value)
                setPage(1)
              }}
              placeholder="在结果中二次筛选书名 / 作者 / 书源..."
              className="px-3 py-1.5 rounded-lg bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-xs w-64 focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
            />
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="bg-stone-50/80 dark:bg-zinc-800/50 text-left text-xs text-stone-500 dark:text-zinc-400 border-b border-stone-100 dark:border-zinc-800">
                  <th className="py-2.5 px-4 font-medium w-10">#</th>
                  <th className="py-2.5 px-4 font-medium">书名</th>
                  <th className="py-2.5 px-4 font-medium">作者</th>
                  <th className="py-2.5 px-4 font-medium">最新章节</th>
                  <th className="py-2.5 px-4 font-medium">预估大小 / 字数</th>
                  <th className="py-2.5 px-4 font-medium">书源速率</th>
                  <th className="py-2.5 px-4 font-medium text-right">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-stone-100 dark:divide-zinc-800/80">
                {pageItems.map((item, idx) => {
                  const globalIdx = (page - 1) * pageSize + idx
                  const srcMeta = sourceMap.get(item.sourceId)
                  const fast = isFastSource(item.sourceId)
                  const probe = probeCache[item.url]
                  const probing = Boolean(probingUrls[item.url])
                  const wordEstBytes = estimateBytesFromWordCount(item.wordCount, defaultFormat)
                  const localMatch = findLocalMatch(item)

                  return (
                    <tr
                      key={`${item.sourceId}-${item.url}-${globalIdx}`}
                      className="hover:bg-stone-50/70 dark:hover:bg-zinc-800/40 transition-colors"
                    >
                      <td className="py-3 px-4 text-xs text-stone-400 tabular-nums">{globalIdx + 1}</td>
                      <td className="py-3 px-4 font-medium text-stone-900 dark:text-zinc-100">
                        <div className="flex items-center gap-2">
                          <span>{item.bookName}</span>
                          {item.status && (
                            <span className="px-1.5 py-0.5 text-[10px] rounded bg-stone-100 dark:bg-zinc-800 text-stone-500 dark:text-zinc-400">
                              {item.status}
                            </span>
                          )}
                        </div>
                      </td>
                      <td className="py-3 px-4 text-stone-600 dark:text-zinc-300">{item.author || '—'}</td>
                      <td className="py-3 px-4 text-stone-500 dark:text-zinc-400 max-w-[220px] truncate" title={item.latestChapter}>
                        {item.latestChapter || '—'}
                      </td>
                      <td className="py-3 px-4 text-xs whitespace-nowrap">
                        <div className="flex flex-col gap-0.5">
                          {localMatch && (
                            <span className="inline-flex items-center w-fit px-1.5 py-0.5 rounded bg-emerald-100 dark:bg-emerald-950 text-emerald-700 dark:text-emerald-300 text-[11px] font-medium">
                              本地已有 {formatBytes(localMatch.size)}
                            </span>
                          )}
                          {probe ? (
                            <span className="text-stone-700 dark:text-zinc-200 tabular-nums font-medium">
                              {probe.chapterCount} 章 · 约 {formatBytes(probe.estimatedBytes[defaultFormat])}
                            </span>
                          ) : item.wordCount ? (
                            <span className="text-stone-600 dark:text-zinc-300 tabular-nums">
                              {item.wordCount}
                              {wordEstBytes ? ` · ~${formatBytes(wordEstBytes)}` : ''}
                            </span>
                          ) : (
                            <button
                              type="button"
                              disabled={probing}
                              onClick={() => handleProbe(item)}
                              className="inline-flex items-center gap-1 w-fit px-2 py-0.5 rounded-md border border-stone-200 dark:border-zinc-700 text-[11px] text-stone-600 dark:text-zinc-300 hover:border-indigo-400 hover:text-indigo-600 dark:hover:text-indigo-300 cursor-pointer"
                            >
                              {probing ? (
                                <Loader2 className="w-3 h-3 animate-spin" />
                              ) : (
                                <Gauge className="w-3 h-3" />
                              )}
                              {probing ? '探测中...' : '测大小'}
                            </button>
                          )}
                        </div>
                      </td>
                      <td className="py-3 px-4 whitespace-nowrap">
                        <div className="flex flex-col gap-0.5">
                          <a
                            href={item.url}
                            target="_blank"
                            rel="noreferrer"
                            className="inline-flex items-center gap-1 text-xs text-indigo-600 dark:text-indigo-400 hover:underline"
                          >
                            <span>{item.sourceName || `#${item.sourceId}`}</span>
                            <ExternalLink className="w-3 h-3 opacity-70" />
                          </a>
                          <div className="flex items-center gap-1">
                            {fast ? (
                              <span className="px-1.5 py-0.5 rounded bg-emerald-50 dark:bg-emerald-950/60 text-emerald-700 dark:text-emerald-300 text-[10px]">
                                单页快源
                              </span>
                            ) : (
                              <span className="px-1.5 py-0.5 rounded bg-amber-50 dark:bg-amber-950/60 text-amber-700 dark:text-amber-300 text-[10px]">
                                {srcMeta?.paginatedChapter ? '章节分页' : '限速'}
                                {srcMeta?.ruleConcurrency ? ` · 限${srcMeta.ruleConcurrency}线程` : ''}
                              </span>
                            )}
                          </div>
                        </div>
                      </td>
                      <td className="py-3 px-4 text-right whitespace-nowrap relative">
                        <div className="inline-flex items-center rounded-lg border border-stone-200 dark:border-zinc-700 overflow-visible bg-white dark:bg-zinc-800">
                          <button
                            type="button"
                            onClick={() => handleDownload(item, defaultFormat)}
                            className="px-2.5 py-1 text-xs font-medium text-indigo-600 dark:text-indigo-400 hover:bg-indigo-50 dark:hover:bg-indigo-950/50 flex items-center gap-1 rounded-l-lg cursor-pointer"
                          >
                            <Download className="w-3.5 h-3.5" />
                            {defaultFormat.toUpperCase()}
                          </button>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation()
                              setOpenMenuIdx(openMenuIdx === globalIdx ? null : globalIdx)
                            }}
                            className="px-1.5 py-1 border-l border-stone-200 dark:border-zinc-700 text-stone-500 hover:bg-stone-100 dark:hover:bg-zinc-700 rounded-r-lg cursor-pointer"
                            title="选择其他格式"
                          >
                            <ChevronDown className="w-3.5 h-3.5" />
                          </button>
                        </div>

                        {openMenuIdx === globalIdx && (
                          <div
                            onClick={(e) => e.stopPropagation()}
                            className="absolute right-4 top-11 z-30 w-28 rounded-xl bg-white dark:bg-zinc-900 border border-stone-200 dark:border-zinc-700 shadow-xl py-1 text-left"
                          >
                            {FORMATS.map((fmt) => (
                              <button
                                key={fmt}
                                type="button"
                                onClick={() => handleDownload(item, fmt)}
                                className="w-full px-3 py-1.5 text-xs hover:bg-indigo-50 dark:hover:bg-indigo-950/50 hover:text-indigo-600 dark:hover:text-indigo-300 flex items-center justify-between"
                              >
                                <span className="font-medium">{fmt.toUpperCase()}</span>
                                {fmt === defaultFormat && <span className="text-[10px] opacity-60">默认</span>}
                              </button>
                            ))}
                          </div>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>

          {totalPages > 1 && (
            <div className="px-5 py-3 border-t border-stone-100 dark:border-zinc-800 flex items-center justify-between text-xs text-stone-500">
              <span>
                第 {page} / {totalPages} 页
              </span>
              <div className="flex items-center gap-1.5">
                <button
                  type="button"
                  disabled={page <= 1}
                  onClick={() => setPage((p) => p - 1)}
                  className="px-3 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 disabled:opacity-40"
                >
                  上一页
                </button>
                <button
                  type="button"
                  disabled={page >= totalPages}
                  onClick={() => setPage((p) => p + 1)}
                  className="px-3 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 disabled:opacity-40"
                >
                  下一页
                </button>
              </div>
            </div>
          )}
        </div>
      ) : (
        !loading && (
          <div className="rounded-2xl border border-dashed border-stone-300 dark:border-zinc-700/80 py-14 text-center text-stone-400 dark:text-zinc-500">
            <BookOpen className="w-9 h-9 mx-auto mb-2.5 opacity-50" />
            <p className="text-sm font-medium text-stone-600 dark:text-zinc-300">
              输入书名或作者开始聚合搜索
            </p>
            <p className="text-xs mt-1">
              当前已激活规则 <span className="font-mono">{config.activeRules}</span>（共 {sources.length} 个书源）
            </p>
          </div>
        )
      )}
    </div>
  )
}
