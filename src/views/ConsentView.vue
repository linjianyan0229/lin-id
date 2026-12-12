<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { Key, Lock, Message, Right, User } from '@element-plus/icons-vue'
import { errorCode, http, refreshCsrf } from '../api/http'
import { useAuth } from '../stores/auth'
import TaskNotice from '../components/common/TaskNotice.vue'
import LBrandMark from '../components/common/LBrandMark.vue'
import LAppIcon from '../components/common/LAppIcon.vue'
import LEmptyState from '../components/common/LEmptyState.vue'
import LStatusBadge from '../components/common/LStatusBadge.vue'
import { useTask } from '../composables/useTask'

const route = useRoute()
const { t } = useI18n()
const auth = useAuth()
const task = useTask()
const request = ref(null)
const pending = ref(true)
const selectedScopes = ref([])
const reads = new AbortController()
const scopeIcons = { openid: Key, profile: User, email: Message }
const scopeKeys = { openid: 'identity', profile: 'profile', email: 'email' }
// The authorization server can omit openid from the optional consent query.
const scopes = computed(() => (request.value ? [...new Set(['openid', ...request.value.scopes])] : []))
const scopeTitle = (scope) =>
  scope === 'profile' && auth.user?.hasCustomAvatar
    ? t('consent.customProfile')
    : t('consent.' + (scopeKeys[scope] || 'identity'))

onBeforeUnmount(() => reads.abort())
onMounted(async () => {
  try {
    request.value = (
      await http.get('/consent', {
        params: { clientId: route.query.client_id, scope: route.query.scope },
        signal: reads.signal,
      })
    ).data
    selectedScopes.value = scopes.value.filter((scope) => scope !== 'openid')
  } catch (error) {
    if (error.code !== 'ERR_CANCELED') task.error.value = errorCode(error)
  } finally {
    pending.value = false
  }
})

function toggleScope(scope, enabled) {
  if (scope === 'openid' || request.value?.previousScopes?.includes(scope) || task.busy.value) return
  selectedScopes.value = enabled
    ? [...new Set([...selectedScopes.value, scope])]
    : selectedScopes.value.filter((value) => value !== scope)
}

async function decide(approve) {
  if (task.busy.value || !request.value) return
  task.busy.value = true
  task.error.value = ''
  let form
  try {
    const csrf = await refreshCsrf()
    form = document.createElement('form')
    form.method = 'POST'
    form.action = '/oauth2/authorize'
    const add = (name, value) => {
      const input = document.createElement('input')
      input.type = 'hidden'
      input.name = name
      input.value = value
      form.append(input)
    }
    add('client_id', String(route.query.client_id || ''))
    add('state', String(route.query.state || ''))
    add('_csrf', csrf.token)
    add('decision', approve ? 'approve' : 'deny')
    if (approve) {
      for (const scope of scopes.value) {
        if (scope === 'openid' || selectedScopes.value.includes(scope)) add('scope', scope)
      }
    }
    document.body.append(form)
    form.submit()
  } catch (error) {
    form?.remove()
    task.error.value = errorCode(error)
    task.busy.value = false
  }
}
</script>

