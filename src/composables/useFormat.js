import { i18n } from '../locales'

function toValidDate(value) {
  if (value === null || value === undefined || value === '') return null
  const date = value instanceof Date ? value : new Date(value)
  return Number.isNaN(date.getTime()) ? null : date
}

export function formatDate(value) {
  const date = toValidDate(value)
  if (!date) return '—'
  return new Intl.DateTimeFormat(i18n.global.locale.value, { dateStyle: 'medium' }).format(date)
}

export function formatDateTime(value) {
  const date = toValidDate(value)
  if (!date) return '—'
  return new Intl.DateTimeFormat(i18n.global.locale.value, {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date)
}

export function shortId(id, len = 8) {
  if (id === null || id === undefined || id === '') return '—'
  const value = String(id)
  const limit = Number.isFinite(len) ? Math.max(0, Math.floor(len)) : 8
  return value.slice(0, limit)
}

export function useFormat() {
  return { formatDate, formatDateTime, shortId }
}
