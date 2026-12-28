import { useI18n } from 'vue-i18n'
import { useAuth } from '../../stores/auth'

export const categories = ['RPG', 'SLG', 'ACTION', 'CASUAL', 'CARD', 'SANDBOX', 'OTHER']
export function validMediaUrl(value) {
  if (value.length > 2048 || !/^https:\/\/[^/?#@]+(?:[/?]|$)/i.test(value) || /[\s\\#]/.test(value))
    return false
  try {
    const url = new URL(value)
    return !!url.hostname && !url.username && !url.password && url.port !== '0'
  } catch {
    return false
  }
}

export function useGame() {
  const { t, locale } = useI18n()
  const auth = useAuth()
  const name = (game) => (locale.value === 'zh-CN' ? game.nameZh : game.nameEn)
  const summary = (game) => (locale.value === 'zh-CN' ? game.summaryZh : game.summaryEn)
  const play = (game) =>
    auth.user ? '/play/' + game.slug : { path: '/login', query: { next: '/games/' + game.slug } }
  function stats(binding) {
    const n = new Intl.NumberFormat(locale.value)
    const seconds = binding.totalPlaySeconds
    return (
      t('games.plays', { count: n.format(binding.launchCount) }) +
      ' · ' +
      t('games.time', { m: n.format(Math.floor(seconds / 60)), s: n.format(seconds % 60) })
    )
  }
  return { name, summary, play, stats }
}
