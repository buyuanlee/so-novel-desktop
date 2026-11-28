import { useState } from 'react'
import { ListPlus, Play, Copy, CheckSquare, Loader2, Upload } from 'lucide-react'
import { Api } from '../api/client'
import type { AppConfig, BatchResolveResult, ExportFormat, SourceInfo } from '../types'

interface BatchPageProps {
  config: AppConfig
  sources: SourceInfo[]
  onTaskQueued: () => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

const FORMATS: ExportFormat[] = ['epub', 'txt', 'pdf', 'html']

export function BatchPage({ config, sources, onTaskQueued, onToast }: BatchPageProps) {
  const searchableSources = sources.filter((s) => !s.disabled)
  const [sourceId, setSourceId] = useState<number>(() => searchableSources[0]?.id ?? 1)
  const [rawText, setRawText] = useState('')
  const [format, setFormat] = useState<ExportFormat>((config.extName as ExportFormat) || 'epub')
  const [resolving, setResolving] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [resolveResult, setResolveResult] = useState<BatchResolveResult | null>(null)
  const [selectedUrls, setSelectedUrls] = useState<Set<string>>(new Set())

  const handleFileImport = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0]
    if (!file) return
    const text = await file.text()
    setRawText(text)
    e.target.value = ''
  }

  const handleResolve = async () => {
    const lines = rawText
      .split(/\r?\n/)
      .map((l) => l.trim())
      .filter((l) => l && l !== '#')
    if (lines.length === 0) {
      onToast('error', '请输入至少一行书名（格式：书名 作者）')
      return
    }
    setResolving(true)
    try {
      const res = await Api.batchResolve(sourceId, lines)
      setResolveResult(res)
      setSelectedUrls(new Set(res.matched.map((m) => m.url)))
      onToast('info', `匹配完成：共 ${res.total} 条，命中 ${res.matched.length} 本`)
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setResolving(false)
    }
  }

  const toggleSelect = (url: string) => {
    const next = new Set(selectedUrls)
    if (next.has(url)) next.delete(url)
    else next.add(url)
    setSelectedUrls(next)
  }

  const handleSubmitQueue = async () => {
    if (!resolveResult) return
    const targets = resolveResult.matched.filter((m) => selectedUrls.has(m.url))
    if (targets.length === 0) {
      onToast('error', '请至少勾选一本已匹配的书籍')
      return
    }
    setSubmitting(true)
    try {
      await Api.submitDownload(
        targets.map((t) => ({
          url: t.url,
          sourceId: t.sourceId,
          sourceName: t.sourceName,
          bookName: t.bookName,
          author: t.author,
          format,
          language: config.language,
        })),
      )
      onTaskQueued()
      onToast('success', `已将 ${targets.length} 本书批量加入下载队列`)
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setSubmitting(false)
    }
  }

  const copyUnmatched = async () => {
    if (!resolveResult?.unmatched.length) return
    await navigator.clipboard.writeText(resolveResult.unmatched.join('\n'))
    onToast('success', '已复制未搜到书单，可切换书源后直接粘贴重试')
  }

  return (
    <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
      {/* 左侧：输入书单 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold flex items-center gap-2">
              <ListPlus className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
              批量书单匹配
            </h2>
            <p className="text-xs text-stone-500 dark:text-zinc-400 mt-0.5">
              每行一组「书名 作者」（空格分隔，也可仅填书名）
            </p>
          </div>
          <label className="px-3 py-1.5 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 cursor-pointer flex items-center gap-1.5">
            <Upload className="w-3.5 h-3.5" />
            导入 TXT
            <input type="file" accept=".txt" className="hidden" onChange={handleFileImport} />
          </label>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              目标书源
            </label>
            <select
              value={sourceId}
              onChange={(e) => setSourceId(Number(e.target.value))}
              className="w-full px-3 py-2 rounded-xl bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-sm"
            >
              {searchableSources.map((s) => (
                <option key={s.id} value={s.id}>
                  #{s.id} {s.name}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              批量导出格式
            </label>
            <select
              value={format}
              onChange={(e) => setFormat(e.target.value as ExportFormat)}
              className="w-full px-3 py-2 rounded-xl bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-sm"
            >
              {FORMATS.map((f) => (
                <option key={f} value={f}>
                  {f.toUpperCase()}
                </option>
              ))}
            </select>
          </div>
        </div>

        <textarea
          rows={11}
          value={rawText}
          onChange={(e) => setRawText(e.target.value)}
          placeholder={'诡秘之主 爱潜水的乌贼\n凡人修仙传 忘语\n剑来 烽火戏诸侯'}
          className="w-full p-3.5 rounded-xl bg-stone-50 dark:bg-zinc-800/80 border border-stone-200 dark:border-zinc-700 text-sm font-mono leading-relaxed focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
        />

        <button
          type="button"
          disabled={resolving}
          onClick={handleResolve}
          className="w-full py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white text-sm font-medium flex items-center justify-center gap-2 cursor-pointer"
        >
          {resolving ? <Loader2 className="w-4 h-4 animate-spin" /> : <Play className="w-4 h-4" />}
          {resolving ? '正在批量检索匹配...' : '开始匹配预检'}
        </button>
      </div>

      {/* 右侧：匹配结果与未命中清单 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs flex flex-col gap-4">
        <div className="flex items-center justify-between">
          <h2 className="text-base font-semibold flex items-center gap-2">
            <CheckSquare className="w-4 h-4 text-emerald-600 dark:text-emerald-400" />
            匹配结果预览
          </h2>
          {resolveResult && resolveResult.matched.length > 0 && (
            <button
              type="button"
              disabled={submitting}
              onClick={handleSubmitQueue}
              className="px-4 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium cursor-pointer"
            >
              加入队列 ({selectedUrls.size})
            </button>
          )}
        </div>

        {!resolveResult ? (
          <div className="flex-1 flex flex-col items-center justify-center text-stone-400 dark:text-zinc-500 py-16 text-sm">
            请先在左侧输入书单并点击「开始匹配预检」
          </div>
        ) : (
          <div className="space-y-4 flex-1 overflow-y-auto max-h-[460px] pr-1">
            {resolveResult.matched.length > 0 && (
              <div className="space-y-2">
                <div className="text-xs font-medium text-emerald-700 dark:text-emerald-400">
                  已命中 {resolveResult.matched.length} 本
                </div>
                {resolveResult.matched.map((item) => (
                  <label
                    key={item.url}
                    className="flex items-start gap-2.5 p-3 rounded-xl bg-stone-50 dark:bg-zinc-800/70 border border-stone-200/70 dark:border-zinc-700/70 cursor-pointer"
                  >
                    <input
                      type="checkbox"
                      checked={selectedUrls.has(item.url)}
                      onChange={() => toggleSelect(item.url)}
                      className="mt-1 accent-indigo-600"
                    />
                    <div className="min-w-0 flex-1">
                      <div className="text-sm font-medium truncate">
                        《{item.bookName}》{' '}
                        <span className="text-stone-500 dark:text-zinc-400 font-normal">
                          {item.author}
                        </span>
                      </div>
                      <div className="text-xs text-stone-400 truncate mt-0.5">{item.url}</div>
                    </div>
                  </label>
                ))}
              </div>
            )}

            {resolveResult.unmatched.length > 0 && (
              <div className="space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-medium text-amber-600 dark:text-amber-400">
                    未搜到 {resolveResult.unmatched.length} 本
                  </span>
                  <button
                    type="button"
                    onClick={copyUnmatched}
                    className="text-xs text-indigo-600 dark:text-indigo-400 hover:underline flex items-center gap-1"
                  >
                    <Copy className="w-3 h-3" />
                    复制未搜到清单
                  </button>
                </div>
                <div className="p-3 rounded-xl bg-amber-50/70 dark:bg-amber-950/25 border border-amber-200/80 dark:border-amber-900/60 text-xs font-mono space-y-1">
                  {resolveResult.unmatched.map((line, i) => (
                    <div key={`${line}-${i}`}>{line}</div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  )
}
