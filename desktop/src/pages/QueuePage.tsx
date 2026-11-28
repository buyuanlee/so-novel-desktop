import { useEffect, useState } from 'react'
import {
  Trash2,
  XCircle,
  Pause,
  Play,
  RotateCcw,
  FolderOpen,
  ExternalLink,
  Terminal,
  RefreshCw,
  ChevronDown,
  ChevronUp,
} from 'lucide-react'
import { Api, isTauriEnv } from '../api/client'
import { formatBytes, formatEta } from '../utils/format'
import type { LogsPayload, TaskSnapshot } from '../types'

interface QueuePageProps {
  tasks: TaskSnapshot[]
  onRefreshTasks: () => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

const STAGE_LABEL: Record<string, string> = {
  queued: '排队等待',
  toc: '解析目录',
  downloading: '抓取章节',
  merging: '打包导出',
  paused: '已暂停',
  done: '已完成',
  error: '失败',
  cancelled: '已取消',
}

export function QueuePage({ tasks, onRefreshTasks, onToast }: QueuePageProps) {
  const [showLogs, setShowLogs] = useState(false)
  const [logs, setLogs] = useState<LogsPayload>({ files: [], lines: [] })
  const [selectedLogFile, setSelectedLogFile] = useState('')
  const [loadingLogs, setLoadingLogs] = useState(false)

  const loadLogs = async (file?: string) => {
    setLoadingLogs(true)
    try {
      const res = await Api.getLogs(file || undefined, 250)
      setLogs(res)
      if (!file && res.files.length > 0 && !selectedLogFile) {
        setSelectedLogFile(res.files[0])
      }
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setLoadingLogs(false)
    }
  }

  useEffect(() => {
    if (showLogs) {
      loadLogs(selectedLogFile)
    }
  }, [showLogs, selectedLogFile])

  const handlePause = async (taskId: string) => {
    try {
      await Api.pauseTask(taskId)
      onRefreshTasks()
      onToast('info', '已暂停任务，进度已保存')
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const handleResume = async (taskId: string) => {
    try {
      await Api.resumeTask(taskId)
      onRefreshTasks()
      onToast('info', '已从断点恢复下载')
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const handleCancel = async (taskId: string) => {
    try {
      await Api.cancelTask(taskId)
      onRefreshTasks()
      onToast('info', '已发送取消信号')
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const handleClear = async () => {
    try {
      const res = await Api.clearFinishedTasks()
      onRefreshTasks()
      onToast('info', `已清理 ${res.removed} 条已结束记录`)
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  return (
    <div className="space-y-5">
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs">
        <div className="flex items-center justify-between mb-4">
          <div>
            <h2 className="text-base font-semibold">下载任务队列</h2>
            <p className="text-xs text-stone-500 dark:text-zinc-400 mt-0.5">
              支持多书并发调度，实时显示章节速率、已抓取字节、预估总大小与最终成品体积
            </p>
          </div>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onRefreshTasks}
              className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 flex items-center gap-1.5"
            >
              <RefreshCw className="w-3.5 h-3.5" />
              刷新
            </button>
            <button
              type="button"
              onClick={handleClear}
              className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 flex items-center gap-1.5"
            >
              <Trash2 className="w-3.5 h-3.5" />
              清理已结束
            </button>
          </div>
        </div>

        {tasks.length === 0 ? (
          <div className="py-12 text-center text-sm text-stone-400 dark:text-zinc-500">
            暂无下载任务，请前往「搜书工作台」或「批量下载」添加书籍
          </div>
        ) : (
          <div className="space-y-3">
            {tasks.map((t) => {
              const pct = t.total > 0 ? Math.min(100, Math.round((t.index / t.total) * 100)) : 0
              const isActive = t.status === 'QUEUED' || t.status === 'RUNNING'
              return (
                <div
                  key={t.taskId}
                  className="p-4 rounded-xl bg-stone-50/80 dark:bg-zinc-800/60 border border-stone-200/70 dark:border-zinc-700/70 space-y-2.5"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 min-w-0">
                      <span className="font-semibold text-sm truncate">《{t.bookName}》</span>
                      {t.author && (
                        <span className="text-xs text-stone-500 dark:text-zinc-400">{t.author}</span>
                      )}
                      <span className="px-2 py-0.5 rounded-md bg-stone-200/70 dark:bg-zinc-700 text-[11px] font-medium uppercase">
                        {t.format}
                      </span>
                      {t.effectiveConcurrency > 0 && (
                        <span className="px-2 py-0.5 rounded-md bg-stone-100 dark:bg-zinc-800 text-[11px] text-stone-600 dark:text-zinc-300 border border-stone-200/70 dark:border-zinc-700 tabular-nums">
                          {t.effectiveConcurrency} 并发
                        </span>
                      )}
                      {t.status === 'DONE' && t.outputSizeBytes > 0 && (
                        <span className="px-2 py-0.5 rounded-md bg-emerald-50 dark:bg-emerald-950/60 text-emerald-700 dark:text-emerald-300 text-[11px] font-medium tabular-nums">
                          {formatBytes(t.outputSizeBytes)}
                        </span>
                      )}
                      <span
                        className={`px-2 py-0.5 rounded-full text-[11px] font-medium ${
                          t.status === 'DONE'
                            ? 'bg-emerald-100 dark:bg-emerald-950 text-emerald-700 dark:text-emerald-300'
                            : t.status === 'FAILED'
                              ? 'bg-red-100 dark:bg-red-950 text-red-700 dark:text-red-300'
                              : t.status === 'PAUSED'
                                ? 'bg-amber-100 dark:bg-amber-950 text-amber-700 dark:text-amber-300'
                                : t.status === 'CANCELLED'
                                  ? 'bg-stone-200 dark:bg-zinc-700 text-stone-600 dark:text-zinc-300'
                                  : 'bg-indigo-100 dark:bg-indigo-950 text-indigo-700 dark:text-indigo-300'
                        }`}
                      >
                        {STAGE_LABEL[t.stage] || t.status}
                      </span>
                    </div>

                    <div className="flex items-center gap-2">
                      {isActive && (
                        <>
                          <button
                            type="button"
                            onClick={() => handlePause(t.taskId)}
                            className="px-2.5 py-1 rounded-lg border border-amber-200 dark:border-amber-800 text-amber-700 dark:text-amber-300 text-xs hover:bg-amber-50 dark:hover:bg-amber-950/50 flex items-center gap-1"
                          >
                            <Pause className="w-3.5 h-3.5" />
                            暂停
                          </button>
                          <button
                            type="button"
                            onClick={() => handleCancel(t.taskId)}
                            className="px-2.5 py-1 rounded-lg border border-red-200 dark:border-red-800 text-red-600 dark:text-red-400 text-xs hover:bg-red-50 dark:hover:bg-red-950/50 flex items-center gap-1"
                          >
                            <XCircle className="w-3.5 h-3.5" />
                            取消
                          </button>
                        </>
                      )}
                      {t.status === 'PAUSED' && (
                        <>
                          <button
                            type="button"
                            onClick={() => handleResume(t.taskId)}
                            className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white text-xs flex items-center gap-1"
                          >
                            <Play className="w-3.5 h-3.5" />
                            继续下载
                          </button>
                          <button
                            type="button"
                            onClick={() => handleCancel(t.taskId)}
                            className="px-2.5 py-1 rounded-lg border border-red-200 dark:border-red-800 text-red-600 dark:text-red-400 text-xs hover:bg-red-50 dark:hover:bg-red-950/50 flex items-center gap-1"
                          >
                            <XCircle className="w-3.5 h-3.5" />
                            取消
                          </button>
                        </>
                      )}
                      {(t.status === 'FAILED' || t.status === 'CANCELLED') && (
                        <button
                          type="button"
                          onClick={() => handleResume(t.taskId)}
                          className="px-2.5 py-1 rounded-lg border border-indigo-200 dark:border-indigo-800 text-indigo-700 dark:text-indigo-300 text-xs hover:bg-indigo-50 dark:hover:bg-indigo-950/50 flex items-center gap-1"
                        >
                          <RotateCcw className="w-3.5 h-3.5" />
                          重试下载
                        </button>
                      )}
                      {t.status === 'DONE' && t.outputPath && isTauriEnv() && (
                        <>
                          <button
                            type="button"
                            onClick={() => Api.openFile(t.outputPath!)}
                            className="px-2.5 py-1 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white text-xs flex items-center gap-1"
                          >
                            <ExternalLink className="w-3.5 h-3.5" />
                            打开
                          </button>
                          <button
                            type="button"
                            onClick={() => Api.revealInFinder(t.outputPath!)}
                            className="px-2.5 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs hover:bg-stone-100 dark:hover:bg-zinc-700 flex items-center gap-1"
                          >
                            <FolderOpen className="w-3.5 h-3.5" />
                            Finder
                          </button>
                        </>
                      )}
                    </div>
                  </div>

                  <div className="w-full h-2 rounded-full bg-stone-200 dark:bg-zinc-700 overflow-hidden">
                    <div
                      className={`h-full transition-all duration-200 ${
                        t.status === 'FAILED'
                          ? 'bg-red-500'
                          : t.status === 'DONE'
                            ? 'bg-emerald-500'
                            : 'bg-indigo-600'
                      }`}
                      style={{ width: `${t.status === 'DONE' ? 100 : pct}%` }}
                    />
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-stone-500 dark:text-zinc-400">
                    <span className="truncate">{t.message || t.sourceName}</span>
                    <div className="flex items-center gap-3 tabular-nums shrink-0">
                      {t.status === 'RUNNING' && t.downloadedBytes > 0 && (
                        <span>
                          已下 {formatBytes(t.downloadedBytes)}
                          {t.estimatedTotalBytes > 0 ? ` / 预估 ~${formatBytes(t.estimatedTotalBytes)}` : ''}
                        </span>
                      )}
                      {t.chaptersPerSecond > 0 && (
                        <span>{t.chaptersPerSecond.toFixed(1)} 章/秒</span>
                      )}
                      {t.status === 'RUNNING' && t.etaSeconds > 0 && (
                        <span>剩余 {formatEta(t.etaSeconds)}</span>
                      )}
                      <span>
                        {t.total > 0 ? `${t.index} / ${t.total} (${pct}%)` : t.sourceName}
                      </span>
                    </div>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </div>

      {/* 折叠日志抽屉 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 shadow-xs overflow-hidden">
        <button
          type="button"
          onClick={() => setShowLogs((v) => !v)}
          className="w-full px-5 py-3.5 flex items-center justify-between text-sm font-medium hover:bg-stone-50 dark:hover:bg-zinc-800/50"
        >
          <span className="flex items-center gap-2">
            <Terminal className="w-4 h-4 text-stone-500" />
            运行日志排查
          </span>
          {showLogs ? <ChevronUp className="w-4 h-4" /> : <ChevronDown className="w-4 h-4" />}
        </button>

        {showLogs && (
          <div className="px-5 pb-4 space-y-3 border-t border-stone-100 dark:border-zinc-800 pt-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <select
                value={selectedLogFile}
                onChange={(e) => setSelectedLogFile(e.target.value)}
                className="px-3 py-1.5 rounded-lg bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-xs max-w-md"
              >
                {logs.files.length === 0 ? (
                  <option value="">暂无日志文件</option>
                ) : (
                  logs.files.map((f) => (
                    <option key={f} value={f}>
                      {f}
                    </option>
                  ))
                )}
              </select>
              <button
                type="button"
                disabled={loadingLogs}
                onClick={() => loadLogs(selectedLogFile)}
                className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs flex items-center gap-1"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${loadingLogs ? 'animate-spin' : ''}`} />
                刷新日志
              </button>
            </div>
            <pre className="p-3.5 rounded-xl bg-zinc-950 text-zinc-200 text-xs font-mono leading-relaxed max-h-72 overflow-auto whitespace-pre-wrap">
              {logs.lines.length > 0 ? logs.lines.join('\n') : '当前日志文件暂无输出内容'}
            </pre>
          </div>
        )}
      </div>
    </div>
  )
}
