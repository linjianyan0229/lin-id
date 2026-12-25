<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { CircleCheck, Lock, Message, Right, User } from '@element-plus/icons-vue'
import { http } from '../api/http'
import { useAuth } from '../stores/auth'
import { useTask } from '../composables/useTask'
import LBrandMark from '../components/common/LBrandMark.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
import LPasswordRules from '../components/common/LPasswordRules.vue'
import LTurnstile from '../components/common/LTurnstile.vue'
import { usePasswordRules } from '../composables/usePasswordRules'

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const { t } = useI18n()
const task = useTask()
const email = ref('')
const password = ref('')
const nickname = ref('')
const confirm = ref('')
const token = String(route.query.token || '')
const done = ref(false)
const registrationOpen = ref(null)
const configError = ref('')
const configBusy = ref(false)
const authConfig = ref(null)
const turnstileToken = ref('')
const turnstileRef = ref(null)
const captchaActions = {
  login: 'login',
  register: 'register',
  'forgot-password': 'forgotPassword',
  'verify-email': 'resendVerification',
}
const captchaAction = computed(
  () =>
    ({ forgotPassword: 'forgot_password', resendVerification: 'resend_verification' })[
      captchaActions[mode.value]
    ] || mode.value,
)
const requiresTurnstile = computed(
  () =>
    authConfig.value?.turnstile?.enabled &&
    authConfig.value.turnstile.actions?.[captchaActions[mode.value]] &&
    !(mode.value === 'verify-email' && token),
)

const mode = computed(() => String(route.name || route.path.split('/').at(-1)))
const title = computed(() => t('page.' + mode.value))
const hint = computed(() =>
  t(
    'auth.' +
      {
        login: 'loginHint',
        register: 'registerHint',
        'forgot-password': 'forgotHint',
        'reset-password': 'resetHint',
        'verify-email': 'verifyHint',
      }[mode.value],
  ),
)
const createsPassword = computed(() => ['register', 'reset-password'].includes(mode.value))
const showsEmail = computed(() =>
  ['login', 'register', 'forgot-password', 'verify-email'].includes(mode.value),
)
const showsPassword = computed(() => ['login', 'register', 'reset-password'].includes(mode.value))
const { enoughChars, withinBytes } = usePasswordRules(password)
const registrationClosed = computed(() => mode.value === 'register' && registrationOpen.value === false)
const completed = computed(() => registrationClosed.value || done.value)
const statusIcon = computed(() =>
  registrationClosed.value ? Lock : mode.value === 'verify-email' && token ? CircleCheck : Message,
)
const statusTitle = computed(() =>
  t(
    'auth.' +
      (registrationClosed.value
        ? 'registrationClosedTitle'
        : mode.value === 'verify-email' && token
          ? 'verifySuccessTitle'
          : 'mailSentTitle'),
  ),
)
const statusDescription = computed(() =>
  t(
    registrationClosed.value
      ? 'auth.registrationClosed'
      : mode.value === 'verify-email' && token
        ? 'auth.verified'
        : mode.value === 'forgot-password'
          ? 'auth.checkInbox'
          : mode.value === 'register'
            ? 'auth.registrationSent'
            : 'auth.resendSent',
  ),
)
const submitLabel = computed(() =>
  t(
    mode.value === 'login'
      ? 'common.login'
      : mode.value === 'register'
        ? 'common.register'
        : mode.value === 'forgot-password'
          ? 'auth.resetRequest'
          : mode.value === 'verify-email'
            ? 'common.resend'
            : 'common.submit',
  ),
)

onMounted(async () => {
  if (mode.value === 'verify-email' && token) {
    await task.run(() => http.post('/auth/verify', { token }), 'auth.verified')
    if (!task.error.value) done.value = true
  }
})

async function submit() {
  if (mode.value === 'register' && registrationOpen.value !== true) return
  await task.run(async () => {
    if (requiresTurnstile.value && !turnstileToken.value)
      throw { response: { data: { code: 'CAPTCHA_REQUIRED' } } }
    const captcha = turnstileToken.value ? { turnstileToken: turnstileToken.value } : {}
    if (createsPassword.value) {
      if (!enoughChars.value || !withinBytes.value) throw { response: { data: { code: 'VALIDATION_ERROR' } } }
      if (password.value !== confirm.value) throw { response: { data: { code: 'PASSWORD_MISMATCH' } } }
    }
    if (mode.value === 'login') {
      const next = await auth.login(email.value, password.value, turnstileToken.value)
      const target = route.query.next
      if (typeof target === 'string' && /^\/(games|play)(\/[A-Za-z0-9_-]+)?$/.test(target))
        await router.push(target)
      else if (next?.startsWith('/oauth2/authorize?')) window.location.assign(next)
      else await router.push('/account')
      return
    }
    if (mode.value === 'register') {
      await http.post('/auth/register', {
        email: email.value,
        password: password.value,
        nickname: nickname.value,
        locale: document.documentElement.lang,
        ...captcha,
      })
    } else if (mode.value === 'forgot-password') {
      await http.post('/auth/forgot-password', { email: email.value, ...captcha })
    } else if (mode.value === 'reset-password') {
      await http.post('/auth/reset-password', { token, password: password.value })
      await router.push('/login')
      return
    } else if (mode.value === 'verify-email') {
      await http.post('/auth/resend-verification', { email: email.value, ...captcha })
    }
    password.value = ''
    confirm.value = ''
    done.value = true
  }, 'common.success')
  if (task.error.value && requiresTurnstile.value) {
    turnstileToken.value = ''
    turnstileRef.value?.reset()
  }
}

