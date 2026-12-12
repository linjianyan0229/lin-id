import { computed, ref } from 'vue'

const THEME_MODES = ['light', 'dark', 'system']
const THEME_COLOR = { light: '#F7F6F2', dark: '#0B0E14' }

function readSavedMode() {
  if (typeof window === 'undefined') return 'system'
  try {
    const saved = window.localStorage.getItem('linyan-theme')
    return THEME_MODES.includes(saved) ? saved : 'system'
  } catch {
    return 'system'
  }
}

function readSystemPreference() {
  if (typeof window === 'undefined') return false
  try {
    return window.matchMedia('(prefers-color-scheme: dark)').matches
  } catch {
    return false
  }
}

const mode = ref(readSavedMode())
const systemPrefersDark = ref(readSystemPreference())
const resolvedTheme = computed(() => {
  if (mode.value === 'system') return systemPrefersDark.value ? 'dark' : 'light'
  return mode.value
})
let mediaQuery
let mediaListener

function applyTheme() {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  root.classList.toggle('dark', resolvedTheme.value === 'dark')
  root.dataset.theme = mode.value
  document
    .querySelector('meta[name="theme-color"]')
    ?.setAttribute('content', THEME_COLOR[resolvedTheme.value])
}

function setTheme(nextMode) {
  if (!THEME_MODES.includes(nextMode)) return false
  mode.value = nextMode
  try {
    window.localStorage.setItem('linyan-theme', nextMode)
  } catch {
    // The in-memory choice still applies when storage is unavailable.
  }
  applyTheme()
  if (typeof window !== 'undefined') window.dispatchEvent(new Event('theme-change'))
  return true
}

function startThemeSync() {
  if (typeof window === 'undefined') return
  try {
    mediaQuery ||= window.matchMedia('(prefers-color-scheme: dark)')
    systemPrefersDark.value = mediaQuery.matches
    if (!mediaListener) {
      mediaListener = (event) => {
        systemPrefersDark.value = event.matches
        if (mode.value === 'system') {
          applyTheme()
          window.dispatchEvent(new Event('theme-change'))
        }
      }
      if (mediaQuery.addEventListener) mediaQuery.addEventListener('change', mediaListener)
      else mediaQuery.addListener(mediaListener)
    }
  } catch {
    systemPrefersDark.value = false
  }
  applyTheme()
}

function stopThemeSync() {
  if (!mediaQuery || !mediaListener) return
  if (mediaQuery.removeEventListener) mediaQuery.removeEventListener('change', mediaListener)
  else mediaQuery.removeListener(mediaListener)
  mediaListener = undefined
}

export function useTheme() {
  return { mode, resolvedTheme, setTheme, startThemeSync, stopThemeSync }
}
