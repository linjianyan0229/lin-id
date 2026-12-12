<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LSelect from '../common/LSelect.vue'
import TaskNotice from '../common/TaskNotice.vue'
const props = defineProps({ value: { type: Object, required: true } })
const emit = defineEmits(['saved'])
const { t } = useI18n()
const form = ref({}),
  confirmed = ref(false)
const { busy, error, success, run } = useTask()
watch(
  () => props.value,
  (value) => {
    form.value = { ...value, secretKey: '', clearSecretKey: false }
    confirmed.value = false
  },
  { immediate: true },
)
const options = computed(() => [
  { value: 'auto', label: t('settings.auto') },
  { value: 'light', label: t('common.light') },
  { value: 'dark', label: t('common.dark') },
])
const scenes = [
  ['protectRegister', 'register'],
  ['protectLogin', 'login'],
  ['protectForgotPassword', 'forgotPassword'],
  ['protectResendVerification', 'resendVerification'],
]
async function save() {
  if (busy.value) return
  if (!confirmed.value) {
    error.value = 'CONFIRMATION_REQUIRED'
    return
  }
  const result = await run(
    () => http.put('/admin/settings/turnstile', { ...form.value, confirmed: true }),
    'settings.saved',
  )
  if (result) emit('saved', result.data)
}
</script>
<template>
  <LSectionCard :title="t('settings.turnstile')" :description="t('settings.turnstileLead')">
    <template #extra
      ><LStatusBadge :tone="value.enabled ? 'jade' : 'slate'">{{
        t(value.enabled ? 'apps.enabled' : 'apps.disabled')
      }}</LStatusBadge></template
    >
    <form class="ly-settings-form" @submit.prevent="save">
      <div class="ly-setting-switch">
        <label for="settings-turnstile-enabled">{{ t('settings.enabledTurnstile') }}</label
        ><el-switch
          id="settings-turnstile-enabled"
          v-model="form.enabled"
          :disabled="busy"
          :aria-label="t('settings.enabledTurnstile')"
        />
      </div>
      <div class="ly-settings-grid">
        <div class="ly-field">
          <label for="settings-site-key">{{ t('settings.siteKey') }}</label
          ><el-input
            id="settings-site-key"
            v-model="form.siteKey"
            :required="form.enabled"
            class="ly-mono"
            maxlength="256"
            :disabled="busy"
          />
        </div>
        <div class="ly-field">
          <label for="settings-secret-key">{{ t('settings.secretKey') }}</label
          ><el-input
            id="settings-secret-key"
            v-model="form.secretKey"
            type="password"
            show-password
            autocomplete="new-password"
            maxlength="4096"
            :disabled="busy || form.clearSecretKey"
          /><small v-if="value.hasSecretKey">{{ t('settings.secretSaved') }}</small
          ><el-checkbox v-if="value.hasSecretKey" v-model="form.clearSecretKey" :disabled="busy">{{
            t('settings.clearSecretKey')
          }}</el-checkbox>
        </div>
      </div>
      <fieldset class="ly-settings-scenes">
        <legend>{{ t('settings.scenes') }}</legend>
        <el-checkbox v-for="[key, label] in scenes" :key="key" v-model="form[key]" :disabled="busy">{{
          t('settings.' + label)
        }}</el-checkbox>
      </fieldset>
      <div class="ly-field">
        <label for="settings-turnstile-theme">{{ t('settings.theme') }}</label
        ><LSelect
          id="settings-turnstile-theme"
          v-model="form.theme"
          :options="options"
          :label="t('settings.theme')"
          :disabled="busy"
        />
      </div>
      <TaskNotice :error="error" :success="success" />
      <div class="ly-confirm-strip">
        <el-checkbox v-model="confirmed" :disabled="busy">{{ t('settings.confirm') }}</el-checkbox>
      </div>
      <el-button
        class="primary-button ly-settings-save"
        native-type="submit"
        :loading="busy"
        :disabled="busy"
        >{{ t('common.save') }}</el-button
      >
    </form>
  </LSectionCard>
</template>
