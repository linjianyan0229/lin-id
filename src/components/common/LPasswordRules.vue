<script setup>
import { useI18n } from 'vue-i18n'
import { Check, CircleClose, Lock } from '@element-plus/icons-vue'
import { usePasswordRules } from '../../composables/usePasswordRules'

const props = defineProps({ password: { type: String, default: '' } })
const { t } = useI18n()
const { chars, bytes, enoughChars, withinBytes, progress } = usePasswordRules(() => props.password)
</script>

<template>
  <div class="ly-password-rules" :class="{ 'is-over-limit': !withinBytes }">
    <p>{{ t('auth.passwordRules') }}</p>
    <el-progress
      :percentage="progress"
      :show-text="false"
      :stroke-width="3"
      :aria-label="t('auth.passwordRules')"
    />
    <div class="ly-password-rule" :class="{ 'is-met': enoughChars }">
      <el-icon aria-hidden="true"><Check v-if="enoughChars" /><Lock v-else /></el-icon>
      <span>{{ t('auth.charsProgress', { count: chars }) }}</span>
    </div>
    <div class="ly-password-rule" :class="{ 'is-met': chars > 0 && withinBytes, 'is-invalid': !withinBytes }">
      <el-icon aria-hidden="true"
        ><CircleClose v-if="!withinBytes" /><Check v-else-if="chars > 0" /><Lock v-else
      /></el-icon>
      <span>{{ t('auth.bytesProgress', { count: bytes }) }}</span>
    </div>
  </div>
</template>

<style scoped>
.ly-password-rules {
  display: grid;
  gap: 7px;
  padding-top: 3px;
  color: var(--ly-text-muted);
  font-size: 11px;
}
.ly-password-rules p {
  margin: 0;
}
.ly-password-rules :deep(.el-progress) {
  margin: 2px 0 3px;
}
.ly-password-rules :deep(.el-progress-bar__outer) {
  background: var(--ly-bg-subtle);
}
.ly-password-rules.is-over-limit :deep(.el-progress-bar__inner) {
  background: var(--ly-danger);
}
.ly-password-rule {
  display: flex;
  align-items: center;
  gap: 6px;
  font-variant-numeric: tabular-nums;
}
.ly-password-rule .el-icon {
  flex: 0 0 auto;
}
.ly-password-rule.is-met {
  color: var(--ly-success);
}
.ly-password-rule.is-invalid {
  color: var(--ly-danger);
}
</style>
