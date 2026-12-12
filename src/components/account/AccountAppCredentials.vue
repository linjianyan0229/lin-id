<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import LCopyField from '../common/LCopyField.vue'
import TaskNotice from '../common/TaskNotice.vue'
const props = defineProps({
  application: { type: Object, required: true },
  issuer: { type: String, required: true },
})
const { t } = useI18n()
const copied = ref(false),
  copyError = ref('')
const snippet = computed(() =>
  [
    'LINYAN_ISSUER=' + props.issuer,
    'LINYAN_CLIENT_ID=' + props.application.id,
    ...(props.application.secret ? ['LINYAN_CLIENT_SECRET=' + props.application.secret] : []),
    'LINYAN_BACKEND_CALLBACK=' + props.application.backendCallbackUrl,
    'LINYAN_FRONTEND_CALLBACK=' + props.application.frontendCallbackUrl,
  ].join('\n'),
)
async function copyEnv() {
  copyError.value = ''
  try {
    await navigator.clipboard.writeText(snippet.value)
    copied.value = true
  } catch {
    copyError.value = 'CLIPBOARD_UNAVAILABLE'
  }
}
</script>
<template>
  <section class="ly-app-credentials" :aria-label="t('apps.credentials')">
    <p v-if="application.secret" class="ly-app-secret-notice">{{ t('apps.secretOnce') }}</p>
    <p v-else class="muted">{{ t('apps.publicHint') }}</p>
    <LCopyField :label="t('apps.clientId')" :value="application.id" />
    <LCopyField
      v-if="application.secret"
      secret
      :label="t('apps.clientSecret')"
      :value="application.secret"
    />
    <LCopyField :label="t('apps.backend')" :value="application.backendCallbackUrl" />
    <LCopyField :label="t('apps.frontend')" :value="application.frontendCallbackUrl" />
    <el-button class="secondary-button" @click="copyEnv">{{
      t(copied ? 'common.copied' : 'apps.copyEnv')
    }}</el-button>
    <TaskNotice :error="copyError" />
  </section>
</template>
<style scoped>
.ly-app-credentials {
  display: grid;
  min-width: 0;
  gap: 18px;
}
.ly-app-secret-notice {
  margin: 0;
  border: 1px solid color-mix(in srgb, var(--ly-warning) 25%, transparent);
  padding: 12px 14px;
  border-radius: var(--ly-radius-md);
  background: var(--ly-warning-soft);
  color: var(--ly-warning);
  font-size: 12px;
  line-height: 1.6;
}
.ly-app-credentials > .el-button {
  justify-self: start;
  margin: 0;
  max-width: 100%;
}
</style>