async function loadConfig() {
  if (configBusy.value) return
  configBusy.value = true
  configError.value = ''
  try {
    authConfig.value = (await http.get('/auth/config')).data
    registrationOpen.value = authConfig.value.registrationOpen
  } catch {
    if (mode.value === 'register') configError.value = 'NETWORK_ERROR'
  } finally {
    configBusy.value = false
  }
}
if (Object.hasOwn(captchaActions, mode.value)) loadConfig()
</script>

<template>
  <section class="ly-auth-card">
    <header class="ly-auth-heading">
      <LBrandMark class="ly-auth-form-mark" size="sm" />
      <h1>{{ title }}</h1>
      <p class="muted">{{ hint }}</p>
    </header>
    <TaskNotice :error="task.error.value || configError" :success="completed ? '' : task.success.value" />
    <el-button v-if="configError" :loading="configBusy" @click="loadConfig">{{
      t('common.retry')
    }}</el-button>

    <div v-if="completed" class="ly-auth-status" :class="{ 'is-closed': registrationClosed }" role="status">
      <span class="ly-auth-status-icon"
        ><el-icon aria-hidden="true"><component :is="statusIcon" /></el-icon
      ></span>
      <h2>{{ statusTitle }}</h2>
      <p>{{ statusDescription }}</p>
      <router-link class="primary-button ly-auth-submit" to="/login">
        {{ t('auth.goToLogin') }}<el-icon aria-hidden="true"><Right /></el-icon>
      </router-link>
    </div>
    <div
      v-else-if="mode === 'verify-email' && token && task.busy.value"
      class="ly-auth-verifying"
      role="status"
      :aria-label="t('common.loading')"
    >
      <el-skeleton :rows="3" animated />
    </div>
    <form v-else class="ly-auth-form" :aria-busy="task.busy.value" @submit.prevent="submit">
      <div v-if="showsEmail" class="ly-field">
        <label for="auth-email">{{ t('common.email') }}</label>
        <el-input
          id="auth-email"
          v-model="email"
          type="email"
          autocomplete="email"
          required
          maxlength="254"
          :disabled="task.busy.value"
          :placeholder="t('common.emailHint')"
        >
          <template #prefix
            ><el-icon aria-hidden="true"><Message /></el-icon
          ></template>
        </el-input>
      </div>
      <div v-if="mode === 'register'" class="ly-field">
        <label for="auth-nickname">{{ t('common.nickname') }}</label>
        <el-input
          id="auth-nickname"
          v-model="nickname"
          required
          minlength="1"
          maxlength="80"
          autocomplete="nickname"
          :disabled="task.busy.value"
        >
          <template #prefix
            ><el-icon aria-hidden="true"><User /></el-icon
          ></template>
        </el-input>
      </div>
      <div v-if="showsPassword" class="ly-field">
        <div class="ly-auth-label-row">
          <label for="auth-password">{{
            t(mode === 'reset-password' ? 'common.newPassword' : 'common.password')
          }}</label>
          <router-link v-if="mode === 'login'" to="/forgot-password">{{ t('auth.forgot') }}</router-link>
        </div>
        <el-input
          id="auth-password"
          v-model="password"
          type="password"
          show-password
          minlength="12"
          maxlength="72"
          required
          :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
          :disabled="task.busy.value"
          :placeholder="t('common.passwordHint')"
          :aria-describedby="createsPassword ? 'auth-password-rules' : undefined"
          :aria-invalid="createsPassword && !withinBytes ? 'true' : undefined"
        >
          <template #prefix
            ><el-icon aria-hidden="true"><Lock /></el-icon
          ></template>
        </el-input>
        <LPasswordRules v-if="createsPassword" id="auth-password-rules" :password="password" />
      </div>
      <div v-if="createsPassword" class="ly-field">
        <label for="auth-confirm">{{
          t(mode === 'register' ? 'auth.confirm' : 'common.confirmPassword')
        }}</label>
        <el-input
          id="auth-confirm"
          v-model="confirm"
          type="password"
          show-password
          minlength="12"
          maxlength="72"
          required
          autocomplete="new-password"
          :disabled="task.busy.value"
        >
          <template #prefix
            ><el-icon aria-hidden="true"><Lock /></el-icon
          ></template>
        </el-input>
      </div>
      <LTurnstile
        v-if="requiresTurnstile"
        ref="turnstileRef"
        v-model="turnstileToken"
        :site-key="authConfig.turnstile.siteKey"
        :action="captchaAction"
        :theme-mode="authConfig.turnstile.theme"
        :disabled="task.busy.value"
      />
      <el-button
        native-type="submit"
        class="primary-button ly-auth-submit"
        :loading="task.busy.value || configBusy"
        :disabled="task.busy.value || (mode === 'register' && registrationOpen !== true)"
      >
        {{ task.busy.value || configBusy ? t('common.loading') : submitLabel }}
        <el-icon v-if="!task.busy.value && !configBusy" aria-hidden="true"><Right /></el-icon>
      </el-button>
    </form>
    <nav v-if="!completed" class="ly-auth-links" :aria-label="t('auth.navigation')">
      <span v-if="mode === 'login'"
        >{{ t('auth.noAccount') }} <router-link to="/register">{{ t('common.register') }}</router-link></span
      >
      <span v-else-if="['register', 'forgot-password'].includes(mode)"
        >{{ t('auth.haveAccount') }} <router-link to="/login">{{ t('common.login') }}</router-link></span
      >
      <router-link v-else-if="mode === 'reset-password'" to="/forgot-password">{{
        t('auth.resetRequest')
      }}</router-link>
      <router-link v-else to="/login">{{ t('common.notNow') }}</router-link>
    </nav>
  </section>
