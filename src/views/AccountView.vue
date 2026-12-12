<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Message } from '@element-plus/icons-vue'
import { errorCode, http } from '../api/http'
import { useAuth } from '../stores/auth'
import { useTask } from '../composables/useTask'
import LPageHeader from '../components/common/LPageHeader.vue'
import LSectionCard from '../components/common/LSectionCard.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
import AccountOverview from '../components/account/AccountOverview.vue'
import AccountProfile from '../components/account/AccountProfile.vue'
import AccountSecurity from '../components/account/AccountSecurity.vue'
import AccountSessions from '../components/account/AccountSessions.vue'
import AccountGrants from '../components/account/AccountGrants.vue'
import AccountAudit from '../components/account/AccountAudit.vue'
import AccountApps from '../components/account/AccountApps.vue'
import LTurnstile from '../components/common/LTurnstile.vue'
import '../components/account/account.css'

const route = useRoute()
const auth = useAuth()
const { t } = useI18n()
const section = computed(() => String(route.params.section || 'overview'))
const sections = ['overview', 'profile', 'security', 'sessions', 'grants', 'audit', 'apps']
const title = computed(() =>
  t(sections.includes(section.value) ? 'account.' + section.value : 'page.notFound'),
)
const initialLoading = ref(true)
const loadError = ref('')
const rows = ref([])
const apps = ref(null)
const authConfig = ref(null)
const resendCaptchaToken = ref('')
const resendCaptcha = ref(null)
const resendRequiresCaptcha = computed(
  () => authConfig.value?.turnstile?.enabled && authConfig.value.turnstile.actions?.resendVerification,
)
const { busy: resendBusy, error: resendError, success: resendSuccess, run: runResend } = useTask()
let reads

async function load() {
  reads?.abort()
  const controller = new AbortController()
  reads = controller
  const current = section.value
  initialLoading.value = true
  loadError.value = ''
  rows.value = []
  try {
    const [user, data, config] = await Promise.all([
      http.get('/auth/me', { signal: controller.signal }),
      ['sessions', 'grants', 'audit', 'apps'].includes(current)
        ? http.get('/account/' + current, { signal: controller.signal })
        : Promise.resolve({ data: [] }),
      http.get('/auth/config', { signal: controller.signal }).catch(() => ({ data: null })),
    ])
    if (controller.signal.aborted) return
    auth.user = user.data
    authConfig.value = config.data
    if (current === 'apps') apps.value = data.data
    else rows.value = data.data
  } catch (error) {
    if (!controller.signal.aborted) loadError.value = errorCode(error)
  } finally {
    if (reads === controller) initialLoading.value = false
  }
}

watch(section, load, { immediate: true })
async function refreshApps() {
  try {
    apps.value = (await http.get('/account/apps')).data
  } catch (error) {
    loadError.value = errorCode(error)
  }
}
onBeforeUnmount(() => reads?.abort())
function removeSession(id) {
  rows.value = rows.value.filter((item) => item.id !== id)
}
function removeOtherSessions() {
  rows.value = rows.value.filter((item) => item.current)
}
function removeGrant(id) {
  rows.value = rows.value.filter((item) => item.client_id !== id)
}
async function resend() {
  if (!auth.user || resendBusy.value) return
  if (resendRequiresCaptcha.value && !resendCaptchaToken.value) {
    resendError.value = 'CAPTCHA_REQUIRED'
    return
  }
  await runResend(
    () =>
      http.post('/auth/resend-verification', {
        email: auth.user.email,
        ...(resendCaptchaToken.value ? { turnstileToken: resendCaptchaToken.value } : {}),
      }),
    'auth.resendSent',
  )
  if (resendRequiresCaptcha.value) {
    resendCaptchaToken.value = ''
    resendCaptcha.value?.reset()
  }
}
</script>

