<script setup>
import { useI18n } from 'vue-i18n'
import { Document } from '@element-plus/icons-vue'
import { formatDateTime } from '../../composables/useFormat'
import LSectionCard from '../common/LSectionCard.vue'
import LEmptyState from '../common/LEmptyState.vue'
import LStatusBadge from '../common/LStatusBadge.vue'

defineProps({ rows: { type: Array, default: () => [] } })
const { t } = useI18n()
</script>

<template>
  <LSectionCard :title="t('admin.auditDirectory')" flush>
    <div class="ly-table-scroll">
      <el-table :data="rows" stripe class="ly-admin-table" :aria-label="t('admin.auditDirectory')">
        <el-table-column :label="t('admin.action')" min-width="170">
          <template #default="{ row }"
            ><div class="ly-audit-action">
              <span
                class="ly-audit-action-dot"
                :class="{ 'is-failure': row.result === 'FAILURE' }"
                aria-hidden="true"
              ></span>
              <strong>{{ row.action ? t('events.' + row.action, row.action) : '—' }}</strong>
            </div></template
          >
        </el-table-column>
        <el-table-column prop="actor" :label="t('admin.actor')" min-width="155">
          <template #default="{ row }"
            ><code class="ly-admin-identifier" :title="row.actor || '—'">{{
              row.actor || '—'
            }}</code></template
          >
        </el-table-column>
        <el-table-column prop="target" :label="t('admin.target')" min-width="155">
          <template #default="{ row }"
            ><code class="ly-admin-identifier" :title="row.target || '—'">{{
              row.target || '—'
            }}</code></template
          >
        </el-table-column>
        <el-table-column :label="t('admin.status')" width="100">
          <template #default="{ row }"
            ><LStatusBadge :tone="row.result === 'SUCCESS' ? 'jade' : 'rose'" size="sm">{{
              t('results.' + row.result, row.result)
            }}</LStatusBadge></template
          >
        </el-table-column>
        <el-table-column :label="t('admin.date')" min-width="180">
          <template #default="{ row }"
            ><span class="ly-admin-date">{{ formatDateTime(row.created_at) }}</span></template
          >
        </el-table-column>
      </el-table>
    </div>
    <LEmptyState v-if="!rows.length" :title="t('admin.noAudit')"
      ><template #icon
        ><el-icon aria-hidden="true"><Document /></el-icon></template
    ></LEmptyState>
  </LSectionCard>
</template>
