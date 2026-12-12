<script setup>
import { useI18n } from 'vue-i18n'
import { Document } from '@element-plus/icons-vue'
import { formatDateTime } from '../../composables/useFormat'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LEmptyState from '../common/LEmptyState.vue'

defineProps({ events: { type: Array, default: () => [] } })
const { t } = useI18n()
</script>

<template>
  <div>
    <LPageHeader :eyebrow="t('brand')" :title="t('account.audit')" :description="t('account.auditLead')" />
    <LSectionCard flush>
      <ol v-if="events.length" class="ly-account-list ly-audit-timeline">
        <li
          v-for="(item, index) in events"
          :key="item.created_at + ':' + item.action + ':' + index"
          class="ly-audit-entry"
          :class="{ 'is-failure': item.result === 'FAILURE' }"
        >
          <span class="ly-audit-marker" aria-hidden="true"></span>
          <div class="ly-audit-copy">
            <h2>{{ t('events.' + item.action, item.action) }}</h2>
            <p>{{ formatDateTime(item.created_at) }}</p>
          </div>
          <LStatusBadge
            :tone="item.result === 'SUCCESS' ? 'jade' : item.result === 'FAILURE' ? 'rose' : 'slate'"
            size="sm"
            >{{ t('results.' + item.result, item.result) }}</LStatusBadge
          >
        </li>
      </ol>
      <LEmptyState v-else :title="t('account.auditEmpty')"
        ><template #icon
          ><el-icon aria-hidden="true"><Document /></el-icon></template
      ></LEmptyState>
    </LSectionCard>
  </div>
</template>

<style scoped>
.ly-audit-timeline {
  padding: 8px 24px;
}
.ly-audit-entry {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 18px;
  padding: 20px 0;
}
.ly-audit-entry:not(:last-child)::after {
  position: absolute;
  top: 33px;
  bottom: -27px;
  left: 4px;
  width: 1px;
  background: var(--ly-border-subtle);
  content: '';
}
.ly-audit-marker {
  z-index: 1;
  width: 9px;
  height: 9px;
  flex: 0 0 auto;
  border-radius: 50%;
  margin-top: 6px;
  background: var(--ly-success);
  box-shadow: 0 0 0 4px var(--ly-success-soft);
}
.ly-audit-entry.is-failure .ly-audit-marker {
  background: var(--ly-danger);
  box-shadow: 0 0 0 4px var(--ly-danger-soft);
}
.ly-audit-copy {
  min-width: 0;
  flex: 1;
}
.ly-audit-copy h2 {
  margin: 0 0 7px;
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}
.ly-audit-copy p {
  margin: 0;
  color: var(--ly-text-muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.ly-audit-entry > .ly-badge {
  flex: 0 0 auto;
}
@media (max-width: 600px) {
  .ly-audit-timeline {
    padding-inline: 20px;
  }
  .ly-audit-entry {
    gap: 12px;
  }
}
</style>
