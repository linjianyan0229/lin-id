<script setup>
import { prepareAvatar } from './avatar'
import { confirmAction } from '../common/ConfirmAction'
import { onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Check, User } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { useAuth } from '../../stores/auth'
import { useTask } from '../../composables/useTask'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import TaskNotice from '../common/TaskNotice.vue'

const props = defineProps({ user: { type: Object, required: true } })
const { t } = useI18n()
const auth = useAuth()
const nickname = ref(props.user.nickname)
const { busy: actionBusy, error, success, run } = useTask()
watch(
  () => props.user.nickname,
  (value) => {
    nickname.value = value
  },
)
const picker = ref(null)
const preview = ref('')
const preparing = ref(false)
let file,
  disposed = false
function clearPreview() {
  if (preview.value) URL.revokeObjectURL(preview.value)
  file = null
  preview.value = ''
  error.value = success.value = ''
}
onBeforeUnmount(() => {
  disposed = true
  clearPreview()
})
async function choose(event) {
  const selected = event.target.files[0]
  if (!selected) return
  event.target.value = ''
  clearPreview()
  preparing.value = true
  try {
    const prepared = await prepareAvatar(selected)
    if (disposed) return
    file = prepared
    preview.value = URL.createObjectURL(file)
  } catch (e) {
    error.value = e.message === 'AVATAR_TOO_LARGE' ? e.message : 'AVATAR_INVALID'
  } finally {
    preparing.value = false
  }
}
async function upload() {
  if (!file) return
  const data = new FormData()
  data.append('file', file)
  await run(async () => {
    auth.user = (await http.post('/account/avatar', data)).data
    clearPreview()
  }, 'avatar.saved')
}
async function reset() {
  const action = t('avatar.reset')
  if (!(await confirmAction(t('avatar.confirmReset'), { title: action, confirmText: action }))) return
  await run(async () => {
    auth.user = (await http.delete('/account/avatar')).data
  }, 'avatar.restored')
}
async function save() {
  if (actionBusy.value || preview.value || preparing.value) return
  if (!nickname.value.trim()) {
    error.value = 'VALIDATION_ERROR'
    success.value = ''
    return
  }
  await run(async () => {
    auth.user = (
      await http.patch('/account/profile', {
        nickname: nickname.value,
        locale: document.documentElement.lang,
      })
    ).data
  }, 'account.profileSaved')
}
</script>

<template>
  <div>
    <LPageHeader
      :eyebrow="t('brand')"
      :title="t('account.profile')"
      :description="t('account.profileLead')"
    />
    <LSectionCard class="ly-account-form-card">
      <div class="ly-profile-preview">
        <img :src="preview || user.avatar" :alt="t(preview ? 'avatar.preview' : 'account.avatar')" />
        <div>
          <strong>{{ nickname || user.nickname }}</strong><span>{{ user.email }}</span>
          <small>{{ t('avatar.hint') }}</small>
          <input ref="picker" hidden type="file" accept="image/png,image/jpeg,image/webp" @change="choose" />
          <div class="ly-avatar-actions">
            <template v-if="preview">
              <el-button type="primary" :loading="actionBusy" @click="upload">{{
                t('avatar.confirm')
              }}</el-button>
              <el-button :disabled="actionBusy" @click="clearPreview">{{ t('common.cancel') }}</el-button>
            </template>
            <template v-else>
              <el-button :disabled="actionBusy" :loading="preparing" @click="picker.click()">{{
                t('avatar.upload')
              }}</el-button>
              <el-button v-if="user.hasCustomAvatar" :disabled="actionBusy || preparing" @click="reset">{{
                t('avatar.reset')
              }}</el-button>
            </template>
          </div>
        </div>
      </div>
      <TaskNotice :error="error" :success="success" />
      <form class="ly-account-form" :aria-busy="actionBusy" @submit.prevent="save">
        <div class="ly-account-field">
          <div class="ly-account-field-heading">
            <label for="account-nickname">{{ t('common.nickname') }}</label><span
              class="ly-mono"
              aria-hidden="true"
              >{{ nickname.length }} / 80</span
            >
          </div>
          <el-input
            id="account-nickname"
            v-model="nickname"
            maxlength="80"
            required
            autocomplete="nickname"
            :disabled="actionBusy"
          >
            <template #prefix
              ><el-icon aria-hidden="true"><User /></el-icon
            ></template>
          </el-input>
        </div>
        <div class="ly-account-field">
          <span class="ly-profile-email-label">{{ t('common.email') }}</span>
          <p class="ly-profile-email">{{ user.email }}</p>
          <p class="ly-account-field-hint">{{ t('account.readOnlyEmail') }}</p>
        </div>
        <div class="ly-account-form-actions">
          <el-button
            native-type="submit"
            class="primary-button ly-account-primary"
            :disabled="actionBusy || preparing || !!preview"
            >{{ t('account.saveProfile') }}<el-icon v-if="!actionBusy" aria-hidden="true"><Check /></el-icon
          ></el-button>
        </div>
      </form>
    </LSectionCard>
  </div>
</template>

<style scoped>
.ly-profile-preview {
  display: flex;
  align-items: center;
  gap: 14px;
  border-bottom: 1px solid var(--ly-border-subtle);
  margin-bottom: 24px;
  padding-bottom: 24px;
}
.ly-avatar-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 5px;
}
.ly-avatar-actions .el-button {
  margin: 0;
}
.ly-profile-preview img {
  width: 72px;
  height: 72px;
  object-fit: cover;
  background: var(--ly-bg-subtle);
  flex: 0 0 auto;
  border-radius: var(--ly-radius-lg);
}
.ly-profile-preview > div {
  display: grid;
  min-width: 0;
  gap: 7px;
  overflow-wrap: anywhere;
}
.ly-profile-preview strong {
  font-size: 17px;
}
.ly-profile-preview > div > span {
  color: var(--ly-text-secondary);
  font-size: 12px;
}
.ly-profile-preview small {
  color: var(--ly-text-muted);
  font-size: 11px;
  line-height: 1.5;
}
.ly-profile-email-label {
  color: var(--ly-text-secondary);
  font-size: 13px;
  font-weight: 600;
}
.ly-profile-email {
  margin: 0;
  font-size: 13px;
  overflow-wrap: anywhere;
}
</style>
