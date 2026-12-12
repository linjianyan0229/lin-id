<script setup>
import { ref, watch } from 'vue'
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
async function save() {
  if (actionBusy.value) return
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
        <img :src="user.avatar" :alt="t('account.avatar')" />
        <div>
          <strong>{{ nickname || user.nickname }}</strong><span>{{ user.email }}</span>
          <small>{{ t('account.avatarNote') }}</small>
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
            :loading="actionBusy"
            :disabled="actionBusy"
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
.ly-profile-preview img {
  width: 56px;
  height: 56px;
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
.ly-profile-preview span {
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
