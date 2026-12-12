<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { errorCode, http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LAppIcon from '../common/LAppIcon.vue'
import LSelect from '../common/LSelect.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AccountAppCredentials from './AccountAppCredentials.vue'
const props = defineProps({
  modelValue: Boolean,
  application: { type: Object, default: null },
  issuer: { type: String, required: true },
})
const emit = defineEmits(['update:modelValue', 'saved'])
const { t } = useI18n()
const form = ref({}),
  delivered = ref(null),
  selectedFile = ref(null),
  preview = ref(''),
  removeIcon = ref(false)
const uploadWarning = ref(false),
  fileInput = ref(null),
  menuOpen = ref(false)
const { busy, error, run } = useTask()
let objectUrl,
  previousBase = ''
const typeOptions = computed(() => [
  { value: 'CONFIDENTIAL', label: t('admin.confidential'), description: t('admin.confidentialDescription') },
  { value: 'PUBLIC', label: t('admin.public'), description: t('admin.publicDescription') },
])
function clearPreview() {
  if (objectUrl) URL.revokeObjectURL(objectUrl)
  objectUrl = undefined
}
function resetDialog() {
  clearPreview()
  delivered.value = null
  selectedFile.value = null
  preview.value = ''
  error.value = ''
  uploadWarning.value = false
  removeIcon.value = false
  menuOpen.value = false
}
onBeforeUnmount(clearPreview)
function normalized(raw) {
  try {
    const url = new URL(raw)
    if (url.search || url.hash) return ''
    return url.href.replace(/\/+$/, '')
  } catch {
    return ''
  }
}
watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) return
    resetDialog()
    const app = props.application
    form.value = app
      ? { ...app, scopes: [...app.scopes] }
      : {
          name: '',
          homepageUrl: '',
          backendCallbackUrl: '',
          frontendCallbackUrl: '',
          type: 'CONFIDENTIAL',
          scopes: ['openid', 'profile', 'email'],
        }
    preview.value = app?.iconUrl || ''
    previousBase = normalized(form.value.homepageUrl)
  },
  { immediate: true },
)
watch(
  () => form.value.homepageUrl,
  (value) => {
    const base = normalized(value)
    for (const [key, path] of [
      ['backendCallbackUrl', '/api/auth/linyan/callback'],
      ['frontendCallbackUrl', '/auth/callback'],
    ]) {
      if (!form.value[key] || form.value[key] === previousBase + path)
        form.value[key] = base ? base + path : ''
    }
    previousBase = base
  },
)
function choose(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (file.size > 256 * 1024) {
    error.value = 'ICON_TOO_LARGE'
    return
  }
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) {
    error.value = 'ICON_INVALID'
    return
  }
  error.value = ''
  clearPreview()
  selectedFile.value = file
  objectUrl = URL.createObjectURL(file)
  preview.value = objectUrl
  removeIcon.value = false
}
function clearIcon() {
  clearPreview()
  selectedFile.value = null
  preview.value = ''
  removeIcon.value = true
}
async function save() {
  if (busy.value) return
  await run(async () => {
    const result = props.application
      ? await http.put('/account/apps/' + props.application.id, form.value)
      : await http.post('/account/apps', form.value)
    const app = result.data
    if (selectedFile.value) {
      const body = new FormData()
      body.append('file', selectedFile.value)
      try {
        app.iconUrl = (await http.post('/account/apps/' + app.id + '/icon', body)).data.iconUrl
      } catch (cause) {
        uploadWarning.value = true
        error.value = errorCode(cause)
      }
    } else if (removeIcon.value && props.application?.hasIcon) {
      try {
        await http.delete('/account/apps/' + app.id + '/icon')
        app.iconUrl = ''
        app.hasIcon = false
      } catch (cause) {
        uploadWarning.value = true
        error.value = errorCode(cause)
      }
    }
    emit('saved')
    if (!props.application) delivered.value = app
    else if (!uploadWarning.value) emit('update:modelValue', false)
    return app
  })
}
function escape(event) {
  if (menuOpen.value || busy.value) return
  event.preventDefault()
  event.stopPropagation()
  emit('update:modelValue', false)
}
</script>
<template>
  <el-dialog
    :model-value="modelValue"
    class="linyan-dialog ly-account-app-dialog"
    width="min(620px, 94vw)"
    top="6vh"
    :title="t(delivered ? 'apps.credentials' : application ? 'apps.edit' : 'apps.create')"
    :close-on-click-modal="false"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="emit('update:modelValue', $event)"
    @closed="resetDialog"
  >
    <TaskNotice :error="error" />
    <p v-if="uploadWarning" class="ly-app-upload-warning" role="status">{{ t('apps.uploadFailed') }}</p>
    <AccountAppCredentials v-if="delivered" :application="delivered" :issuer="issuer" />
    <form v-else class="ly-app-form" @submit.prevent="save" @keydown.esc.capture="escape">
      <div class="ly-app-icon-editor">
        <LAppIcon :src="preview" :name="form.name" :size="64" />
        <div>
          <strong>{{ t('apps.icon') }}</strong>
          <p>{{ t('apps.iconHint') }}</p>
          <el-button :disabled="busy" @click="fileInput.click()">{{ t('apps.chooseIcon') }}</el-button>
          <el-button v-if="preview" link :disabled="busy" @click="clearIcon">{{
            t('apps.removeIcon')
          }}</el-button>
          <input
            ref="fileInput"
            type="file"
            accept="image/png,image/jpeg,image/webp"
            :aria-label="t('apps.chooseIcon')"
            hidden
            @change="choose"
          />
        </div>
      </div>
      <div class="ly-field">
        <label for="app-name">{{ t('apps.name') }}</label><el-input
          id="app-name"
          v-model="form.name"
          required
          maxlength="100"
          :disabled="busy"
        />
      </div>
      <div class="ly-field">
        <label for="app-homepage">{{ t('apps.homepage') }}</label><el-input
          id="app-homepage"
          v-model="form.homepageUrl"
          type="url"
          required
          maxlength="512"
          placeholder="https://app.example.com"
          :disabled="busy"
        />
      </div>
      <div class="ly-app-callbacks">
        <p>{{ t('apps.callbackHint') }}</p>
        <div v-for="key in ['backendCallbackUrl', 'frontendCallbackUrl']" :key="key" class="ly-field">
          <label :for="'app-' + key">{{
            t(key === 'backendCallbackUrl' ? 'apps.backend' : 'apps.frontend')
          }}</label><el-input
            :id="'app-' + key"
            v-model="form[key]"
            type="url"
            required
            maxlength="512"
            :disabled="busy"
          />
        </div>
      </div>
      <el-collapse
        ><el-collapse-item :title="t('apps.advanced')" name="advanced">
          <div class="ly-field">
            <label for="app-type">{{ t('admin.type') }}</label><LSelect
              id="app-type"
              v-model="form.type"
              :label="t('admin.type')"
              :options="typeOptions"
              :disabled="busy || !!application"
              @visible-change="menuOpen = $event"
            />
          </div>
          <el-checkbox-group v-model="form.scopes" :disabled="busy" :aria-label="t('admin.scopes')"
            ><el-checkbox value="openid" disabled>openid</el-checkbox
            ><el-checkbox value="profile">profile</el-checkbox
            ><el-checkbox value="email">email</el-checkbox></el-checkbox-group
          >
        </el-collapse-item></el-collapse
      >
      <div class="ly-app-dialog-actions">
        <el-button :disabled="busy" @click="emit('update:modelValue', false)">{{
          t('common.cancel')
        }}</el-button><el-button
          class="primary-button"
          native-type="submit"
          :loading="busy"
          :disabled="busy"
          >{{ t(application ? 'common.save' : 'apps.create') }}</el-button
        >
      </div>
    </form>
    <template v-if="delivered" #footer
      ><el-button class="primary-button" @click="emit('update:modelValue', false)">{{
        t('common.done')
      }}</el-button></template
    >
  </el-dialog>
