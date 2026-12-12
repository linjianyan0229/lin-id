<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Check, CopyDocument, Key, Lock, Plus } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LSelect from '../common/LSelect.vue'
import TaskNotice from '../common/TaskNotice.vue'

const props = defineProps({
  modelValue: Boolean,
  application: { type: Object, default: null },
  secret: { type: String, default: '' },
})
const emit = defineEmits(['update:modelValue', 'saved'])
const { t } = useI18n()
const form = ref({ id: '', name: '', type: 'CONFIDENTIAL', redirectUris: '', scopes: 'openid profile email' })
const confirmed = ref(false)
const copied = ref(false)
const copyError = ref('')
const copyBusy = ref(false)
const typeMenuOpen = ref(false)
const { busy, error, success, run } = useTask()
const typeOptions = computed(() => [
  { value: 'CONFIDENTIAL', label: t('admin.confidential'), description: t('admin.confidentialDescription') },
  { value: 'PUBLIC', label: t('admin.public'), description: t('admin.publicDescription') },
])

watch(
  [() => props.modelValue, () => props.application],
  ([visible, application]) => {
    error.value = ''
    success.value = ''
    copyError.value = ''
    copied.value = false
    typeMenuOpen.value = false
    if (!visible) return
    form.value = application
      ? {
          id: application.id,
          name: application.name,
          type: application.type,
          redirectUris: application.redirectUris.join('\n'),
          scopes: [...application.scopes].join(' '),
        }
      : {
          id: '',
          name: '',
          type: 'CONFIDENTIAL',
          redirectUris: 'http://127.0.0.1:3001/callback',
          scopes: 'openid profile email',
        }
    confirmed.value = false
    copied.value = false
  },
  { immediate: true },
)

async function save() {
  if (busy.value || props.secret) return
  success.value = ''
  if (!confirmed.value) {
    error.value = 'CONFIRMATION_REQUIRED'
    success.value = ''
    return
  }
  const payload = {
    id: form.value.id.trim(),
    name: form.value.name.trim(),
    type: form.value.type,
    redirectUris: form.value.redirectUris
      .split(/\r?\n/)
      .map((value) => value.trim())
      .filter(Boolean),
    scopes: form.value.scopes.split(/\s+/).filter(Boolean),
    confirmed: true,
  }
  if (
    !payload.name ||
    !payload.redirectUris.length ||
    !payload.scopes.includes('openid') ||
    payload.scopes.some((scope) => !['openid', 'profile', 'email'].includes(scope)) ||
    (!props.application && !/^[a-zA-Z0-9_-]{3,80}$/.test(payload.id))
  ) {
    error.value = 'APPLICATION_INVALID'
    return
  }
  const created = !props.application
  const result = await run(() =>
    props.application
      ? http.put('/admin/applications/' + encodeURIComponent(props.application.id), payload)
      : http.post('/admin/applications', payload),
  )
  if (!result) {
    if (error.value === 'VALIDATION_ERROR') error.value = 'APPLICATION_INVALID'
    return
  }
  emit('saved', result.data, created)
  if (!result.data.secret) emit('update:modelValue', false)
}

async function copySecret() {
  if (!props.secret || copyBusy.value) return
  copyBusy.value = true
  copyError.value = ''
  try {
    await navigator.clipboard.writeText(props.secret)
    copied.value = true
  } catch {
    copyError.value = 'CLIPBOARD_COPY_FAILED'
  } finally {
    copyBusy.value = false
  }
}

function closeOnEscape(event) {
  if (typeMenuOpen.value || busy.value) return
  event.preventDefault()
  event.stopPropagation()
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    class="linyan-dialog"
    :title="t(application ? 'admin.edit' : 'admin.create')"
    width="min(560px, 94vw)"
    :close-on-click-modal="false"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <TaskNotice :error="error || copyError" :success="copied ? 'admin.secretCopied' : success" />
    <form class="ly-admin-dialog-form" @submit.prevent="save" @keydown.esc.capture="closeOnEscape">
      <fieldset class="ly-admin-dialog-fields" :disabled="busy || !!secret">
        <label v-if="!application" for="admin-client-id"
          >{{ t('admin.clientId') }}
          <el-input
            id="admin-client-id"
            v-model="form.id"
            required
            maxlength="80"
            :placeholder="t('admin.clientIdHint')"
            autocomplete="off"
          />
        </label>
        <label for="admin-client-name"
          >{{ t('admin.app') }}
          <el-input
            id="admin-client-name"
            v-model="form.name"
            required
            maxlength="100"
            autocomplete="organization-title"
          />
        </label>
        <label for="admin-client-type"
          >{{ t('admin.type') }}
          <LSelect
            id="admin-client-type"
            v-model="form.type"
            :disabled="Boolean(application) || busy || !!secret"
            :label="t('admin.type')"
            :options="typeOptions"
            @visible-change="typeMenuOpen = $event"
          />
        </label>
        <p v-if="application" class="ly-admin-field-hint">{{ t('admin.typeImmutable') }}</p>
        <label for="admin-redirect-uris"
          >{{ t('admin.callback') }}
          <el-input
            id="admin-redirect-uris"
            v-model="form.redirectUris"
            type="textarea"
            :rows="3"
            required
            spellcheck="false"
          />
        </label>
        <div class="ly-admin-field">
          <label for="admin-scopes">{{ t('admin.scopes') }}</label>
          <el-input id="admin-scopes" v-model="form.scopes" required spellcheck="false" />
          <p>{{ t('admin.scopesHint') }}</p>
          <el-button
            class="ly-admin-standard-scopes"
            link
            :disabled="busy || !!secret"
            @click="form.scopes = 'openid profile email'"
            >{{ t('admin.standardScopes') }}</el-button
          >
        </div>
        <div class="ly-confirm-strip">
          <el-checkbox v-model="confirmed" :disabled="busy || !!secret">{{ t('admin.confirm') }}</el-checkbox>
        </div>
      </fieldset>
      <section v-if="secret" class="ly-secret-box" :aria-label="t('admin.secretWarning')">
        <div class="ly-secret-heading">
          <el-icon aria-hidden="true"><Key /></el-icon><strong>{{ t('admin.secretWarning') }}</strong>
        </div>
        <p>{{ t('admin.secretOnce') }}</p>
        <code>{{ secret }}</code>
        <el-button class="secondary-button" :disabled="copyBusy" :loading="copyBusy" @click="copySecret">
          <el-icon aria-hidden="true"><Check v-if="copied" /><CopyDocument v-else /></el-icon
          >{{ t(copied ? 'admin.copied' : 'admin.copy') }}
        </el-button>
      </section>
      <div class="ly-admin-dialog-actions">
        <el-button class="secondary-button" :disabled="busy" @click="emit('update:modelValue', false)">{{
          t(secret ? 'common.done' : 'common.cancel')
        }}</el-button>
        <el-button
          v-if="!secret"
          native-type="submit"
          class="primary-button"
          :loading="busy"
          :disabled="busy"
        >
          <el-icon aria-hidden="true"><Lock v-if="application" /><Plus v-else /></el-icon
          >{{ t('common.save') }}
        </el-button>
      </div>
    </form>
  </el-dialog>
</template>
