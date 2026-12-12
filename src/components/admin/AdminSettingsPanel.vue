<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { errorCode, http } from '../../api/http'
import LSectionCard from '../common/LSectionCard.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminRegistrationSettings from './AdminRegistrationSettings.vue'
import AdminMailSettings from './AdminMailSettings.vue'
import AdminTurnstileSettings from './AdminTurnstileSettings.vue'
import './settings.css'
const { t } = useI18n()
const snapshot = ref(null),
  error = ref(''),
  busy = ref(false)
let controller
async function load() {
  controller?.abort()
  controller = new AbortController()
  busy.value = true
  error.value = ''
  try {
    snapshot.value = (await http.get('/admin/settings', { signal: controller.signal })).data
  } catch (cause) {
    if (cause.code !== 'ERR_CANCELED') error.value = errorCode(cause)
  } finally {
    busy.value = false
  }
}
onBeforeUnmount(() => controller?.abort())
load()
</script>
<template>
  <div class="ly-settings-panel">
    <el-skeleton v-if="busy && !snapshot" :rows="8" animated :aria-label="t('common.loading')" />
    <LSectionCard v-else-if="error"
      ><TaskNotice :error="error" /><el-button @click="load">{{ t('common.retry') }}</el-button></LSectionCard
    >
    <template v-else-if="snapshot">
      <AdminRegistrationSettings :value="snapshot.registration" @saved="snapshot.registration = $event" />
      <AdminMailSettings :value="snapshot.mail" @saved="snapshot.mail = $event" />
      <AdminTurnstileSettings :value="snapshot.turnstile" @saved="snapshot.turnstile = $event" />
    </template>
  </div>
</template>
