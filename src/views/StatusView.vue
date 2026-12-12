<script setup>
import { ref, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh, DataLine } from '@element-plus/icons-vue'
import { http } from '../api/http'
import { useAuth } from '../stores/auth'
import { useTask } from '../composables/useTask'
import { formatDateTime } from '../composables/useFormat'
import LSectionCard from '../components/common/LSectionCard.vue'
import LStatusBadge from '../components/common/LStatusBadge.vue'
import LAnnouncementBar from '../components/common/LAnnouncementBar.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
import StatusUptimeBars from '../components/status/StatusUptimeBars.vue'
import StatusLatencyChart from '../components/status/StatusLatencyChart.vue'
const { t, locale } = useI18n(),
  auth = useAuth()
const { busy, run, error } = useTask()
const report = ref(null),
  range = ref('24h')
const tones = { OPERATIONAL: 'jade', DEGRADED: 'amber', OUTAGE: 'rose' }
const bars = computed(() => report.value.components[0].bars)
const percent = (value) =>
  value == null
    ? '—'
    : new Intl.NumberFormat(locale.value, {
        style: 'percent',
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      }).format(value / 100)
function load(next = range.value, probe = false) {
  return run(async () => {
    const result = probe ? await http.post('/admin/status/check') : null
    report.value = (
      result && next === '24h' ? result : await http.get('/status', { params: { range: next } })
    ).data
    range.value = next
  })
}
onMounted(() => load())
</script>
<template>
  <div class="ly-status" :aria-busy="busy">
    <LSectionCard class="status-hero">
      <div class="hero-row">
        <div>
          <LStatusBadge v-if="report" :tone="tones[report.overallStatus] || 'slate'" pulse>{{
            t('status.overall.' + report.overallStatus)
          }}</LStatusBadge>
          <h1>{{ t('page.status') }}</h1>
          <span>{{ t('status.checked') }} · {{ formatDateTime(report?.checkedAt) }}</span>
        </div>
        <div class="uptime">
          <span>{{ t('status.uptime') }}</span><strong>{{ percent(report?.uptimePercent) }}</strong>
        </div>
      </div>
      <div class="controls">
        <div class="ranges">
          <el-button
            v-for="value in ['24h', '7d']"
            :key="value"
            :aria-pressed="value === range"
            :disabled="busy"
            @click="load(value)"
            >{{ t('status.ranges.' + value) }}</el-button
          >
        </div>
        <el-button class="secondary-button" :icon="Refresh" :loading="busy" @click="load()">{{
          t('status.refresh')
        }}</el-button>
        <el-button
          v-if="auth.user?.role === 'ADMIN'"
          class="primary-button"
          :icon="DataLine"
          :disabled="busy"
          @click="load(range, true)"
          >{{ t('status.check') }}</el-button
        >
      </div>
      <TaskNotice :error="error" />
    </LSectionCard>
    <LAnnouncementBar placement="STATUS" expanded />
    <el-skeleton v-if="!report && busy" animated :rows="8" />
    <template v-if="report">
      <LSectionCard :title="t('status.components')" :description="t('status.note')">
        <div v-for="part in report.components" :key="part.key" class="component-row">
          <div class="component-label">
            <strong>{{ t('status.names.' + part.key) }}</strong><LStatusBadge
              size="sm"
              :tone="tones[part.status] || 'slate'"
              >{{ t('status.states.' + part.status) }}</LStatusBadge
            >
          </div>
          <StatusUptimeBars :key="range" :bars="part.bars" />
          <span class="rate">{{ percent(part.uptimePercent) }}</span>
        </div>
      </LSectionCard>
      <LSectionCard :title="t('status.trend')"
        ><StatusLatencyChart
          :key="range + report.checkedAt"
          :series="report.latencySeries"
          :summary="report.latencySummary"
          :start="report.latencySeries.length > 1 ? report.latencySeries[0].at : bars[0].start"
          :end="report.checkedAt || bars.at(-1).end"
      /></LSectionCard>
    </template>
  </div>
</template>
<style scoped>
.ly-status {
  display: grid;
  gap: 18px;
  grid-template-columns: minmax(0, 1fr);
  font-variant-numeric: tabular-nums;
}
.ly-status :deep(.ly-announcements) {
  margin-bottom: 0;
}
.status-hero {
  background: linear-gradient(112deg, var(--ly-bg-surface) 40%, var(--ly-accent-soft)), var(--ly-bg-surface);
}
.hero-row,
.controls,
.ranges,
.component-label {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.hero-row {
  justify-content: space-between;
  padding: 6px 4px 22px;
  font-size: 12px;
  color: var(--ly-text-secondary);
}
h1 {
  color: var(--ly-text-primary);
  margin: 12px 0 6px;
  font-size: clamp(24px, 3vw, 32px);
}
.uptime {
  text-align: right;
}
.uptime strong {
  display: block;
  margin-top: 4px;
  font-size: clamp(28px, 4vw, 42px);
  letter-spacing: -0.04em;
  color: var(--ly-text-primary);
}
.ranges {
  border-radius: var(--ly-radius-pill);
  background: var(--ly-bg-subtle);
  padding: 4px;
  gap: 2px;
  margin-right: auto;
}
.controls .el-button {
  margin-left: 0;
}
.ranges .el-button {
  border: none;
  border-radius: var(--ly-radius-pill);
  background: transparent;
  font-size: 12px;
  padding: 7px 14px;
}
.ranges [aria-pressed='true'] {
  background: var(--ly-bg-surface);
  color: var(--ly-accent-hover);
  box-shadow: var(--ly-shadow-card);
}
.component-row {
  display: grid;
  align-items: center;
  grid-template-columns: minmax(210px, 28%) 1fr 76px;
  gap: 16px;
  font-size: 13px;
  padding: 16px 0;
}
.component-row:first-child {
  padding-top: 0;
}
.component-row:last-child {
  padding-bottom: 0;
}
.component-row + .component-row {
  border-top: 1px solid var(--ly-border-subtle);
}
.rate {
  text-align: right;
  font-family: var(--ly-font-mono);
  font-size: 12px;
}
@media (max-width: 720px) {
  .component-row {
    grid-template-columns: 1fr auto;
    gap: 12px;
  }
  .component-row .uptime-track {
    grid-row: 2;
    grid-column: 1/-1;
  }
  .component-label {
    gap: 6px;
  }
  .uptime {
    text-align: left;
  }
  .controls {
    gap: 7px;
  }
  .ranges .el-button {
    padding-inline: 10px;
  }
  .hero-row {
    align-items: flex-start;
    flex-direction: column;
    gap: 18px;
  }
  .uptime strong {
    display: inline;
    margin-left: 10px;
  }
  .controls .secondary-button {
    padding-inline: 11px;
  }
}
</style>
