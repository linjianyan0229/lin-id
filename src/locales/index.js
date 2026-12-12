import { createI18n } from 'vue-i18n'
import { enUS } from './en-US'
import { zhCN } from './zh-CN'
const saved = localStorage.getItem('linyan-locale')
const locale = ['zh-CN', 'en-US'].includes(saved)
  ? saved
  : navigator.language.toLowerCase().startsWith('zh')
    ? 'zh-CN'
    : 'en-US'
export const i18n = createI18n({
  legacy: false,
  locale,
  fallbackLocale: 'zh-CN',
  messages: { 'zh-CN': zhCN, 'en-US': enUS },
})
export function setLocale(value) {
  if (!['zh-CN', 'en-US'].includes(value)) return
  i18n.global.locale.value = value
  localStorage.setItem('linyan-locale', value)
  document.documentElement.lang = value
}
document.documentElement.lang = locale