</template>

<style scoped>
.ly-auth-card {
  width: 100%;
  min-width: 0;
}
.ly-auth-form-mark {
  margin-bottom: 22px;
}
.ly-auth-heading h1 {
  font-size: 28px;
}
.ly-auth-heading .muted {
  margin-bottom: 28px;
  font-size: 13px;
}
.ly-auth-form,
.ly-field {
  display: grid;
  gap: 9px;
}
.ly-auth-form {
  gap: 20px;
  margin-top: 24px;
}
.ly-auth-label-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}
.ly-auth-label-row label {
  font-size: 13px;
  font-weight: 600;
}
.ly-auth-label-row a {
  font-size: 12px;
  text-align: right;
}
.ly-auth-form :deep(.el-input__wrapper) {
  padding-inline: 12px;
}
.ly-auth-form :deep(.el-input__prefix) {
  color: var(--ly-text-muted);
}
.ly-auth-submit {
  width: 100%;
  height: 44px;
  min-height: 44px;
  border-radius: var(--ly-radius-pill);
  margin: 4px 0 0;
  font-size: 13px;
  --el-button-bg-color: var(--ly-cta-bg);
  --el-button-text-color: var(--ly-cta-text);
  --el-button-border-color: transparent;
  --el-button-hover-bg-color: var(--ly-cta-bg-hover);
  --el-button-hover-text-color: var(--ly-cta-text);
  --el-button-hover-border-color: transparent;
  --el-button-disabled-bg-color: var(--ly-cta-bg);
  --el-button-disabled-text-color: var(--ly-cta-text);
  --el-button-disabled-border-color: transparent;
}
.ly-auth-submit :deep(> span) {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}
.ly-auth-submit .el-icon {
  transition: transform var(--ly-dur-fast) var(--ly-ease);
}
.ly-auth-submit:hover:not(:disabled) .el-icon {
  transform: translateX(3px);
}
.ly-auth-links {
  border-top: 1px solid var(--ly-border-subtle);
  margin-top: 28px;
  padding-top: 20px;
  color: var(--ly-text-secondary);
  font-size: 12px;
  line-height: 1.7;
  text-align: center;
}
.ly-auth-links a {
  font-weight: 600;
}
.ly-auth-status {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  border: 1px solid var(--ly-accent-border);
  border-radius: var(--ly-radius-lg);
  margin-top: 24px;
  padding: 28px 24px;
  background: var(--ly-accent-soft);
  text-align: center;
}
.ly-auth-status-icon {
  display: grid;
  width: 52px;
  height: 52px;
  place-items: center;
  border: 1px solid var(--ly-accent-border);
  border-radius: 50%;
  background: var(--ly-bg-surface);
  color: var(--ly-accent);
  font-size: 25px;
}
.ly-auth-status h2 {
  margin: 0;
  font-size: 18px;
}
.ly-auth-status p {
  margin: 0 0 6px;
  color: var(--ly-text-secondary);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.ly-auth-status.is-closed {
  border-color: var(--ly-border-subtle);
  background: var(--ly-bg-subtle);
}
.ly-auth-status.is-closed .ly-auth-status-icon {
  border-color: var(--ly-border-strong);
  color: var(--ly-text-secondary);
}
.ly-auth-verifying {
  padding-block: 24px;
}
@media (max-width: 1023px) {
  .ly-auth-form-mark {
    display: none;
  }
}
@media (prefers-reduced-motion: reduce) {
  .ly-auth-submit:hover:not(:disabled) .el-icon {
    transform: none;
  }
}
</style>
