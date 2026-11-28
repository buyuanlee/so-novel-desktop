import { useMemo, useState } from 'react'
import {
  Library,
  RefreshCw,
  FolderOpen,
  ExternalLink,
  Trash2,
  Search,
} from 'lucide-react'
import { Api, getBaseUrl, isTauriEnv } from '../api/client'
import type { LocalBookItem } from '../types'

interface BookshelfPageProps {
  books: LocalBookItem[]
  downloadPath: string
  onRefresh: () => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

function formatSize(bytes: number): string {
  if (!bytes) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  const i = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)))
  return `${(bytes / 1024 ** i).toFixed(i === 0 ? 0 : 2)} ${units[i]}`
}

function formatDate(ts: number): string {
  return new Date(ts).toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function BookshelfPage({ books, downloadPath, onRefresh, onToast }: BookshelfPageProps) {
  const [query, setQuery] = useState('')
  const [extFilter, setExtFilter] = useState<string>('all')
  const [confirmDelete, setConfirmDelete] = useState<string | null>(null)

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase()
    return books.filter((b) => {
      const ext = (b.ext || b.name.split('.').pop() || '').toLowerCase()
      if (extFilter !== 'all' && ext !== extFilter) return false
      if (q && !b.name.toLowerCase().includes(q)) return false
      return true
    })
  }, [books, query, extFilter])

  const handleDelete = async (name: string) => {
    try {
      await Api.deleteLocalBook(name)
      setConfirmDelete(null)
      onRefresh()
      onToast('success', `已删除 ${name}`)
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const handleDownloadBrowser = async (name: string) => {
    const base = await getBaseUrl()
    window.open(`${base}/book-download?filename=${encodeURIComponent(name)}`, '_blank')
  }

  return (
    <div className="space-y-4">
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div>
            <h2 className="text-base font-semibold flex items-center gap-2">
              <Library className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
              本地书库 ({books.length})
            </h2>
            <p className="text-xs text-stone-500 dark:text-zinc-400 mt-0.5 font-mono truncate max-w-xl">
              {downloadPath}
            </p>
          </div>
          <div className="flex items-center gap-2">
            {isTauriEnv() && (
              <button
                type="button"
                onClick={() => Api.openFile(downloadPath)}
                className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 flex items-center gap-1.5"
              >
                <FolderOpen className="w-3.5 h-3.5" />
                打开导出目录
              </button>
            )}
            <button
              type="button"
              onClick={onRefresh}
              className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 flex items-center gap-1.5"
            >
              <RefreshCw className="w-3.5 h-3.5" />
              刷新
            </button>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 mb-4">
          <div className="flex items-center gap-1.5">
            {['all', 'epub', 'txt', 'pdf', 'zip'].map((ext) => (
              <button
                key={ext}
                type="button"
                onClick={() => setExtFilter(ext)}
                className={`px-3 py-1 rounded-lg text-xs font-medium transition-colors ${
                  extFilter === ext
                    ? 'bg-indigo-600 text-white'
                    : 'bg-stone-100 dark:bg-zinc-800 text-stone-600 dark:text-zinc-300 hover:bg-stone-200/70'
                }`}
              >
                {ext === 'all' ? '全部' : ext.toUpperCase()}
              </button>
            ))}
          </div>
          <div className="relative">
            <Search className="w-3.5 h-3.5 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="筛选书名..."
              className="pl-8 pr-3 py-1.5 rounded-lg bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-xs w-56 focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
            />
          </div>
        </div>

        {filtered.length === 0 ? (
          <div className="py-12 text-center text-sm text-stone-400 dark:text-zinc-500">
            下载目录中暂无匹配的电子书文件
          </div>
        ) : (
          <div className="overflow-x-auto rounded-xl border border-stone-200/70 dark:border-zinc-800">
            <table className="w-full text-sm">
              <thead>
                <tr className="bg-stone-50 dark:bg-zinc-800/60 text-left text-xs text-stone-500 dark:text-zinc-400 border-b border-stone-100 dark:border-zinc-800">
                  <th className="py-2.5 px-4 font-medium">文件名</th>
                  <th className="py-2.5 px-4 font-medium">格式</th>
                  <th className="py-2.5 px-4 font-medium">大小</th>
                  <th className="py-2.5 px-4 font-medium">修改时间</th>
                  <th className="py-2.5 px-4 font-medium text-right">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-stone-100 dark:divide-zinc-800">
                {filtered.map((item) => {
                  const ext = (item.ext || item.name.split('.').pop() || '').toUpperCase()
                  return (
                    <tr key={item.name} className="hover:bg-stone-50/70 dark:hover:bg-zinc-800/40">
                      <td className="py-3 px-4 font-medium">{item.name}</td>
                      <td className="py-3 px-4">
                        <span className="px-2 py-0.5 rounded bg-stone-100 dark:bg-zinc-800 text-xs font-mono">
                          {ext}
                        </span>
                      </td>
                      <td className="py-3 px-4 text-xs text-stone-500 tabular-nums">
                        {formatSize(item.size)}
                      </td>
                      <td className="py-3 px-4 text-xs text-stone-500 tabular-nums">
                        {formatDate(item.timestamp)}
                      </td>
                      <td className="py-3 px-4 text-right whitespace-nowrap">
                        <div className="inline-flex items-center gap-1.5">
                          {isTauriEnv() && item.path ? (
                            <>
                              <button
                                type="button"
                                onClick={() => Api.openFile(item.path!)}
                                className="px-2.5 py-1 rounded-lg bg-indigo-50 dark:bg-indigo-950/60 text-indigo-600 dark:text-indigo-300 text-xs font-medium hover:bg-indigo-100 flex items-center gap-1"
                              >
                                <ExternalLink className="w-3.5 h-3.5" />
                                打开
                              </button>
                              <button
                                type="button"
                                onClick={() => Api.revealInFinder(item.path!)}
                                className="px-2.5 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs hover:bg-stone-100 dark:hover:bg-zinc-800 flex items-center gap-1"
                              >
                                <FolderOpen className="w-3.5 h-3.5" />
                                Finder
                              </button>
                            </>
                          ) : (
                            <button
                              type="button"
                              onClick={() => handleDownloadBrowser(item.name)}
                              className="px-2.5 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs"
                            >
                              下载
                            </button>
                          )}

                          {confirmDelete === item.name ? (
                            <button
                              type="button"
                              onClick={() => handleDelete(item.name)}
                              className="px-2.5 py-1 rounded-lg bg-red-600 text-white text-xs font-medium"
                            >
                              确认删除
                            </button>
                          ) : (
                            <button
                              type="button"
                              onClick={() => setConfirmDelete(item.name)}
                              className="p-1.5 rounded-lg border border-red-200 dark:border-red-900/60 text-red-500 hover:bg-red-50 dark:hover:bg-red-950/40"
                              title="删除"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  )
}