<template>
  <section class="ly-consent-card panel" :aria-busy="pending">
    <div v-if="pending" class="ly-consent-loading" role="status" :aria-label="t('common.loading')">
      <h1>{{ t('page.consent') }}</h1>
      <el-skeleton :rows="6" animated />
    </div>
    <template v-else-if="request">
      <div class="ly-consent-bridge" role="group" :aria-label="t('consent.authorizedBridge')">
        <div class="ly-consent-party">
          <LBrandMark size="sm" /><span>{{ t('brand') }}</span>
        </div>
        <div class="ly-consent-connection" aria-hidden="true">
          <el-icon><Lock /></el-icon>
        </div>
        <div class="ly-consent-party is-app">
          <LAppIcon :src="request.iconUrl" :name="request.name" :size="26" /><span>{{ request.name }}</span>
        </div>
      </div>
      <div class="ly-consent-body">
        <header class="ly-consent-heading">
          <p class="ly-eyebrow">{{ t('page.consent') }}</p>
          <h1>{{ request.name }}</h1>
          <p v-if="request.homepageUrl" class="ly-consent-homepage">
            <a :href="request.homepageUrl" target="_blank" rel="noopener noreferrer">{{
              request.homepageUrl
            }}</a>
          </p>
          <p class="muted">{{ t('consent.requested') }}</p>
        </header>
        <div v-if="auth.user" class="ly-consent-identity">
          <p>{{ t('consent.signingInAs') }}</p>
          <div class="ly-consent-identity-row">
            <img :src="auth.user.avatar" :alt="t('account.avatar')" />
            <div class="ly-consent-user-copy">
              <strong>{{ auth.user.nickname }}</strong><span>{{ auth.user.email }}</span>
            </div>
            <LStatusBadge :tone="auth.user.verified ? 'jade' : 'amber'" size="sm">{{
              t(auth.user.verified ? 'account.verified' : 'account.pending')
            }}</LStatusBadge>
          </div>
        </div>
        <section class="ly-consent-scopes" aria-labelledby="consent-permissions-heading">
          <h2 id="consent-permissions-heading" class="ly-eyebrow">{{ t('consent.permissionsHeading') }}</h2>
          <div class="ly-consent-scope-list">
            <div v-for="scope in scopes" :key="scope" class="ly-consent-scope">
              <span class="ly-consent-scope-icon"
                ><el-icon aria-hidden="true"><component :is="scopeIcons[scope] || Key" /></el-icon
              ></span>
              <div class="ly-consent-scope-copy">
                <strong>{{ scopeTitle(scope) }}</strong>
                <div>
                  <span class="ly-mono">{{ scope }}</span><span
                    v-if="request.previousScopes?.includes(scope)"
                    class="ly-consent-previous"
                    >{{ t('consent.previouslyGranted') }}</span
                  >
                </div>
              </div>
              <LStatusBadge v-if="scope === 'openid'" tone="slate" size="sm"
                ><el-icon aria-hidden="true"><Lock /></el-icon>{{ t('consent.requiredScope') }}</LStatusBadge
              >
              <el-switch
                v-else
                :model-value="selectedScopes.includes(scope)"
                :disabled="task.busy.value || request.previousScopes?.includes(scope)"
                :aria-label="scopeTitle(scope)"
                @change="toggleScope(scope, $event)"
              />
            </div>
          </div>
        </section>
        <TaskNotice :error="task.error.value" />
        <div class="ly-consent-actions">
          <el-button class="secondary-button" :disabled="task.busy.value" @click="decide(false)">{{
            t('consent.deny')
          }}</el-button>
          <el-button
            class="primary-button"
            :loading="task.busy.value"
            :disabled="task.busy.value"
            @click="decide(true)"
          >
            {{ t('consent.approve') }}<el-icon v-if="!task.busy.value" aria-hidden="true"><Right /></el-icon>
          </el-button>
        </div>
        <p class="ly-consent-footnote">
          <el-icon aria-hidden="true"><Lock /></el-icon><span>{{ t('consent.securityNote') }}</span>
        </p>
      </div>
    </template>
    <div v-else class="ly-consent-error">
      <LEmptyState :title="t('consent.unknown')">
        <template #icon
          ><el-icon aria-hidden="true"><Lock /></el-icon
        ></template>
        <template #heading
          ><h1>{{ t('consent.unknown') }}</h1></template
        >
        <template #action
          ><router-link class="primary-button" to="/account">{{
            t('common.backHome')
          }}</router-link></template
        >
      </LEmptyState>
      <TaskNotice :error="task.error.value" />
    </div>
  </section>
</template>

