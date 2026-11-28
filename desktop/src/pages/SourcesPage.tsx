import { useEffect, useMemo, useState } from 'react'
import { Activity, Globe, Search, ShieldAlert, Code2, X, Loader2 } from 'lucide-react'
import { Api } from '../api/client'
import type { RulesSummary, SourceInfo } from '../types'

interface SourcesPageProps {
  sources: SourceInfo[]
  onSourcesUpdated: (next: SourceInfo[]) => void
  onRuleSwitched: () => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

export function SourcesPage({
  sources,
  onSourcesUpdated,
  onRuleSwitched,
  onToast,
}: SourcesPageProps) {
  const [rulesSummary, setRulesSummary] = useState<RulesSummary | null>(null)
  const [checking, setChecking] = useState(false)
  const [switching, setSwitching] = useState(false)
  const [query, setQuery] = useState('')
  const [detailRule, setDetailRule] = useState<Record<string, unknown> | null>(null)

  const loadRules = async () => {
    try {
      const summary = await Api.getRules()
      setRulesSummary(summary)
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  useEffect(() => {
    loadRules()
  }, [])

  const handleCheckAll = async () => {
    setChecking(true)
    try {
      const checked = await Api.checkSources()
      onSourcesUpdated(checked)
      onToast('success', `测速完成：共检测 ${checked.length} 个书源`)
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setChecking(false)
    }
  }

  const handleSwitchRule = async (fileName: string) => {
    setSwitching(true)
    try {
      const res = await Api.switchRules(fileName)
      setRulesSummary({ activeRules: res.activeRules, files: res.files })
      onSourcesUpdated(res.sources)
      onRuleSwitched()
      onToast('success', `已切换激活规则为 ${res.activeRules}`)
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setSwitching(false)
    }
  }

  const openDetail = async (id: number) => {
    try {
      const detail = await Api.getSourceDetail(id)
      setDetailRule(detail)
    } catch (e) {
      onToast('error', (e as Error).message)
    }
  }

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase()
    if (!q) return sources
    return sources.filter(
      (s) =>
        s.name.toLowerCase().includes(q) ||
        s.url.toLowerCase().includes(q) ||
        String(s.id) === q,
    )
  }, [sources, query])

  return (
    <div className="space-y-5">
      {/* 规则集切换栏 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 mb-3">
          <div>
            <h2 className="text-base font-semibold flex items-center gap-2">
              <Globe className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
              书源规则集切换
            </h2>
            <p className="text-xs text-stone-500 dark:text-zinc-400 mt-0.5">
              切换后立即写入 config.ini 并热重载（如 main.json、no-search.json、proxy-required.json）
            </p>
          </div>
          <button
            type="button"
            disabled={checking}
            onClick={handleCheckAll}
            className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white text-xs font-medium flex items-center gap-1.5 cursor-pointer"
          >
            {checking ? (
              <Loader2 className="w-3.5 h-3.5 animate-spin" />
            ) : (
              <Activity className="w-3.5 h-3.5" />
            )}
            {checking ? '正在测速...' : '全部书源测速'}
          </button>
        </div>

        <div className="flex flex-wrap gap-2">
          {rulesSummary?.files.map((f) => (
            <button
              key={f.fileName}
              type="button"
              disabled={switching}
              onClick={() => handleSwitchRule(f.fileName)}
              className={`px-3.5 py-2 rounded-xl border text-xs font-medium transition-colors flex items-center gap-2 cursor-pointer ${
                f.active
                  ? 'bg-indigo-50 dark:bg-indigo-950/60 border-indigo-300 dark:border-indigo-700 text-indigo-700 dark:text-indigo-300'
                  : 'bg-stone-50 dark:bg-zinc-800 border-stone-200 dark:border-zinc-700 text-stone-600 dark:text-zinc-300 hover:border-indigo-300'
              }`}
            >
              <span className="font-mono">{f.fileName}</span>
              <span className="px-1.5 py-0.5 rounded bg-black/5 dark:bg-white/10 text-[11px]">
                {f.count}
              </span>
            </button>
          ))}
        </div>
      </div>

      {/* 书源列表 */}
      <div className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 shadow-xs overflow-hidden">
        <div className="px-5 py-3.5 border-b border-stone-100 dark:border-zinc-800 flex flex-wrap items-center justify-between gap-3">
          <div className="text-sm font-medium">当前激活书源 ({filtered.length})</div>
          <div className="relative">
            <Search className="w-3.5 h-3.5 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="搜索书源名称 / ID / 域名..."
              className="pl-8 pr-3 py-1.5 rounded-lg bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-xs w-60 focus:outline-none focus:ring-2 focus:ring-indigo-500/30"
            />
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="bg-stone-50/80 dark:bg-zinc-800/50 text-left text-xs text-stone-500 dark:text-zinc-400 border-b border-stone-100 dark:border-zinc-800">
                <th className="py-2.5 px-4 font-medium w-14">ID</th>
                <th className="py-2.5 px-4 font-medium">书源名称</th>
                <th className="py-2.5 px-4 font-medium">站点地址</th>
                <th className="py-2.5 px-4 font-medium">状态与延迟</th>
                <th className="py-2.5 px-4 font-medium">备注</th>
                <th className="py-2.5 px-4 font-medium text-right">规则</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-stone-100 dark:divide-zinc-800">
              {filtered.map((s) => (
                <tr key={s.id} className="hover:bg-stone-50/70 dark:hover:bg-zinc-800/40">
                  <td className="py-3 px-4 text-xs text-stone-400 tabular-nums">#{s.id}</td>
                  <td className="py-3 px-4 font-medium">
                    <div className="flex items-center gap-2">
                      <span>{s.name}</span>
                      {s.needProxy && (
                        <span className="px-1.5 py-0.5 rounded bg-amber-100 dark:bg-amber-950 text-amber-700 dark:text-amber-300 text-[10px]">
                          需代理
                        </span>
                      )}
                      {s.disabled && (
                        <span className="px-1.5 py-0.5 rounded bg-stone-200 dark:bg-zinc-700 text-stone-600 dark:text-zinc-300 text-[10px] inline-flex items-center gap-0.5">
                          <ShieldAlert className="w-3 h-3" />
                          已禁用
                        </span>
                      )}
                    </div>
                  </td>
                  <td className="py-3 px-4 text-xs font-mono text-stone-500 dark:text-zinc-400">
                    <a href={s.url} target="_blank" rel="noreferrer" className="hover:underline">
                      {s.url}
                    </a>
                  </td>
                  <td className="py-3 px-4 text-xs whitespace-nowrap">
                    {s.delay === undefined || s.delay === null ? (
                      <span className="text-stone-400">未测速</span>
                    ) : s.delay < 0 ? (
                      <span className="px-2 py-0.5 rounded-full bg-red-100 dark:bg-red-950 text-red-700 dark:text-red-300">
                        不可达
                      </span>
                    ) : (
                      <span
                        className={`px-2 py-0.5 rounded-full tabular-nums ${
                          s.delay < 800
                            ? 'bg-emerald-100 dark:bg-emerald-950 text-emerald-700 dark:text-emerald-300'
                            : 'bg-amber-100 dark:bg-amber-950 text-amber-700 dark:text-amber-300'
                        }`}
                      >
                        {s.delay} ms ({s.code})
                      </span>
                    )}
                  </td>
                  <td className="py-3 px-4 text-xs text-stone-500 dark:text-zinc-400 max-w-xs truncate" title={s.comment}>
                    {s.comment || '—'}
                  </td>
                  <td className="py-3 px-4 text-right">
                    <button
                      type="button"
                      onClick={() => openDetail(s.id)}
                      className="px-2.5 py-1 rounded-lg border border-stone-200 dark:border-zinc-700 text-xs hover:bg-stone-100 dark:hover:bg-zinc-800 inline-flex items-center gap-1"
                    >
                      <Code2 className="w-3.5 h-3.5" />
                      查看
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* 规则 JSON 弹窗 */}
      {detailRule && (
        <div
          className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={() => setDetailRule(null)}
        >
          <div
            className="w-full max-w-2xl rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200 dark:border-zinc-700 shadow-2xl overflow-hidden"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="px-5 py-3.5 border-b border-stone-100 dark:border-zinc-800 flex items-center justify-between">
              <span className="font-semibold text-sm">
                规则详情：{String(detailRule.name || '')} (#{String(detailRule.id || '')})
              </span>
              <button
                type="button"
                onClick={() => setDetailRule(null)}
                className="p-1 rounded-lg hover:bg-stone-100 dark:hover:bg-zinc-800"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <pre className="p-4 text-xs font-mono bg-zinc-950 text-zinc-200 max-h-[70vh] overflow-auto">
              {JSON.stringify(detailRule, null, 2)}
            </pre>
          </div>
        </div>
      )}
    </div>
  )
}
