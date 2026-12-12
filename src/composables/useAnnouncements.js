import { computed, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { http } from '../api/http'

const storageKey = 'linyan-dismissed-announcements'
const cache = new Map()
const dismissed = ref(readDismissals())
const version = (item) => item.id + ':' + item.updatedAt
function readDismissals() {
  try {
    const stored = JSON.parse(localStorage.getItem(storageKey))
    if (Array.isArray(stored)) return stored
  } catch {
    /* Storage may be disabled. */
  }
  return []
}
function dismiss(item) {
  if (!item.dismissible) return
  dismissed.value = [...new Set([...dismissed.value, version(item)])].slice(-200)
  try {
    localStorage.setItem(storageKey, JSON.stringify(dismissed.value))
  } catch {
    /* Session only. */
  }
}
export function invalidateAnnouncements() {
  for (const entry of cache.values()) {
    entry.expires = 0
    entry.controller?.abort()
    entry.items.value = []
    if (entry.active) entry.refresh()
  }
}
function list(placement) {
  if (cache.has(placement)) return cache.get(placement)
  const entry = {
    items: shallowRef([]),
    state: ref('loading'),
    expires: 0,
    active: 0,
    async refresh() {
      if (Date.now() < entry.expires || (entry.controller && !entry.controller.signal.aborted)) return
      const controller = new AbortController()
      entry.controller = controller
      if (entry.state.value === 'failed') entry.state.value = 'loading'
      try {
        const { data } = await http.get('/announcements', {
          params: { placement },
          signal: controller.signal,
        })
        if (!controller.signal.aborted) {
          entry.items.value = data
          entry.state.value = 'ready'
          entry.expires = Date.now() + 15000
        }
      } catch {
        if (!controller.signal.aborted) {
          entry.items.value = []
          entry.state.value = 'failed'
        }
      } finally {
        if (entry.controller === controller) entry.controller = null
      }
    },
  }
  cache.set(placement, entry)
  return entry
}
export function useAnnouncements(placement) {
  const entry = list(placement)
  const now = ref(Date.now())
  function refresh() {
    now.value = Date.now()
    if (!document.hidden) entry.refresh()
  }
  function sync() {
    dismissed.value = readDismissals()
  }
  let timer
  onMounted(() => {
    entry.active++
    refresh()
    timer = setInterval(refresh, 5000)
    document.addEventListener('visibilitychange', refresh)
    window.addEventListener('storage', sync)
  })
  onBeforeUnmount(() => {
    entry.active--
    clearInterval(timer)
    document.removeEventListener('visibilitychange', refresh)
    window.removeEventListener('storage', sync)
  })
  const activeItems = computed(() =>
    entry.items.value.filter((item) => !item.endsAt || Date.parse(item.endsAt) > now.value),
  )
  const visibleItems = computed(() =>
    activeItems.value.filter((item) => !item.dismissible || !dismissed.value.includes(version(item))),
  )
  return { activeItems, visibleItems, dismiss, state: entry.state, refresh }
}
