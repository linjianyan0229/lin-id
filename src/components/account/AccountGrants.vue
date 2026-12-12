<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Grid } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { formatDateTime } from '../../composables/useFormat'
import { useTask } from '../../composables/useTask'
import { confirmAction } from '../common/ConfirmAction'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LAppIcon from '../common/LAppIcon.vue'
import LEmptyState from '../common/LEmptyState.vue'
import TaskNotice from '../common/TaskNotice.vue'

defineProps({ grants: { type: Array, default: () => [] } })
const emit = defineEmits(['revoked'])
const { t } = useI18n()
const { busy: actionBusy, error, success, run } = useTask()
const pendingId = ref('')
const scopeKeys = { openid: 'identity', profile: 'profile', email: 'email' }
function scopes(item) {
  return [
    ...new Set(
      String(item.authorities || '')
        .split(',')
        .map((value) => value.trim().replace(/^SCOPE_/, ''))
        .filter(Boolean),
    ),
  ]
}
function scopeTitle(scope) {
  return scopeKeys[scope] ? t('consent.' + scopeKeys[scope]) : scope
}
async function revoke(item) {
  if (pendingId.value || actionBusy.value) return
  pendingId.value = item.client_id
  try {
    if (
      !(await confirmAction(t('account.revokeConfirm'), {
        title: item.client_name,
        confirmText: t('account.revoke'),
      }))
    )
      return
    await run(async () => {
      await http.delete('/account/grants/' + encodeURIComponent(item.client_id))
      emit('revoked', item.client_id)
    }, 'account.grantRevoked')
  } finally {
    pendingId.value = ''
  }
}
</script>

<template>
  <div>
    <LPageHeader :eyebrow="t('brand')" :title="t('account.grants')" :description="t('account.grantsLead')" />
    <TaskNotice :error="error" :success="success" />
    <div v-if="grants.length" class="ly-grants-grid">
      <LSectionCard
        v-for="item in grants"
        :key="item.client_id"
        class="ly-grant-card"
        :data-client-id="item.client_id"
      >
        <div class="ly-grant-heading">
          <LAppIcon
            :src="
              item.icon_updated_at
                ? '/api/v1/apps/' + item.client_id + '/icon?v=' + encodeURIComponent(item.icon_updated_at)
                : ''
            "
            :name="item.client_name"
            :size="38"
          />
          <div>
            <h2>{{ item.client_name }}</h2>
            <p class="ly-mono">{{ item.client_id }}</p>
          </div>
        </div>
        <div class="ly-grant-scopes" :aria-label="t('consent.permissionsHeading')">
          <span v-for="scope in scopes(item)" :key="scope">{{ scopeTitle(scope) }}</span>
        </div>
        <p class="ly-grant-date">
          <span>{{ t('account.grantedAt') }}</span>{{ formatDateTime(item.granted_at) }}
        </p>
        <template #footer
          ><el-button
            class="secondary-button ly-account-secondary"
            :disabled="!!pendingId || actionBusy"
            :loading="actionBusy && pendingId === item.client_id"
            @click="revoke(item)"
            >{{ t('account.revoke') }}</el-button
          ></template
        >
      </LSectionCard>
    </div>
    <LSectionCard v-else flush
      ><LEmptyState :title="t('account.grantsEmpty')"
        ><template #icon
          ><el-icon aria-hidden="true"><Grid /></el-icon></template></LEmptyState
    ></LSectionCard>
  </div>
</template>

<style scoped>
.ly-grants-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 260px), 1fr));
  gap: 16px;
}
.ly-grant-card {
  display: flex;
  flex-direction: column;
}
.ly-grant-card :deep(.ly-section-card-body) {
  flex: 1;
}
.ly-grant-heading {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.ly-grant-avatar {
  display: grid;
  width: 38px;
  height: 38px;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid var(--ly-accent-border);
  border-radius: var(--ly-radius-md);
  background: linear-gradient(140deg, var(--ly-accent-soft), var(--ly-bg-subtle));
  color: var(--ly-accent);
  font-size: 17px;
  font-weight: 600;
}
.ly-grant-heading > div {
  min-width: 0;
}
.ly-grant-heading h2 {
  margin: 0 0 5px;
  font-size: 14px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.ly-grant-heading p {
  margin: 0;
  color: var(--ly-text-muted);
  font-size: 10px;
  overflow-wrap: anywhere;
}
.ly-grant-scopes {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 22px;
}
.ly-grant-scopes span {
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-pill);
  padding: 4px 8px;
  background: var(--ly-bg-subtle);
  color: var(--ly-text-secondary);
  font-size: 10px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.ly-grant-date {
  display: grid;
  gap: 5px;
  margin: 20px 0 0;
  color: var(--ly-text-secondary);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.ly-grant-date span {
  color: var(--ly-text-muted);
  font-size: 10px;
}
.ly-grant-card .el-button {
  width: 100%;
}
</style>
