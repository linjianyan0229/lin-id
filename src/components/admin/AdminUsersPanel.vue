<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Search, User } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { formatDateTime } from '../../composables/useFormat'
import { useTask } from '../../composables/useTask'
import { confirmAction } from '../common/ConfirmAction'
import LSectionCard from '../common/LSectionCard.vue'
import LEmptyState from '../common/LEmptyState.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminUserHeatmap from './AdminUserHeatmap.vue'

defineProps({ rows: { type: Array, default: () => [] } })
const emit = defineEmits(['search', 'updated'])
const { t } = useI18n()
const query = ref('')
const detail = ref(null)
const detailOpen = ref(false)
const actionId = ref('')
const { busy, error, run } = useTask()
const { busy: detailBusy, error: detailError, run: runDetail } = useTask()
const detailReads = new AbortController()
onBeforeUnmount(() => detailReads.abort())

async function showUser(user) {
  if (detailBusy.value) return
  const result = await runDetail(() =>
    http.get('/admin/users/' + encodeURIComponent(user.id), { signal: detailReads.signal }),
  )
  if (result && !detailReads.signal.aborted) {
    detail.value = result.data
    detailOpen.value = true
  }
}

async function toggleUser(user) {
  if (busy.value || actionId.value) return
  const disabling = user.status === 'ACTIVE'
  const action = t(disabling ? 'admin.disable' : 'admin.enable')
  actionId.value = user.id
  try {
    if (
      !(await confirmAction(t('admin.userStatusConfirm', { action, email: user.email }), {
        title: t('admin.userStatusTitle'),
        confirmText: action,
        type: 'warning',
      }))
    )
      return
    const result = await run(() =>
      http.patch('/admin/users/' + encodeURIComponent(user.id) + '/status', {
        status: disabling ? 'DISABLED' : 'ACTIVE',
        confirmed: true,
      }),
    )
    if (result) emit('updated', { id: user.id, status: disabling ? 'DISABLED' : 'ACTIVE' })
  } finally {
    actionId.value = ''
  }
}
</script>

<template>
  <div class="ly-admin-panel">
    <TaskNotice :error="error || detailError" />
    <AdminUserHeatmap />
    <LSectionCard :title="t('admin.usersDirectory')" flush>
      <template #extra>
        <form class="ly-admin-search" role="search" @submit.prevent="emit('search', query.trim())">
          <el-input
            v-model="query"
            :placeholder="t('admin.search')"
            :aria-label="t('admin.search')"
            clearable
            maxlength="254"
            @clear="emit('search', '')"
          >
            <template #prefix
              ><el-icon aria-hidden="true"><Search /></el-icon
            ></template>
          </el-input>
          <el-button class="secondary-button" native-type="submit" :aria-label="t('admin.search')">
            <el-icon aria-hidden="true"><Search /></el-icon><span>{{ t('admin.searchAction') }}</span>
          </el-button>
        </form>
      </template>
      <div class="ly-table-scroll">
        <el-table :data="rows" stripe class="ly-admin-table" :aria-label="t('admin.usersDirectory')">
          <el-table-column :label="t('admin.account')" min-width="190">
            <template #default="{ row }">
              <div class="ly-admin-user">
                <img :src="row.avatar" :alt="t('account.avatar')" />
                <div>
                  <strong>{{ row.nickname }}</strong><span
                    v-if="row.role === 'ADMIN'"
                    class="ly-admin-role"
                    >{{ t('roles.ADMIN') }}</span
                  >
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="t('common.email')" min-width="185">
            <template #default="{ row }"
              ><span class="ly-admin-email">{{ row.email }}</span></template
            >
          </el-table-column>
          <el-table-column :label="t('account.emailVerified')" width="125">
            <template #default="{ row }"
              ><LStatusBadge :tone="row.verified ? 'jade' : 'amber'" size="sm">{{
                t('account.' + (row.verified ? 'verified' : 'pending'))
              }}</LStatusBadge></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.status')" width="115">
            <template #default="{ row }"
              ><LStatusBadge :tone="row.status === 'ACTIVE' ? 'jade' : 'rose'" size="sm">{{
                t('account.' + (row.status === 'ACTIVE' ? 'enabled' : 'disabled'))
              }}</LStatusBadge></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.action')" width="145">
            <template #default="{ row }">
              <div class="ly-admin-row-actions">
                <el-button link :disabled="detailBusy" @click="showUser(row)">{{
                  t('admin.details')
                }}</el-button>
                <el-button
                  v-if="row.role !== 'ADMIN'"
                  link
                  :type="row.status === 'ACTIVE' ? 'danger' : 'success'"
                  :disabled="!!actionId"
                  :loading="busy && actionId === row.id"
                  @click="toggleUser(row)"
                  >{{ t('admin.' + (row.status === 'ACTIVE' ? 'disable' : 'enable')) }}</el-button
                >
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <LEmptyState v-if="!rows.length" :title="t('admin.noUsers')"
        ><template #icon
          ><el-icon aria-hidden="true"><User /></el-icon></template
      ></LEmptyState>
    </LSectionCard>
    <el-dialog
      v-model="detailOpen"
      class="linyan-dialog"
      :title="t('admin.userDetails')"
      width="min(560px, 94vw)"
      :close-on-click-modal="false"
    >
      <div v-if="detail" class="ly-admin-detail">
        <div class="ly-admin-detail-user">
          <img :src="detail.avatar" :alt="t('account.avatar')" />
          <div>
            <strong>{{ detail.nickname }}</strong><span>{{ detail.email }}</span
            ><LStatusBadge :tone="detail.status === 'ACTIVE' ? 'jade' : 'rose'" size="sm">{{
              t('account.' + (detail.status === 'ACTIVE' ? 'enabled' : 'disabled'))
            }}</LStatusBadge>
            <LStatusBadge tone="slate" size="sm">{{ t('roles.' + detail.role) }}</LStatusBadge>
          </div>
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item :label="t('account.userId')">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item :label="t('common.nickname')">{{ detail.nickname }}</el-descriptions-item>
          <el-descriptions-item :label="t('common.email')">{{ detail.email }}</el-descriptions-item>
          <el-descriptions-item :label="t('admin.role')">{{
            t('roles.' + detail.role)
          }}</el-descriptions-item>
          <el-descriptions-item :label="t('account.emailVerified')">{{
            t('account.' + (detail.verified ? 'verified' : 'pending'))
          }}</el-descriptions-item>
          <el-descriptions-item :label="t('account.created')">{{
            formatDateTime(detail.createdAt)
          }}</el-descriptions-item>
        </el-descriptions>
      </div>
      <el-skeleton v-else-if="detailBusy" :rows="4" animated />
    </el-dialog>
  </div>
</template>
