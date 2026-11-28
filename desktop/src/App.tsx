import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Search,
  ListPlus,
  DownloadCloud,
  Library,
  Globe,
  Settings,
  Loader2,
  AlertTriangle,
  BookMarked,
} from 'lucide-react'
import { Api, getBaseUrl } from './api/client'
import { ToastContainer, type ToastItem } from './components/Toast'
import { SearchPage } from './pages/SearchPage'
import { BatchPage } from './pages/BatchPage'
import { QueuePage } from './pages/QueuePage'
import { BookshelfPage } from './pages/BookshelfPage'
import { SourcesPage } from './pages/SourcesPage'
import { SettingsPage } from './pages/SettingsPage'
import type { AppConfig, HealthInfo, LocalBookItem, SourceInfo, TaskSnapshot } from './types'

type TabId = 'search' | 'batch' | 'queue' | 'bookshelf' | 'sources' | 'settings'

export default function App() {
  const [tab, setTab] = useState<TabId>('search')
  const [booting, setBooting] = useState(true)
  const [bootError, setBootError] = useState<string | null>(null)
  const [health, setHealth] = useState<HealthInfo | null>(null)
  const [config, setConfig] = useState<AppConfig | null>(null)
  const [sources, setSources] = useState<SourceInfo[]>([])
  const [tasks, setTasks] = useState<TaskSnapshot[]>([])
  const [localBooks, setLocalBooks] = useState<LocalBookItem[]>([])
  const [toasts, setToasts] = useState<ToastItem[]>([])

  const pushToast = useCallback((type: ToastItem['type'], message: string) => {
    const id = Date.now() + Math.floor(Math.random() * 1000)
    setToasts((prev) => [...prev, { id, type, message }])
    setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id))
    }, 4200)
  }, [])

  const refreshBooks = useCallback(async () => {
    try {
      const list = await Api.getLocalBooks()
      setLocalBooks(list)
    } catch {
      // ignore
    }
  }, [])

  const refreshTasks = useCallback(async () => {
    try {
      const list = await Api.getTasks()
      setTasks(list)
    } catch {
      // ignore
    }
  }, [])

  const bootstrap = useCallback(async () => {
    setBooting(true)
    setBootError(null)
    let lastErr: unknown = null

    for (let attempt = 0; attempt < 40; attempt++) {
      try {
        const h = await Api.getHealth()
        const [cfg, srcs, tks, books] = await Promise.all([
          Api.getConfig(),
          Api.getSources(),
          Api.getTasks(),
          Api.getLocalBooks(),
        ])
        setHealth(h)
        setConfig(cfg)
        setSources(srcs)
        setTasks(tks)
        setLocalBooks(books)
        setBooting(false)
        return
      } catch (e) {
        lastErr = e
        await new Promise((r) => setTimeout(r, 350))
      }
    }
    setBootError((lastErr as Error)?.message || '无法连接本地 Java 抓取引擎')
    setBooting(false)
  }, [])

  useEffect(() => {
    bootstrap()
  }, [bootstrap])

  useEffect(() => {
    if (booting || bootError) return
    let es: EventSource | null = null
    let disposed = false

    getBaseUrl().then((base) => {
      if (disposed) return
      es = new EventSource(`${base}/download-progress`)
      es.onmessage = (evt) => {
        try {
          const data = JSON.parse(evt.data)
          if (data.type === 'task-update' && data.task) {
            const updated: TaskSnapshot = data.task
            setTasks((prev) => {
              const exists = prev.some((t) => t.taskId === updated.taskId)
              if (!exists) return [updated, ...prev]
              return prev.map((t) => (t.taskId === updated.taskId ? updated : t))
            })
            if (updated.status === 'DONE') {
              refreshBooks()
              pushToast('success', `《${updated.bookName}》下载完成`)
            } else if (updated.status === 'FAILED') {
              pushToast('error', `《${updated.bookName}》下载失败: ${updated.message}`)
            }
          }
        } catch {
          // ignore malformed SSE event
        }
      }
    })

    return () => {
      disposed = true
      es?.close()
    }
  }, [booting, bootError, refreshBooks, pushToast])

  const activeTaskCount = useMemo(
    () => tasks.filter((t) => t.status === 'QUEUED' || t.status === 'RUNNING').length,
    [tasks],
  )

  if (booting) {
    return (
      <div className="min-h-screen flex flex-col items-center justify-center gap-3 text-stone-600 dark:text-zinc-300">
        <Loader2 className="w-8 h-8 animate-spin text-indigo-600" />
        <p className="text-sm font-medium">正在唤醒 So Novel 核心引擎...</p>
        <p className="text-xs text-stone-400">首次启动需初始化 V8 规则运行时，请稍候</p>
      </div>
    )
  }

  if (bootError || !config) {
    return (
      <div className="min-h-screen flex flex-col items-center justify-center gap-4 px-6 text-center">
        <AlertTriangle className="w-10 h-10 text-amber-500" />
        <div>
          <h1 className="text-base font-semibold">引擎启动未就绪</h1>
          <p className="text-xs text-stone-500 mt-1 max-w-md">{bootError}</p>
        </div>
        <button
          type="button"
          onClick={bootstrap}
          className="px-4 py-2 rounded-xl bg-indigo-600 text-white text-sm font-medium cursor-pointer"
        >
          重试连接
        </button>
      </div>
    )
  }

  const navItems: { id: TabId; label: string; icon: typeof Search; badge?: number }[] = [
    { id: 'search', label: '搜书工作台', icon: Search },
    { id: 'batch', label: '批量下载', icon: ListPlus },
    { id: 'queue', label: '任务队列', icon: DownloadCloud, badge: activeTaskCount || undefined },
    { id: 'bookshelf', label: '本地书库', icon: Library, badge: localBooks.length || undefined },
    { id: 'sources', label: '书源管理', icon: Globe },
    { id: 'settings', label: '系统设置', icon: Settings },
  ]

  return (
    <div className="h-screen flex overflow-hidden">
      {/* 左侧 macOS 侧边栏 */}
      <aside className="w-56 shrink-0 bg-stone-100/90 dark:bg-zinc-900/95 border-r border-stone-200/80 dark:border-zinc-800 flex flex-col">
        <div
          data-tauri-drag-region
          className="px-4 pt-5 pb-4 flex items-center gap-2.5 select-none"
        >
          <div className="w-8 h-8 rounded-xl bg-indigo-600 text-white flex items-center justify-center shadow-xs">
            <BookMarked className="w-4 h-4" />
          </div>
          <div>
            <div className="text-sm font-semibold tracking-tight leading-tight">So Novel</div>
            <div className="text-[11px] text-stone-500 dark:text-zinc-400">
              v{health?.version || config.version || '1.12.1'}
            </div>
          </div>
        </div>

        <nav className="flex-1 px-2.5 space-y-1">
          {navItems.map((item) => {
            const Icon = item.icon
            const active = tab === item.id
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => {
                  setTab(item.id)
                  if (item.id === 'bookshelf') refreshBooks()
                  if (item.id === 'queue') refreshTasks()
                }}
                className={`w-full px-3 py-2 rounded-xl text-sm font-medium flex items-center justify-between transition-colors cursor-pointer ${
                  active
                    ? 'bg-white dark:bg-zinc-800 text-indigo-600 dark:text-indigo-400 shadow-xs'
                    : 'text-stone-600 dark:text-zinc-400 hover:bg-stone-200/60 dark:hover:bg-zinc-800/60'
                }`}
              >
                <span className="flex items-center gap-2.5">
                  <Icon className="w-4 h-4" />
                  {item.label}
                </span>
                {item.badge !== undefined && (
                  <span
                    className={`px-1.5 py-0.5 rounded-full text-[10px] tabular-nums ${
                      active
                        ? 'bg-indigo-100 dark:bg-indigo-950 text-indigo-700 dark:text-indigo-300'
                        : 'bg-stone-200/80 dark:bg-zinc-700 text-stone-600 dark:text-zinc-300'
                    }`}
                  >
                    {item.badge}
                  </span>
                )}
              </button>
            )
          })}
        </nav>

        <div className="p-3 m-2.5 rounded-xl bg-white/70 dark:bg-zinc-800/60 border border-stone-200/70 dark:border-zinc-700/60 text-[11px] text-stone-500 dark:text-zinc-400 space-y-1">
          <div className="flex items-center justify-between">
            <span>规则集</span>
            <span className="font-mono text-stone-700 dark:text-zinc-200 truncate max-w-[100px]">
              {config.activeRules}
            </span>
          </div>
          <div className="flex items-center justify-between">
            <span>代理状态</span>
            <span className={config.proxyEnabled === 1 ? 'text-emerald-600' : ''}>
              {config.proxyEnabled === 1 ? `${config.proxyHost}:${config.proxyPort}` : '直连'}
            </span>
          </div>
        </div>
      </aside>

      {/* 主内容区 */}
      <main className="flex-1 overflow-y-auto p-6">
        <div className="max-w-5xl mx-auto">
          {tab === 'search' && (
            <SearchPage
              config={config}
              sources={sources}
              localBooks={localBooks}
              onTaskQueued={() => {
                refreshTasks()
                setTab('queue')
              }}
              onToast={pushToast}
            />
          )}
          {tab === 'batch' && (
            <BatchPage
              config={config}
              sources={sources}
              onTaskQueued={() => {
                refreshTasks()
                setTab('queue')
              }}
              onToast={pushToast}
            />
          )}
          {tab === 'queue' && (
            <QueuePage tasks={tasks} onRefreshTasks={refreshTasks} onToast={pushToast} />
          )}
          {tab === 'bookshelf' && (
            <BookshelfPage
              books={localBooks}
              downloadPath={config.downloadPath}
              onRefresh={refreshBooks}
              onToast={pushToast}
            />
          )}
          {tab === 'sources' && (
            <SourcesPage
              sources={sources}
              onSourcesUpdated={setSources}
              onRuleSwitched={async () => {
                const cfg = await Api.getConfig()
                setConfig(cfg)
              }}
              onToast={pushToast}
            />
          )}
          {tab === 'settings' && (
            <SettingsPage
              config={config}
              onConfigSaved={(next) => setConfig(next)}
              onToast={pushToast}
            />
          )}
        </div>
      </main>

      <ToastContainer
        toasts={toasts}
        onDismiss={(id) => setToasts((prev) => prev.filter((t) => t.id !== id))}
      />
    </div>
  )
}
