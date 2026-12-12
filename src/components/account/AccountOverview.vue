<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Check, Connection, CopyDocument, Grid, Lock, Monitor, Right, User } from '@element-plus/icons-vue'
import { formatDate } from '../../composables/useFormat'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import TaskNotice from '../common/TaskNotice.vue'

const props = defineProps({ user: { type: Object, required: true } })
const { t } = useI18n()
const copied = ref(false)
const copying = ref(false)
const copyError = ref('')
let timer
const shortcuts = computed(() => [
  { section: 'profile', icon: User, description: 'profileShortcut' },
  { section: 'security', icon: Lock, description: 'securityShortcut' },
  { section: 'sessions', icon: Monitor, description: 'sessionsShortcut' },
  { section: 'grants', icon: Grid, description: 'grantsShortcut' },
  { section: 'apps', icon: Connection, description: 'appsShortcut' },
])
onBeforeUnmount(() => clearTimeout(timer))
async function copyId() {
  if (copying.value) return
  copying.value = true
  copyError.value = ''
  try {
    await navigator.clipboard.writeText(props.user.id)
    copied.value = true
    clearTimeout(timer)
    timer = setTimeout(() => {
      copied.value = false
    }, 2200)
  } catch {
    copyError.value = 'CLIPBOARD_UNAVAILABLE'
  } finally {
    copying.value = false
  }
}
</script>

<template>
  <div>
    <LPageHeader :eyebrow="t('brand')" :title="t('account.overview')" :description="t('tagline')" />
    <div class="ly-account-bento">
      <LSectionCard class="ly-account-identity-card">
        <div class="ly-account-identity">
          <img :src="user.avatar" :alt="t('account.avatar')" />
          <div>
            <h2>{{ user.nickname }}</h2>
            <p>{{ user.email }}</p>
          </div>
        </div>
        <div class="ly-account-statuses">
          <LStatusBadge :tone="user.status === 'ACTIVE' ? 'jade' : 'rose'">{{
            t('account.' + (user.status === 'ACTIVE' ? 'enabled' : 'disabled'))
          }}</LStatusBadge>
          <LStatusBadge :tone="user.verified ? 'jade' : 'amber'">{{
            t('account.' + (user.verified ? 'emailVerified' : 'emailUnverified'))
          }}</LStatusBadge>
        </div>
        <dl class="ly-account-facts">
          <div class="ly-account-id-row">
            <dt>{{ t('account.userId') }}</dt>
            <dd>
              <code class="ly-mono">{{ user.id }}</code>
              <el-button
                class="ly-copy-id"
                :disabled="copying"
                :aria-label="t(copied ? 'account.copied' : 'account.copyId')"
                @click="copyId"
              >
                <el-icon aria-hidden="true"><Check v-if="copied" /><CopyDocument v-else /></el-icon>
              </el-button>
            </dd>
          </div>
          <div>
            <dt>{{ t('account.role') }}</dt>
            <dd>{{ t('roles.' + user.role) }}</dd>
          </div>
          <div>
            <dt>{{ t('account.created') }}</dt>
            <dd>{{ formatDate(user.createdAt) }}</dd>
          </div>
        </dl>
        <p class="ly-copy-feedback" role="status">{{ copied ? t('account.copied') : '' }}</p>
        <TaskNotice :error="copyError" />
      </LSectionCard>
      <LSectionCard :title="t('account.quickActions')" flush>
        <nav class="ly-account-shortcuts" :aria-label="t('account.quickActions')">
          <router-link v-for="item in shortcuts" :key="item.section" :to="'/account/' + item.section">
            <span class="ly-account-shortcut-icon"
              ><el-icon aria-hidden="true"><component :is="item.icon" /></el-icon
            ></span>
            <span class="ly-account-shortcut-copy"
              ><strong>{{ t('account.' + item.section) }}</strong
              ><small>{{ t('account.' + item.description) }}</small></span
            >
            <el-icon aria-hidden="true"><Right /></el-icon>
          </router-link>
        </nav>
      </LSectionCard>
    </div>
  </div>
</template>

<style scoped>
.ly-account-bento {
  display: grid;
  grid-template-columns: minmax(0, 7fr) minmax(0, 5fr);
  gap: 20px;
  align-items: start;
}
.ly-account-identity {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 20px;
}
.ly-account-identity img {
  width: 56px;
  height: 56px;
  flex: 0 0 auto;
  border-radius: var(--ly-radius-lg);
}
.ly-account-identity > div {
  min-width: 0;
}
.ly-account-identity h2 {
  margin: 0 0 6px;
  font-size: 19px;
  overflow-wrap: anywhere;
}
.ly-account-identity p {
  margin: 0;
  color: var(--ly-text-secondary);
  font-size: 12px;
  overflow-wrap: anywhere;
}
.ly-account-statuses {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-bottom: 22px;
}
.ly-account-facts {
  margin: 0;
  border-top: 1px solid var(--ly-border-subtle);
}
.ly-account-facts > div {
  display: grid;
  grid-template-columns: 84px minmax(0, 1fr);
  align-items: center;
  gap: 12px;
  padding-top: 18px;
  font-size: 12px;
}
.ly-account-facts dt {
  color: var(--ly-text-muted);
}
.ly-account-facts dd {
  margin: 0;
  overflow-wrap: anywhere;
}
.ly-account-id-row dd {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 8px;
}
.ly-account-id-row code {
  min-width: 0;
  flex: 1;
  font-size: 11px;
  line-height: 1.7;
}
.ly-copy-id {
  width: 30px;
  height: 30px;
  flex: 0 0 auto;
  padding: 0;
  margin: 0;
  --el-button-text-color: var(--ly-text-secondary);
  --el-button-bg-color: var(--ly-bg-subtle);
  --el-button-border-color: var(--ly-border-subtle);
}
.ly-copy-feedback {
  min-height: 18px;
  margin: 8px 0 0;
  color: var(--ly-success);
  font-size: 11px;
  text-align: right;
}
.ly-account-shortcuts a {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 17px 18px;
  color: var(--ly-text-primary);
  transition: background-color var(--ly-dur-fast) var(--ly-ease);
}
.ly-account-shortcuts a + a {
  border-top: 1px solid var(--ly-border-subtle);
}
.ly-account-shortcuts a:hover {
  background: var(--ly-bg-subtle);
}
.ly-account-shortcut-icon {
  display: grid;
  width: 34px;
  height: 34px;
  place-items: center;
  flex: 0 0 auto;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  background: var(--ly-bg-subtle);
  color: var(--ly-text-secondary);
  font-size: 17px;
}
.ly-account-shortcut-copy {
  display: grid;
  min-width: 0;
  flex: 1;
  gap: 4px;
}
.ly-account-shortcut-copy strong {
  font-size: 13px;
  font-weight: 600;
}
.ly-account-shortcut-copy small {
  color: var(--ly-text-muted);
  font-size: 11px;
  line-height: 1.5;
}
.ly-account-shortcuts a > .el-icon {
  flex: 0 0 auto;
  color: var(--ly-text-muted);
  font-size: 14px;
}
@media (max-width: 767px) {
  .ly-account-bento {
    grid-template-columns: minmax(0, 1fr);
    gap: 16px;
  }
  .ly-account-facts > div {
    grid-template-columns: 72px minmax(0, 1fr);
  }
}
</style>
