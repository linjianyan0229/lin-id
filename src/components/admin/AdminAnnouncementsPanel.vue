<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Plus } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { formatDateTime } from '../../composables/useFormat'
import { useTask } from '../../composables/useTask'
import { invalidateAnnouncements } from '../../composables/useAnnouncements'
import { confirmAction } from '../common/ConfirmAction'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LEmptyState from '../common/LEmptyState.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminAnnouncementDialog from './AdminAnnouncementDialog.vue'

defineProps({ rows: { type: Array, required: true }, filter: { type: String, required: true } })
const emit = defineEmits(['filter', 'updated'])
const { t, locale } = useI18n()
const { busy, run, error, success } = useTask()
const open = ref(false),
  selected = ref(null)
const tones = { INFO: 'jade', WARNING: 'amber', CRITICAL: 'rose', LIVE: 'jade', SCHEDULED: 'amber' }
const title = (row) => (locale.value === 'zh-CN' ? row.titleZh : row.titleEn)
function edit(row) {
  selected.value = row
  open.value = true
  error.value = success.value = ''
}
function refresh() {
  invalidateAnnouncements()
  emit('updated')
}
function saved() {
  success.value = 'announcements.saved'
  refresh()
}
async function change(row, remove = false) {
  const action = t('announcements.' + (remove ? 'remove' : row.active ? 'disable' : 'enable'))
  if (
    !(await confirmAction(t('announcements.confirm', { action, title: title(row) }), {
      title: action,
      confirmText: action,
    }))
  )
    return
  const url = '/admin/announcements/' + row.id
  const result = await run(
    () =>
      remove
        ? http.delete(url, { params: { confirmed: true } })
        : http.patch(url + '/status', { active: !row.active, confirmed: true }),
    'announcements.saved',
  )
  if (result) refresh()
}
</script>
<template>
  <div class="ly-admin-panel">
    <TaskNotice :error="error" :success="success" />
    <LSectionCard :title="t('announcements.heading')" flush>
      <template #extra
        ><el-button class="compact-button" :icon="Plus" :disabled="busy" @click="edit(null)">{{
          t('announcements.create')
        }}</el-button></template
      >
      <div class="notice-filters">
        <el-button
          v-for="key in ['ALL', 'LIVE', 'SCHEDULED', 'EXPIRED', 'DISABLED']"
          :key="key"
          round
          :aria-pressed="filter === key"
          :disabled="busy"
          @click="emit('filter', key)"
          >{{ t('announcements.states.' + key) }}</el-button
        >
      </div>
      <div v-if="rows.length" class="ly-table-scroll">
        <el-table :data="rows" class="ly-admin-table" row-key="id">
          <el-table-column :label="t('announcements.title')" min-width="190"
            ><template #default="{ row }">
              <strong class="notice-title">{{ title(row) }}</strong><LStatusBadge
                size="sm"
                :tone="tones[row.level] || 'slate'"
                >{{ t('announcements.levels.' + row.level) }}</LStatusBadge
              >
              <small v-if="row.pinned">{{ t('announcements.pinned') }}</small>
            </template></el-table-column
          >
          <el-table-column :label="t('announcements.placement')" width="112"
            ><template #default="{ row }">{{
              t('announcements.placements.' + row.placement)
            }}</template></el-table-column
          >
          <el-table-column :label="t('announcements.window')" width="170"
            ><template #default="{ row }"
              ><div class="ly-admin-date">
                {{ row.startsAt ? formatDateTime(row.startsAt) : t('announcements.immediate') }}<br />{{
                  row.endsAt ? formatDateTime(row.endsAt) : t('announcements.unlimited')
                }}
              </div></template
            ></el-table-column
          >
          <el-table-column :label="t('admin.status')" width="118"
            ><template #default="{ row }"
              ><LStatusBadge size="sm" :tone="tones[row.status] || 'slate'">{{
                t('announcements.states.' + row.status)
              }}</LStatusBadge></template
            ></el-table-column
          >
          <el-table-column :label="t('admin.action')" width="184"
            ><template #default="{ row }"
              ><div class="ly-admin-row-actions">
                <el-button link :disabled="busy" @click="edit(row)">{{ t('announcements.edit') }}</el-button>
                <el-button link :disabled="busy" @click="change(row)">{{
                  t(row.active ? 'announcements.disable' : 'announcements.enable')
                }}</el-button>
                <el-button link type="danger" :disabled="busy" @click="change(row, true)">{{
                  t('announcements.remove')
                }}</el-button>
              </div></template
            ></el-table-column
          >
        </el-table>
      </div>
      <LEmptyState v-else :title="t('announcements.empty')" />
    </LSectionCard>
    <AdminAnnouncementDialog v-model="open" :item="selected" @saved="saved" />
  </div>
</template>
<style scoped>
.notice-filters {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  padding: 14px 18px;
}
.notice-filters .el-button {
  margin: 0;
  font-size: 12px;
  padding-inline: 12px;
}
.notice-filters [aria-pressed='true'] {
  background: var(--ly-accent-soft);
  border-color: var(--ly-accent-border);
  color: var(--ly-accent-hover);
}
.notice-title {
  display: block;
  margin-bottom: 5px;
  word-break: normal;
  overflow-wrap: anywhere;
}
small {
  color: var(--ly-text-secondary);
  margin-left: 5px;
}
</style>