<style scoped>
.ly-consent-card {
  width: 100%;
  min-width: 0;
  overflow: hidden;
}
.ly-consent-loading {
  padding: 32px;
}
.ly-consent-loading h1 {
  font-size: 22px;
}
.ly-consent-bridge {
  display: flex;
  align-items: center;
  gap: 8px;
  border-bottom: 1px solid var(--ly-border-subtle);
  padding: 24px;
}
.ly-consent-party {
  display: flex;
  min-width: 0;
  flex: 0 0 auto;
  align-items: center;
  gap: 7px;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-pill);
  padding: 6px 10px;
  background: var(--ly-bg-surface);
  font-size: 12px;
  font-weight: 600;
}
.ly-consent-party.is-app {
  flex: 0 1 auto;
}
.ly-consent-party > span:last-child {
  min-width: 0;
  overflow-wrap: anywhere;
}
.ly-consent-app-avatar {
  display: grid;
  width: 26px;
  height: 26px;
  flex: 0 0 auto;
  place-items: center;
  border-radius: var(--ly-radius-sm);
  background: var(--ly-accent-soft);
  color: var(--ly-accent);
  font-size: 13px;
}
.ly-consent-connection {
  display: flex;
  min-width: 36px;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 5px;
  color: var(--ly-text-muted);
}
.ly-consent-connection::before,
.ly-consent-connection::after {
  min-width: 3px;
  flex: 1;
  border-top: 1px dashed var(--ly-border-strong);
  content: '';
}
.ly-consent-connection .el-icon {
  width: 25px;
  height: 25px;
  flex-shrink: 0;
  border: 1px solid var(--ly-border-subtle);
  border-radius: 50%;
  font-size: 12px;
}
.ly-consent-body {
  padding: 28px;
}
.ly-consent-heading {
  text-align: center;
}
.ly-consent-homepage {
  font-size: 12px;
  overflow-wrap: anywhere;
}
.ly-consent-heading .ly-eyebrow {
  margin-bottom: 10px;
}
.ly-consent-heading h1 {
  margin-bottom: 10px;
  font-size: 26px;
  overflow-wrap: anywhere;
}
.ly-consent-heading .muted {
  margin-bottom: 24px;
  font-size: 13px;
}
.ly-consent-identity {
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  padding: 12px;
  background: var(--ly-bg-subtle);
}
.ly-consent-identity > p {
  margin: 0 0 9px;
  color: var(--ly-text-muted);
  font-size: 11px;
}
.ly-consent-identity-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.ly-consent-identity img {
  width: 36px;
  height: 36px;
  flex-shrink: 0;
  border-radius: var(--ly-radius-md);
}
.ly-consent-user-copy {
  display: grid;
  min-width: 0;
  flex: 1;
  gap: 4px;
}
.ly-consent-user-copy strong {
  font-size: 12px;
  font-weight: 600;
  overflow-wrap: anywhere;
}
.ly-consent-user-copy > span {
  color: var(--ly-text-secondary);
  font-size: 11px;
  overflow-wrap: anywhere;
}
.ly-consent-identity-row > .ly-badge {
  flex: 0 0 auto;
}
.ly-consent-scopes {
  margin-top: 24px;
}
.ly-consent-scopes > h2 {
  margin-bottom: 12px;
  font-size: 10px;
}
.ly-consent-scope-list {
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  overflow: hidden;
}
.ly-consent-scope {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 15px 12px;
}
.ly-consent-scope + .ly-consent-scope {
  border-top: 1px solid var(--ly-border-subtle);
}
.ly-consent-scope-icon {
  display: grid;
  width: 30px;
  height: 30px;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid var(--ly-border-subtle);
  border-radius: 50%;
  background: var(--ly-bg-subtle);
  color: var(--ly-text-secondary);
  font-size: 15px;
}
.ly-consent-scope-copy {
  min-width: 0;
  flex: 1;
}
.ly-consent-scope-copy strong {
  display: block;
  font-size: 12px;
  font-weight: 600;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.ly-consent-scope-copy > div {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  font-size: 10px;
  color: var(--ly-text-muted);
}
.ly-consent-previous {
  border-radius: var(--ly-radius-sm);
  padding: 2px 5px;
  background: var(--ly-accent-soft);
  color: var(--ly-accent);
}
.ly-consent-scope > .ly-badge,
.ly-consent-scope > .el-switch {
  flex: 0 0 auto;
}
.ly-consent-scope > .ly-badge :deep(.ly-badge-dot) {
  display: none;
}
.ly-consent-scope > .el-switch {
  height: 32px;
  --el-switch-off-color: var(--ly-border-strong);
}
.ly-consent-scope :deep(.el-switch__core) {
  min-width: 36px;
}
.ly-consent-actions {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1.6fr);
  gap: 10px;
  margin-top: 24px;
}
.ly-consent-actions .el-button {
  min-width: 0;
  height: auto;
  min-height: 44px;
  margin: 0;
  border-radius: var(--ly-radius-pill);
  padding: 11px 14px;
  font-size: 12px;
  white-space: normal;
  line-height: 1.5;
}
.ly-consent-actions .primary-button {
  --el-button-bg-color: var(--ly-cta-bg);
  --el-button-text-color: var(--ly-cta-text);
  --el-button-hover-bg-color: var(--ly-cta-bg-hover);
  --el-button-hover-text-color: var(--ly-cta-text);
  --el-button-hover-border-color: transparent;
  --el-button-border-color: transparent;
  --el-button-disabled-bg-color: var(--ly-cta-bg);
  --el-button-disabled-text-color: var(--ly-cta-text);
  --el-button-disabled-border-color: transparent;
}
.ly-consent-actions .secondary-button {
  --el-button-bg-color: var(--ly-bg-surface);
  --el-button-border-color: var(--ly-border-strong);
  --el-button-text-color: var(--ly-text-primary);
  --el-button-hover-bg-color: var(--ly-bg-hover);
  --el-button-hover-border-color: var(--ly-border-strong);
  --el-button-hover-text-color: var(--ly-text-primary);
  --el-button-active-bg-color: var(--ly-bg-subtle);
  --el-button-active-border-color: var(--ly-border-strong);
  --el-button-active-text-color: var(--ly-text-primary);
}
.ly-consent-actions :deep(.el-button > span) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}
.ly-consent-footnote {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  gap: 6px;
  margin: 20px 0 0;
  color: var(--ly-text-muted);
  font-size: 11px;
  line-height: 1.7;
  text-align: center;
}
.ly-consent-footnote .el-icon {
  flex-shrink: 0;
  margin-top: 3px;
}
.ly-consent-error {
  padding: 8px 16px 20px;
}
.ly-consent-error h1 {
  margin: 0;
  font-size: 20px;
  line-height: 1.5;
}
@media (max-width: 767px) {
  .ly-consent-bridge {
    gap: 6px;
    padding: 20px 16px;
  }
  .ly-consent-party {
    gap: 5px;
    padding: 5px 8px;
    font-size: 11px;
  }
  .ly-consent-party :deep(.ly-brand-mark) {
    width: 24px;
    height: 24px;
  }
  .ly-consent-body {
    padding: 24px 20px;
  }
  .ly-consent-scope {
    gap: 8px;
    padding: 14px 10px;
  }
  .ly-consent-scope-icon {
    width: 26px;
    height: 26px;
  }
  .ly-consent-actions {
    display: flex;
    flex-direction: column-reverse;
  }
}
</style>
