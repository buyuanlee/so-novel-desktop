import type { ExportFormat } from '../types'

export function formatBytes(bytes?: number | null): string {
  if (!bytes || bytes <= 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB']
  const i = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)))
  return `${(bytes / 1024 ** i).toFixed(i === 0 ? 0 : 2)} ${units[i]}`
}

export function formatEta(seconds?: number | null): string {
  if (seconds === undefined || seconds === null || seconds < 0) return '--:--'
  if (seconds < 60) return `${seconds}s`
  const mins = Math.floor(seconds / 60)
  const secs = seconds % 60
  if (mins < 60) {
    return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`
  }
  const hrs = Math.floor(mins / 60)
  return `${hrs}h ${String(mins % 60).padStart(2, '0')}m`
}

export function estimateBytesFromWordCount(
  wordCount?: string,
  format: ExportFormat = 'epub',
): number | null {
  if (!wordCount) return null
  const numMatch = wordCount.match(/([\d.]+)\s*(万|千|w|k)?/i)
  if (!numMatch) return null
  let chars = Number.parseFloat(numMatch[1])
  if (Number.isNaN(chars) || chars <= 0) return null
  const unit = (numMatch[2] || '').toLowerCase()
  if (unit === '万' || unit === 'w') chars *= 10_000
  else if (unit === '千' || unit === 'k') chars *= 1_000

  const factor = format === 'epub' ? 1.35 : format === 'html' ? 1.45 : format === 'pdf' ? 4.0 : 3.0
  return Math.round(chars * factor)
}
