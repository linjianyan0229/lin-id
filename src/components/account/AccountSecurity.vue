<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Lock } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import { usePasswordRules } from '../../composables/usePasswordRules'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LPasswordRules from '../common/LPasswordRules.vue'
import TaskNotice from '../common/TaskNotice.vue'

const { t } = useI18n()
const currentPassword = ref('')
const password = ref('')
const confirm = ref('')
const { valid, withinBytes } = usePasswordRules(password)
const { busy: actionBusy, error, success, run } = useTask()
async function changePassword() {
  if (actionBusy.value) return
  success.value = ''
  if (!valid.value) {
    error.value = 'VALIDATION_ERROR'
    return
  }
  if (password.value !== confirm.value) {
    error.value = 'PASSWORD_MISMATCH'
    return
  }
  await run(async () => {
    await http.post('/account/password', { currentPassword: currentPassword.value, password: password.value })
    currentPassword.value = ''
    password.value = ''
    confirm.value = ''
  }, 'account.passwordChanged')
}
</script>

<template>
  <div>
    <LPageHeader
      :eyebrow="t('brand')"
      :title="t('account.security')"
      :description="t('account.securityLead')"
    />
    <LSectionCard class="ly-account-form-card">
      <div class="ly-security-policy">
        <el-icon aria-hidden="true"><Lock /></el-icon>
        <p>{{ t('account.passwordPolicy') }}</p>
      </div>
      <TaskNotice :error="error" :success="success" />
      <form class="ly-account-form" :aria-busy="actionBusy" @submit.prevent="changePassword">
        <div class="ly-account-field">
          <label for="account-current-password">{{ t('common.currentPassword') }}</label>
          <el-input
            id="account-current-password"
            v-model="currentPassword"
            type="password"
            show-password
            required
            autocomplete="current-password"
            :disabled="actionBusy"
            ><template #prefix
              ><el-icon aria-hidden="true"><Lock /></el-icon></template
          ></el-input>
        </div>
        <div class="ly-account-field">
          <label for="account-new-password">{{ t('common.newPassword') }}</label>
          <el-input
            id="account-new-password"
            v-model="password"
            type="password"
            show-password
            required
            minlength="12"
            maxlength="72"
            autocomplete="new-password"
            aria-describedby="account-password-rules"
            :aria-invalid="!withinBytes ? 'true' : undefined"
            :disabled="actionBusy"
            ><template #prefix
              ><el-icon aria-hidden="true"><Lock /></el-icon></template
          ></el-input>
          <LPasswordRules id="account-password-rules" :password="password" />
        </div>
        <div class="ly-account-field">
          <label for="account-confirm-password">{{ t('common.confirmPassword') }}</label>
          <el-input
            id="account-confirm-password"
            v-model="confirm"
            type="password"
            show-password
            required
            minlength="12"
            maxlength="72"
            autocomplete="new-password"
            :disabled="actionBusy"
            ><template #prefix
              ><el-icon aria-hidden="true"><Lock /></el-icon></template
          ></el-input>
        </div>
        <div class="ly-account-form-actions">
          <el-button
            native-type="submit"
            class="primary-button ly-account-primary"
            :loading="actionBusy"
            :disabled="actionBusy"
            >{{ t('account.changePassword') }}</el-button
          >
        </div>
      </form>
    </LSectionCard>
  </div>
</template>

<style scoped>
.ly-security-policy {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  border: 1px solid var(--ly-accent-border);
  border-radius: var(--ly-radius-md);
  margin-bottom: 24px;
  padding: 14px;
  background: var(--ly-accent-soft);
  color: var(--ly-text-secondary);
}
.ly-security-policy .el-icon {
  flex: 0 0 auto;
  margin-top: 3px;
  color: var(--ly-accent);
  font-size: 17px;
}
.ly-security-policy p {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
}
</style>
