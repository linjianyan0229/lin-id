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
  confirmed = ref(false),
  to = ref('')
const { busy, error, success, run } = useTask()
const test = useTask()
watch(
  () => props.value,
  (value) => {
    form.value = { ...value, password: '', clearPassword: false }
    confirmed.value = false
  },
  { immediate: true },
)
const options = computed(() => [
  { value: 'STARTTLS', label: 'STARTTLS' },
  { value: 'SSL_TLS', label: 'SSL/TLS' },
  { value: 'NONE', label: t('settings.none') },
])
async function save() {
  if (busy.value || test.busy.value) return
  if (!confirmed.value) {
    error.value = 'CONFIRMATION_REQUIRED'
    return
  }
  const result = await run(
    () => http.put('/admin/settings/mail', { ...form.value, confirmed: true }),
    'settings.saved',
  )
  if (result) emit('saved', result.data)
}
async function sendTest() {
  if (busy.value) return
  await test.run(
    () => http.post('/admin/settings/mail/test', { ...form.value, to: to.value, useSaved: false }),
    'settings.tested',
  )
}
</script>
<template>
  <LSectionCard :title="t('settings.mail')" :description="t('settings.mailLead')">
    <template #extra
      ><LStatusBadge :tone="value.enabled ? 'jade' : 'slate'">{{
        t('settings.' + value.source)
      }}</LStatusBadge></template
    >
    <form class="ly-settings-form" @submit.prevent="save">
      <div class="ly-setting-switch">
        <label for="settings-mail-enabled">{{ t('settings.enabledMail') }}</label
        ><el-switch
          id="settings-mail-enabled"
          v-model="form.enabled"
          :disabled="busy || test.busy.value"
          :aria-label="t('settings.enabledMail')"
        />
      </div>
      <div class="ly-settings-grid">
        <div class="ly-field">
          <label for="settings-mail-host">{{ t('settings.host') }}</label
          ><el-input
            id="settings-mail-host"
            v-model="form.host"
            :required="form.enabled"
            maxlength="253"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-field">
          <label for="settings-mail-port">{{ t('settings.port') }}</label
          ><el-input-number
            id="settings-mail-port"
            v-model="form.port"
            :min="1"
            :max="65535"
            :precision="0"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-field">
          <label for="settings-mail-encryption">{{ t('settings.encryption') }}</label
          ><LSelect
            id="settings-mail-encryption"
            v-model="form.encryption"
            :options="options"
            :label="t('settings.encryption')"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-setting-switch">
          <label for="settings-mail-auth">{{ t('settings.auth') }}</label
          ><el-switch
            id="settings-mail-auth"
            v-model="form.auth"
            :aria-label="t('settings.auth')"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-field">
          <label for="settings-mail-username">{{ t('settings.username') }}</label
          ><el-input
            id="settings-mail-username"
            v-model="form.username"
            autocomplete="off"
            maxlength="254"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-field">
          <label for="settings-mail-password">{{ t('settings.password') }}</label
          ><el-input
            id="settings-mail-password"
            v-model="form.password"
            type="password"
            show-password
            autocomplete="new-password"
            maxlength="4096"
            :disabled="busy || test.busy.value || form.clearPassword"
          /><small v-if="value.hasPassword">{{ t('settings.secretSaved') }}</small
          ><el-checkbox
            v-if="value.hasPassword"
            v-model="form.clearPassword"
            :disabled="busy || test.busy.value"
            >{{ t('settings.clearPassword') }}</el-checkbox
          >
        </div>
        <div class="ly-field">
          <label for="settings-mail-from">{{ t('settings.from') }}</label
          ><el-input
            id="settings-mail-from"
            v-model="form.from"
            :required="form.enabled"
            maxlength="254"
            :disabled="busy || test.busy.value"
          />
        </div>
        <div class="ly-field">
          <label for="settings-mail-from-name">{{ t('settings.fromName') }}</label
          ><el-input
            id="settings-mail-from-name"
            v-model="form.fromName"
            maxlength="100"
            :disabled="busy || test.busy.value"
          />
        </div>
      </div>
      <el-collapse
        ><el-collapse-item :title="t('settings.senderOverrides')" name="senders"
          ><div class="ly-settings-grid">
            <div v-for="key in ['verifyFrom', 'resetFrom']" :key="key" class="ly-field">
              <label :for="'settings-' + key">{{ t('settings.' + key) }}</label
              ><el-input
                :id="'settings-' + key"
                v-model="form[key]"
                type="email"
                maxlength="254"
                :disabled="busy || test.busy.value"
              /><small>{{ t('settings.fallbackHint') }}</small>
            </div>
          </div></el-collapse-item
        ></el-collapse
      >
      <TaskNotice :error="error" :success="success" />
      <div class="ly-confirm-strip">
        <el-checkbox v-model="confirmed" :disabled="busy || test.busy.value">{{
          t('settings.confirm')
        }}</el-checkbox>
      </div>
      <el-button
        class="primary-button ly-settings-save"
        native-type="submit"
        :loading="busy"
        :disabled="busy || test.busy.value"
        >{{ t('common.save') }}</el-button
      >
    </form>
    <template #footer>
      <form class="ly-settings-test" @submit.prevent="sendTest">
        <div class="ly-field">
          <label for="settings-test-to">{{ t('settings.testTo') }}</label
          ><el-input
            id="settings-test-to"
            v-model="to"
            required
            type="email"
            :disabled="busy || test.busy.value"
          />
        </div>
        <el-button
          class="secondary-button"
          native-type="submit"
          :loading="test.busy.value"
          :disabled="busy || test.busy.value"
          >{{ t('settings.test') }}</el-button
        >
      </form>
      <p class="ly-settings-hint">{{ t('settings.testHint') }}</p>
      <TaskNotice :error="test.error.value" :success="test.success.value" />
    </template>
  </LSectionCard>
</template>
