<script setup>
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LSectionCard from '../common/LSectionCard.vue'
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
    form.value = { ...value }
    confirmed.value = false
  },
  { immediate: true },
)
async function save() {
  if (busy.value) return
  if (!confirmed.value) {
    error.value = 'CONFIRMATION_REQUIRED'
    return
  }
  const result = await run(
    () => http.put('/admin/settings/registration', { ...form.value, confirmed: true }),
    'settings.saved',
  )
  if (result) emit('saved', result.data)
}
</script>
<template>
  <LSectionCard :title="t('settings.registration')" :description="t('settings.registrationLead')">
    <form class="ly-settings-form" @submit.prevent="save">
      <div class="ly-setting-switch">
        <label for="settings-registration-open">{{ t('settings.registrationOpen') }}</label
        ><el-switch
          id="settings-registration-open"
          v-model="form.registrationOpen"
          :disabled="busy"
          :aria-label="t('settings.registrationOpen')"
        />
      </div>
      <div class="ly-setting-switch">
        <label for="settings-app-creation">{{ t('settings.allowUserAppCreation') }}</label
        ><el-switch
          id="settings-app-creation"
          v-model="form.allowUserAppCreation"
          :disabled="busy"
          :aria-label="t('settings.allowUserAppCreation')"
        />
      </div>
      <div class="ly-field">
        <label for="settings-app-quota">{{ t('settings.maxAppsPerUser') }}</label
        ><el-input-number
          id="settings-app-quota"
          v-model="form.maxAppsPerUser"
          :min="1"
          :max="100"
          :step="1"
          :precision="0"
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
