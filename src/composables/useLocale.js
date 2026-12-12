import { computed } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import en from 'element-plus/es/locale/lang/en'
import dayjs from 'dayjs'
import 'dayjs/locale/zh-cn'
import 'dayjs/locale/en'
import { i18n, setLocale } from '../locales'

const locale = i18n.global.locale

export function useLocale() {
  const elementLocale = computed(() => (locale.value === 'zh-CN' ? zhCn : en))
  return { locale, elementLocale, changeLocale: setLocale }
}

export function syncLocale(titleKey = 'brand') {
  const value = locale.value
  dayjs.locale(value === 'zh-CN' ? 'zh-cn' : 'en')
  if (typeof document === 'undefined') return
  document.documentElement.lang = value
  document.title = `${i18n.global.t(titleKey)} · ${i18n.global.t('brand')}`
}
