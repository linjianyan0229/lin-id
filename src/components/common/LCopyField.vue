<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Check, CopyDocument } from '@element-plus/icons-vue'
import TaskNotice from './TaskNotice.vue'
const props = defineProps({
  label: { type: String, required: true },
  value: { type: String, default: '' },
  secret: Boolean,
})
const { t } = useI18n()
const copied = ref(false),
  error = ref(''),
  busy = ref(false)
let timer
onBeforeUnmount(() => clearTimeout(timer))
async function copy() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await navigator.clipboard.writeText(props.value)
    copied.value = true
    clearTimeout(timer)
    timer = setTimeout(() => {
      copied.value = false
    }, 2200)
  } catch {
    error.value = 'CLIPBOARD_UNAVAILABLE'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="ly-copy-field" :class="{ 'is-secret': secret }">
    <span class="ly-copy-label">{{ label }}</span>
    <div class="ly-copy-value">
      <code class="ly-mono">{{ value || '—' }}</code>
      <el-button
        :aria-label="t(copied ? 'common.copied' : 'common.copy') + ' ' + label"
        :disabled="busy || !value"
        @click="copy"
      >
        <el-icon aria-hidden="true"><Check v-if="copied" /><CopyDocument v-else /></el-icon>
      </el-button>
    </div>
    <span v-if="copied" class="ly-copy-status" role="status">{{ t('common.copied') }}</span>
    <TaskNotice :error="error" />
  </div>
</template>
<style scoped>
.ly-copy-field {
  position: relative;
  min-width: 0;
}
.ly-copy-label {
  display: block;
  margin-bottom: 6px;
  color: var(--ly-text-muted);
  font-size: 11px;
}
.ly-copy-value {
  display: flex;
  min-width: 0;
  align-items: flex-start;
  gap: 10px;
}
.ly-copy-value code {
  min-width: 0;
  flex: 1;
  overflow-wrap: anywhere;
  font-size: 12px;
  line-height: 1.7;
}
.ly-copy-value .el-button {
  width: 28px;
  height: 28px;
  flex: 0 0 auto;
  padding: 0;
  margin: 0;
}
.ly-copy-status {
  color: var(--ly-success);
  font-size: 11px;
}
.is-secret {
  padding: 16px;
  border: 1px solid var(--ly-accent-border);
  border-radius: var(--ly-radius-md);
  background: var(--ly-bg-brand-panel);
  color: var(--ly-text-on-brand);
}
.is-secret .ly-copy-label {
  color: var(--ly-text-on-brand);
}
</style>