</template>
<style scoped>
:global(.ly-account-app-dialog .el-dialog__body) {
  max-height: min(72vh, 680px);
  overflow-y: auto;
}
.ly-app-form,
.ly-app-callbacks,
.ly-field {
  display: grid;
  min-width: 0;
  gap: 10px;
}
.ly-app-form {
  gap: 20px;
}
.ly-app-callbacks {
  padding: 16px;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  background: var(--ly-bg-subtle);
  gap: 16px;
}
.ly-app-callbacks p,
.ly-app-icon-editor p {
  color: var(--ly-text-muted);
  font-size: 12px;
  margin: 0;
  line-height: 1.6;
}
.ly-app-icon-editor {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.ly-app-icon-editor > div {
  min-width: 0;
}
.ly-app-icon-editor strong {
  font-size: 13px;
}
.ly-app-icon-editor p {
  margin: 5px 0 10px;
}
.ly-app-icon-editor .el-button {
  margin-left: 0;
  margin-right: 8px;
}
.ly-app-dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
.ly-app-dialog-actions .el-button {
  margin: 0;
}
.ly-app-upload-warning {
  padding: 12px;
  border-radius: var(--ly-radius-md);
  background: var(--ly-warning-soft);
  color: var(--ly-warning);
  font-size: 12px;
  line-height: 1.6;
}
.ly-field label {
  font-size: 12px;
  font-weight: 600;
}
</style>
