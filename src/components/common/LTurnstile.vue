<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useTheme } from '../../composables/useTheme'
import { loadTurnstileScript } from './turnstile'
const props = defineProps({
  modelValue: { type: String, default: '' },
  siteKey: { type: String, required: true },
  action: { type: String, required: true },
  themeMode: { type: String, default: 'auto' },
  disabled: Boolean,
})
const emit = defineEmits(['update:modelValue', 'error'])
const { t, locale } = useI18n()
const { resolvedTheme } = useTheme()
const effectiveTheme = computed(() => (props.themeMode === 'auto' ? resolvedTheme.value : props.themeMode))
const language = computed(() => (locale.value === 'zh-CN' ? 'zh-cn' : 'en'))
const container = ref(null)
const loading = ref(false)
const failed = ref(false)
let widgetId,
  mounted = false,
  revision = 0
function remove() {
  if (widgetId !== undefined) window.turnstile?.remove(widgetId)
  widgetId = undefined
}
async function render() {
  const current = ++revision
  remove()
  emit('update:modelValue', '')
  failed.value = false
  if (!mounted || !props.siteKey) return
  loading.value = true
  try {
    const api = await loadTurnstileScript()
    await nextTick()
    if (!mounted || current !== revision) return
    widgetId = api.render(container.value, {
      sitekey: props.siteKey,
      action: props.action,
      theme: effectiveTheme.value,
      language: language.value,
      size: 'flexible',
      'response-field': false,
      callback: (token) => {
        if (current === revision) emit('update:modelValue', token)
      },
      'expired-callback': () => {
        if (current === revision) emit('update:modelValue', '')
      },
      'error-callback': () => {
        if (current !== revision) return
        failed.value = true
        emit('update:modelValue', '')
        emit('error', 'CAPTCHA_FAILED')
      },
    })
  } catch {
    if (mounted && current === revision) {
      failed.value = true
      emit('error', 'CAPTCHA_UNAVAILABLE')
    }
  } finally {
    if (current === revision) loading.value = false
  }
}
function reset() {
  emit('update:modelValue', '')
  if (widgetId !== undefined && !failed.value) window.turnstile?.reset(widgetId)
  else render()
}
onMounted(() => {
  mounted = true
  render()
})
watch([() => props.siteKey, () => props.action, effectiveTheme, language], render)
onBeforeUnmount(() => {
  mounted = false
  revision++
  remove()
})
defineExpose({ reset })
</script>
<template>
  <div class="ly-turnstile-shell" :aria-busy="loading" :aria-label="t('captcha.title')">
    <el-skeleton v-if="loading" animated :rows="1" />
    <div ref="container" :inert="disabled || undefined" />
    <div v-if="failed" class="ly-turnstile-error" role="alert">
      <span>{{ t('captcha.unavailable') }}</span>
      <el-button link :disabled="disabled" @click="render">{{ t('common.retry') }}</el-button>
    </div>
  </div>
</template>
<style scoped>
.ly-turnstile-shell {
  min-width: 0;
  max-width: 100%;
  overflow: hidden;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  padding: 8px;
  background: var(--ly-bg-subtle);
}
.ly-turnstile-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ly-text-secondary);
}
</style>