<template>
  <section class="ly-account-content">
    <aside
      v-if="auth.user && !auth.user.verified"
      class="ly-verify-banner"
      :aria-label="t('common.verificationPending')"
    >
      <el-icon aria-hidden="true"><Message /></el-icon>
      <div>
        <strong>{{ t('common.verificationPending') }}</strong>
        <p>{{ auth.user.email }}</p>
      </div>
      <el-button :loading="resendBusy" :disabled="resendBusy" @click="resend">{{
        t('account.verifiedCta')
      }}</el-button>
      <LTurnstile
        v-if="resendRequiresCaptcha"
        ref="resendCaptcha"
        v-model="resendCaptchaToken"
        :site-key="authConfig.turnstile.siteKey"
        action="resend_verification"
        :theme-mode="authConfig.turnstile.theme"
        :disabled="resendBusy"
      />
    </aside>
    <TaskNotice :error="resendError" :success="resendSuccess" />
    <template v-if="initialLoading || loadError">
      <LPageHeader :eyebrow="t('brand')" :title="title" />
      <LSectionCard
        v-if="initialLoading"
        class="ly-account-loading"
        role="status"
        :aria-label="t('common.loading')"
        :aria-busy="true"
      >
        <el-skeleton :rows="5" animated />
      </LSectionCard>
      <LSectionCard v-else>
        <TaskNotice :error="loadError" />
        <el-button class="secondary-button ly-account-secondary" @click="load">{{
          t('common.retry')
        }}</el-button>
      </LSectionCard>
    </template>
    <AccountOverview v-else-if="section === 'overview'" :user="auth.user" />
    <AccountProfile v-else-if="section === 'profile'" :user="auth.user" />
    <AccountSecurity v-else-if="section === 'security'" />
    <AccountSessions
      v-else-if="section === 'sessions'"
      :sessions="rows"
      @removed="removeSession"
      @removed-others="removeOtherSessions"
    />
    <AccountGrants v-else-if="section === 'grants'" :grants="rows" @revoked="removeGrant" />
    <AccountAudit v-else-if="section === 'audit'" :events="rows" />
    <AccountApps
      v-else-if="section === 'apps' && apps"
      :data="apps"
      :user="auth.user"
      @refresh="refreshApps"
    />
    <template v-else>
      <LPageHeader :eyebrow="t('brand')" :title="t('page.notFound')" :description="t('common.errorPage')" />
      <router-link class="primary-button" to="/account">{{ t('common.backHome') }}</router-link>
    </template>
  </section>
</template>

<style scoped>
.ly-account-content {
  min-width: 0;
}
.ly-verify-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  margin-bottom: 24px;
  padding: 16px 20px;
  border: 1px solid color-mix(in srgb, var(--ly-warning) 26%, transparent);
  border-radius: var(--ly-radius-lg);
  background: var(--ly-warning-soft);
  color: var(--ly-warning);
}
.ly-verify-banner > .el-icon {
  flex: 0 0 auto;
  font-size: 23px;
}
.ly-verify-banner > div {
  min-width: 0;
  flex: 1;
}
.ly-verify-banner > .ly-turnstile-shell {
  flex: 0 0 100%;
}
.ly-verify-banner strong {
  font-size: 13px;
  line-height: 1.6;
}
.ly-verify-banner p {
  margin: 5px 0 0;
  color: var(--ly-text-secondary);
  font-size: 12px;
  overflow-wrap: anywhere;
}
.ly-verify-banner .el-button {
  height: auto;
  min-height: 36px;
  margin: 0;
  white-space: normal;
  line-height: 1.5;
  --el-button-bg-color: var(--ly-bg-surface);
  --el-button-border-color: var(--ly-border-strong);
  --el-button-text-color: var(--ly-text-primary);
  --el-button-hover-bg-color: var(--ly-bg-hover);
  --el-button-hover-border-color: var(--ly-border-strong);
  --el-button-hover-text-color: var(--ly-text-primary);
}
@media (max-width: 767px) {
  .ly-verify-banner {
    flex-wrap: wrap;
    padding: 16px;
  }
  .ly-verify-banner .el-button {
    margin-left: 37px;
    max-width: calc(100% - 37px);
  }
}
</style>
