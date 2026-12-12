<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { CircleCheck, CircleClose, EditPen, Key, Plus, RefreshRight } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import { confirmAction } from '../common/ConfirmAction'
import LSectionCard from '../common/LSectionCard.vue'
import LAppIcon from '../common/LAppIcon.vue'
import LEmptyState from '../common/LEmptyState.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminApplicationDialog from './AdminApplicationDialog.vue'

defineProps({ rows: { type: Array, default: () => [] } })
const emit = defineEmits(['updated'])
const { t } = useI18n()
const dialogOpen = ref(false)
const selected = ref(null)
const issuedSecret = ref('')
const actionId = ref('')
const actionKind = ref('')
const { busy, error, run } = useTask()

function open(application = null) {
  selected.value = application
  issuedSecret.value = ''
  dialogOpen.value = true
}
function closeDialog(value) {
  dialogOpen.value = value
  if (!value) {
    selected.value = null
    issuedSecret.value = ''
  }
}
function saved(application, created) {
  const { secret, ...details } = application
  selected.value = details
  issuedSecret.value = secret || ''
  emit('updated', { ...details, created })
}
async function toggle(application) {
  if (busy.value || actionId.value) return
  const enabling = !application.enabled
  actionId.value = application.id
  actionKind.value = 'status'
  try {
    if (
      !(await confirmAction(
        t('admin.applicationStatusConfirm', {
          action: t(enabling ? 'admin.enable' : 'admin.disable'),
          name: application.name,
        }),
        {
          title: t('admin.applicationStatusTitle'),
          confirmText: t(enabling ? 'admin.enable' : 'admin.disable'),
          type: 'warning',
        },
      ))
    )
      return
    const result = await run(() =>
      http.patch('/admin/applications/' + encodeURIComponent(application.id) + '/status', {
        enabled: enabling,
        confirmed: true,
      }),
    )
    if (result) emit('updated', { ...application, enabled: enabling, disabledByAdmin: !enabling })
  } finally {
    actionId.value = ''
    actionKind.value = ''
  }
}
async function resetSecret(application) {
  if (busy.value || actionId.value) return
  actionId.value = application.id
  actionKind.value = 'secret'
  try {
    if (
      !(await confirmAction(t('admin.secretResetConfirm', { name: application.name }), {
        title: t('admin.secretResetTitle'),
        confirmText: t('admin.secretReset'),
        type: 'warning',
      }))
    )
      return
    const result = await run(() =>
      http.post('/admin/applications/' + encodeURIComponent(application.id) + '/secret', { confirmed: true }),
    )
    if (result) {
      selected.value = application
      issuedSecret.value = result.data.secret
      dialogOpen.value = true
    }
  } finally {
    actionId.value = ''
    actionKind.value = ''
  }
}
</script>

<template>
  <div class="ly-admin-panel">
    <TaskNotice :error="error" />
    <LSectionCard :title="t('admin.applicationsDirectory')" flush>
      <template #extra>
        <el-button class="primary-button compact-button" :disabled="!!actionId" @click="open()">
          <el-icon aria-hidden="true"><Plus /></el-icon>{{ t('admin.create') }}
        </el-button>
      </template>
      <div class="ly-table-scroll">
        <el-table
          :data="rows"
          stripe
          class="ly-admin-table ly-admin-applications-table"
          :aria-label="t('admin.applicationsDirectory')"
        >
          <el-table-column :label="t('admin.app')" min-width="200">
            <template #default="{ row }">
              <div class="ly-admin-app">
                <LAppIcon :src="row.iconUrl" :name="row.name" :size="32" />
                <div>
                  <strong>{{ row.name }}</strong><code class="ly-mono">{{ row.id }}</code>
                  <small v-if="row.ownerEmail" class="ly-admin-app-owner">{{ row.ownerEmail }}</small>
                  <small v-if="row.disabledByAdmin" class="ly-admin-app-owner">{{
                    t('apps.adminDisabled')
                  }}</small>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="t('admin.type')" width="150">
            <template #default="{ row }"
              ><LStatusBadge tone="slate" size="sm">{{
                t('admin.' + (row.type === 'PUBLIC' ? 'public' : 'confidential'))
              }}</LStatusBadge></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.scopes')" min-width="125">
            <template #default="{ row }"
              ><div class="ly-admin-scopes">
                <span v-for="scope in row.scopes" :key="scope">{{ scope }}</span>
              </div></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.status')" width="105">
            <template #default="{ row }"
              ><LStatusBadge :tone="row.enabled ? 'jade' : 'rose'" size="sm">{{
                t('account.' + (row.enabled ? 'enabled' : 'disabled'))
              }}</LStatusBadge></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.action')" min-width="240">
            <template #default="{ row }">
              <div class="ly-admin-row-actions">
                <el-button link :disabled="!!actionId" @click="open(row)"
                  ><el-icon aria-hidden="true"><EditPen /></el-icon>{{ t('admin.edit') }}</el-button
                >
                <el-button
                  link
                  :type="row.enabled ? 'warning' : 'success'"
                  :disabled="!!actionId"
                  :loading="busy && actionId === row.id && actionKind === 'status'"
                  @click="toggle(row)"
                  ><el-icon aria-hidden="true"
                    ><CircleClose v-if="row.enabled" /><CircleCheck v-else /></el-icon
                  >{{ t('admin.' + (row.enabled ? 'disable' : 'enable')) }}</el-button
                >
                <el-button
                  v-if="row.type === 'CONFIDENTIAL'"
                  link
                  type="danger"
                  :disabled="!!actionId"
                  :loading="busy && actionId === row.id && actionKind === 'secret'"
                  @click="resetSecret(row)"
                  ><el-icon aria-hidden="true"><RefreshRight /></el-icon
                  >{{ t('admin.secretReset') }}</el-button
                >
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <LEmptyState v-if="!rows.length" :title="t('admin.noApplications')"
        ><template #icon
          ><el-icon aria-hidden="true"><Key /></el-icon></template
      ></LEmptyState>
    </LSectionCard>
    <AdminApplicationDialog
      :model-value="dialogOpen"
      :application="selected"
      :secret="issuedSecret"
      @saved="saved"
      @update:model-value="closeDialog"
    />
  </div>
</template>
