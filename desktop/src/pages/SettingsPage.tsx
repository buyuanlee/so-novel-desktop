import { useEffect, useState } from 'react'
import { FolderOpen, Save, RotateCcw, Shield, Sliders, Download, Globe } from 'lucide-react'
import { Api, isTauriEnv } from '../api/client'
import type { AppConfig } from '../types'

interface SettingsPageProps {
  config: AppConfig
  onConfigSaved: (next: AppConfig) => void
  onToast: (type: 'success' | 'error' | 'info', msg: string) => void
}

export function SettingsPage({ config, onConfigSaved, onToast }: SettingsPageProps) {
  const [form, setForm] = useState<AppConfig>(config)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    setForm(config)
  }, [config])

  const updateField = <K extends keyof AppConfig>(key: K, value: AppConfig[K]) => {
    setForm((prev) => ({ ...prev, [key]: value }))
  }

  const handleBrowseDir = async () => {
    const picked = await Api.pickDirectory(form.downloadPath)
    if (picked) {
      updateField('downloadPath', picked)
    }
  }

  const handleSave = async () => {
    setSaving(true)
    try {
      const saved = await Api.saveConfig(form)
      onConfigSaved(saved)
      onToast('success', '配置已保存至 config.ini 并实时生效')
    } catch (e) {
      onToast('error', (e as Error).message)
    } finally {
      setSaving(false)
    }
  }

  const inputCls =
    'w-full px-3 py-2 rounded-xl bg-stone-50 dark:bg-zinc-800 border border-stone-200 dark:border-zinc-700 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500/30'

  return (
    <div className="space-y-5 max-w-4xl">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-base font-semibold">系统配置中心</h2>
          <p className="text-xs text-stone-500 dark:text-zinc-400 mt-0.5">
            修改将直接写入持久化配置文件，代理、下载目录与规则集支持即时热生效
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setForm(config)}
            className="px-3.5 py-2 rounded-xl border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-100 dark:hover:bg-zinc-800 flex items-center gap-1.5"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            重置修改
          </button>
          <button
            type="button"
            disabled={saving}
            onClick={handleSave}
            className="px-4 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white text-xs font-medium flex items-center gap-1.5 cursor-pointer"
          >
            <Save className="w-3.5 h-3.5" />
            {saving ? '保存中...' : '保存配置'}
          </button>
        </div>
      </div>

      {/* 下载设置 */}
      <section className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs space-y-4">
        <h3 className="text-sm font-semibold flex items-center gap-2">
          <Download className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
          导出与存储
        </h3>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="md:col-span-2">
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              下载保存目录
            </label>
            <div className="flex gap-2">
              <input
                type="text"
                value={form.downloadPath || ''}
                onChange={(e) => updateField('downloadPath', e.target.value)}
                className={`${inputCls} font-mono`}
              />
              {isTauriEnv() && (
                <button
                  type="button"
                  onClick={handleBrowseDir}
                  className="px-3.5 py-2 rounded-xl border border-stone-200 dark:border-zinc-700 text-xs font-medium hover:bg-stone-50 dark:hover:bg-zinc-800 shrink-0 flex items-center gap-1.5"
                >
                  <FolderOpen className="w-3.5 h-3.5" />
                  选择目录
                </button>
              )}
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              默认导出格式
            </label>
            <select
              value={form.extName || 'epub'}
              onChange={(e) => updateField('extName', e.target.value)}
              className={inputCls}
            >
              <option value="epub">EPUB（含封面与目录，推荐）</option>
              <option value="txt">TXT 纯文本</option>
              <option value="pdf">PDF 排版文档</option>
              <option value="html">HTML 网页合集（ZIP）</option>
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              TXT 文本编码
            </label>
            <select
              value={form.txtEncoding || 'UTF-8'}
              onChange={(e) => updateField('txtEncoding', e.target.value)}
              className={inputCls}
            >
              <option value="UTF-8">UTF-8（默认推荐）</option>
              <option value="GBK">GBK（兼容老旧电子书设备）</option>
              <option value="GB18030">GB18030</option>
            </select>
          </div>

          <label className="flex items-center gap-2.5 text-sm cursor-pointer">
            <input
              type="checkbox"
              checked={form.preserveChapterCache === 1}
              onChange={(e) => updateField('preserveChapterCache', e.target.checked ? 1 : 0)}
              className="accent-indigo-600"
            />
            <span>下载合并后保留原始章节缓存目录</span>
          </label>
        </div>
      </section>

      {/* 书源与简繁 */}
      <section className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs space-y-4">
        <h3 className="text-sm font-semibold flex items-center gap-2">
          <Globe className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
          书源检索与简繁转换
        </h3>
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              书籍正文简繁转换
            </label>
            <select
              value={form.language || ''}
              onChange={(e) => updateField('language', e.target.value)}
              className={inputCls}
            >
              <option value="">自动（跟随系统）</option>
              <option value="zh-CN">简体中文 (zh-CN)</option>
              <option value="zh-TW">繁体中文·台湾 (zh-TW)</option>
              <option value="zh-Hant">繁体中文 (zh-Hant)</option>
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              单源搜索条数上限 (-1 不限)
            </label>
            <input
              type="number"
              value={form.searchLimit ?? 30}
              onChange={(e) => updateField('searchLimit', Number(e.target.value))}
              className={inputCls}
            />
          </div>

          <div className="flex items-end pb-2">
            <label className="flex items-center gap-2.5 text-sm cursor-pointer">
              <input
                type="checkbox"
                checked={form.searchFilter === 1}
                onChange={(e) => updateField('searchFilter', e.target.checked ? 1 : 0)}
                className="accent-indigo-600"
              />
              <span>自动过滤低相似度结果</span>
            </label>
          </div>
        </div>
      </section>

      {/* 并发与重试 */}
      <section className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs space-y-4">
        <h3 className="text-sm font-semibold flex items-center gap-2">
          <Sliders className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
          爬虫并发与重试策略
        </h3>
        <div className="grid grid-cols-2 md:grid-cols-3 gap-4">
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              并发上限 (-1 自动 / 1~100)
            </label>
            <input
              type="number"
              value={form.concurrency ?? -1}
              onChange={(e) => updateField('concurrency', Number(e.target.value))}
              className={inputCls}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              最小请求间隔 (ms)
            </label>
            <input
              type="number"
              value={form.minInterval ?? 200}
              onChange={(e) => updateField('minInterval', Number(e.target.value))}
              className={inputCls}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              最大请求间隔 (ms)
            </label>
            <input
              type="number"
              value={form.maxInterval ?? 400}
              onChange={(e) => updateField('maxInterval', Number(e.target.value))}
              className={inputCls}
            />
          </div>

          <div className="flex items-end pb-2">
            <label className="flex items-center gap-2.5 text-sm cursor-pointer">
              <input
                type="checkbox"
                checked={form.enableRetry === 1}
                onChange={(e) => updateField('enableRetry', e.target.checked ? 1 : 0)}
                className="accent-indigo-600"
              />
              <span>启用失败章节自动重试</span>
            </label>
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              最大重试次数
            </label>
            <input
              type="number"
              value={form.maxRetries ?? 3}
              onChange={(e) => updateField('maxRetries', Number(e.target.value))}
              className={inputCls}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              重试间隔范围 (ms)
            </label>
            <div className="flex items-center gap-2">
              <input
                type="number"
                value={form.retryMinInterval ?? 2000}
                onChange={(e) => updateField('retryMinInterval', Number(e.target.value))}
                className={inputCls}
              />
              <span className="text-stone-400">-</span>
              <input
                type="number"
                value={form.retryMaxInterval ?? 4000}
                onChange={(e) => updateField('retryMaxInterval', Number(e.target.value))}
                className={inputCls}
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              同时下载书籍数 (1~4)
            </label>
            <input
              type="number"
              min={1}
              max={4}
              value={form.maxConcurrentBooks ?? 2}
              onChange={(e) => updateField('maxConcurrentBooks', Number(e.target.value))}
              className={inputCls}
            />
          </div>

          <div className="md:col-span-2 flex items-end pb-2">
            <label className="flex items-center gap-2.5 text-sm cursor-pointer">
              <input
                type="checkbox"
                checked={form.overrideRuleCrawl === 1}
                onChange={(e) => updateField('overrideRuleCrawl', e.target.checked ? 1 : 0)}
                className="accent-indigo-600"
              />
              <span>全局覆盖书源自带低并发限速（使用上方自定义并发与间隔）</span>
            </label>
          </div>
        </div>
      </section>

      {/* 代理、Cloudflare 与 Cookie */}
      <section className="rounded-2xl bg-white dark:bg-zinc-900 border border-stone-200/80 dark:border-zinc-800 p-5 shadow-xs space-y-4">
        <h3 className="text-sm font-semibold flex items-center gap-2">
          <Shield className="w-4 h-4 text-indigo-600 dark:text-indigo-400" />
          代理、反爬与封面凭证
        </h3>
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div className="flex items-end pb-2">
            <label className="flex items-center gap-2.5 text-sm cursor-pointer">
              <input
                type="checkbox"
                checked={form.proxyEnabled === 1}
                onChange={(e) => updateField('proxyEnabled', e.target.checked ? 1 : 0)}
                className="accent-indigo-600"
              />
              <span>启用 HTTP 代理</span>
            </label>
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              代理主机 (Host)
            </label>
            <input
              type="text"
              value={form.proxyHost || ''}
              onChange={(e) => updateField('proxyHost', e.target.value)}
              placeholder="127.0.0.1"
              className={`${inputCls} font-mono`}
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              代理端口 (Port)
            </label>
            <input
              type="number"
              value={form.proxyPort ?? 7890}
              onChange={(e) => updateField('proxyPort', Number(e.target.value))}
              className={`${inputCls} font-mono`}
            />
          </div>

          <div className="md:col-span-3">
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              Cloudflare 绕过服务地址 (cf-bypass)
            </label>
            <input
              type="text"
              value={form.cfBypass || ''}
              onChange={(e) => updateField('cfBypass', e.target.value)}
              placeholder="例如 http://127.0.0.1:8000（留空则不启用）"
              className={`${inputCls} font-mono`}
            />
          </div>

          <div className="md:col-span-3">
            <label className="block text-xs font-medium text-stone-500 dark:text-zinc-400 mb-1">
              起点 Cookie（用于拉取最新高清封面，如 w_tsfp=...）
            </label>
            <input
              type="text"
              value={form.qidianCookie || ''}
              onChange={(e) => updateField('qidianCookie', e.target.value)}
              placeholder="w_tsfp=..."
              className={`${inputCls} font-mono`}
            />
          </div>
        </div>
      </section>
    </div>
  )
}
