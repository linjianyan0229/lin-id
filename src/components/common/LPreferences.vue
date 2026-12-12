<script setup>
// Shared locale/theme controls; compact reduces trigger padding without changing accessible names.
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { ChatDotRound, Monitor, Moon, Sunny } from '@element-plus/icons-vue'
import { useLocale } from '../../composables/useLocale'
import { useTheme } from '../../composables/useTheme'
import LDropdown from './LDropdown.vue'

defineProps({ compact: Boolean })

const { t } = useI18n()
const { locale, changeLocale } = useLocale()
const { mode, setTheme } = useTheme()
const themeIcon = computed(() => ({ light: Sunny, dark: Moon, system: Monitor })[mode.value])
const themeOptions = computed(() =>
  ['light', 'dark', 'system'].map((value) => ({ value, label: t('common.' + value) })),
)
const localeOptions = computed(() => [
  { value: 'zh-CN', label: t('common.chinese') },
  { value: 'en-US', label: t('common.english') },
])
</script>

<template>
  <div class="ly-preferences">
    <LDropdown
      :label="t('common.language')"
      :value="locale"
      :options="localeOptions"
      :compact="compact"
      @change="changeLocale"
    >
      <template #icon
        ><el-icon aria-hidden="true"><ChatDotRound /></el-icon
      ></template>
    </LDropdown>
    <LDropdown
      :label="t('common.theme')"
      :value="mode"
      :options="themeOptions"
      :compact="compact"
      @change="setTheme"
    >
      <template #icon
        ><el-icon aria-hidden="true"><component :is="themeIcon" /></el-icon
      ></template>
    </LDropdown>
  </div>
</template>
