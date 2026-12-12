<script setup>
import { useI18n } from 'vue-i18n'
import { CircleCloseFilled, SuccessFilled } from '@element-plus/icons-vue'

defineProps({
  error: { type: String, default: '' },
  success: { type: String, default: '' },
})

const { t } = useI18n()
</script>

<template>
  <transition name="fade-slide" mode="out-in">
    <div
      v-if="error || success"
      :key="error ? 'error' : 'success'"
      class="ly-notice"
      :class="error ? 'is-error' : 'is-success'"
      :role="error ? 'alert' : 'status'"
    >
      <el-icon class="ly-notice-icon" aria-hidden="true">
        <CircleCloseFilled v-if="error" />
        <SuccessFilled v-else />
      </el-icon>
      <span>{{ error ? t('errors.' + error, t('errors.INTERNAL_ERROR')) : t(success) }}</span>
    </div>
  </transition>
</template>

<style scoped>
.ly-notice {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  border: 1px solid;
  border-radius: var(--ly-radius-md);
  margin-block: 14px;
  padding: 12px 14px;
  font-size: 13px;
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.ly-notice-icon {
  flex: 0 0 auto;
  margin-top: 1px;
  font-size: 16px;
}

.is-error {
  border-color: color-mix(in srgb, var(--ly-danger) 28%, transparent);
  background: var(--ly-danger-soft);
  color: var(--ly-danger);
}

.is-success {
  border-color: color-mix(in srgb, var(--ly-success) 28%, transparent);
  background: var(--ly-success-soft);
  color: var(--ly-success);
}
</style>
