<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh } from '@element-plus/icons-vue'
import { errorCode, http } from '../../api/http'
import { formatDateTime } from '../../composables/useFormat'
import LSectionCard from '../common/LSectionCard.vue'
import LEmptyState from '../common/LEmptyState.vue'
import LAppIcon from '../common/LAppIcon.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import TaskNotice from '../common/TaskNotice.vue'
import '../../assets/styles/analytics.css'

// selectedClientId links the chart to grant cards. refreshKey reloads after a revocation.
const props = defineProps({
  selectedClientId: { type: String, default: '' },
  refreshKey: { type: Number, default: 0 },
})
const emit = defineEmits(['update:selectedClientId'])
const { t, locale } = useI18n()
const range = ref('30d')
const overview = ref(null)
const loading = ref(true)
const error = ref('')
const active = ref(null)
const chart = ref(null)
const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
let request

async function load() {
  request?.abort()
  const controller = new AbortController()
  request = controller
  loading.value = true
  error.value = ''
  active.value = null
  try {
    const { data } = await http.get('/account/grants/usage', {
      params: { range: range.value, clientId: props.selectedClientId, tz: timezone },
      signal: controller.signal,
    })
    if (!controller.signal.aborted) overview.value = data
  } catch (failure) {
    if (!controller.signal.aborted) error.value = errorCode(failure)
  } finally {
    if (request === controller) loading.value = false
  }
}
watch([range, () => props.selectedClientId, () => props.refreshKey], load, { immediate: true })
onBeforeUnmount(() => request?.abort())

const number = (value) => new Intl.NumberFormat(locale.value).format(value)
const date = (value) =>
  new Intl.DateTimeFormat(locale.value, { month: 'short', day: 'numeric' }).format(
    new Date(value + 'T12:00:00'),
  )
const maximum = computed(() => Math.max(3, ...overview.value.daily.map((day) => day.total)))
const step = computed(() => Math.ceil(maximum.value / 3))
const scale = computed(() => [0, step.value, step.value * 2, step.value * 3])
const barWidth = computed(() => 580 / overview.value.daily.length)
const height = (value) => (value / (step.value * 3)) * 144
const allAccesses = computed(() => overview.value.apps.reduce((total, app) => total + app.total, 0))
const share = (app) => (allAccesses.value ? app.total / allAccesses.value : 0)
const percent = (app) =>
  new Intl.NumberFormat(locale.value, {
    style: 'percent',
    maximumFractionDigits: 1,
  }).format(share(app))
const axisDays = computed(() => {
  const days = overview.value.daily
  return [days[0], days[Math.floor((days.length - 1) / 2)], days.at(-1)]
})
function reading(day) {
  return t('grantsUsage.reading', {
    count: day.total,
    date: date(day.date),
    total: number(day.total),
    tokens: number(day.tokenIssued),
    reads: number(day.userInfoReads),
  })
}
function select(clientId) {
  emit('update:selectedClientId', props.selectedClientId === clientId ? '' : clientId)
}
function move(event, index) {
  const offset = { ArrowLeft: -1, ArrowRight: 1 }[event.key]
  if (!offset) return
  event.preventDefault()
  const next = Math.max(0, Math.min(overview.value.daily.length - 1, index + offset))
  chart.value.querySelectorAll('.ly-usage-day')[next]?.focus()
}
</script>

<template>
  <LSectionCard
    class="ly-analytics ly-grant-usage"
    :title="t('grantsUsage.title')"
    :description="t('grantsUsage.lead')"
  >
    <div class="ly-analytics-controls">
      <div class="ly-analytics-ranges" role="group" :aria-label="t('grantsUsage.range')">
        <el-button
          v-for="value in ['7d', '30d', '90d']"
          :key="value"
          :aria-pressed="range === value"
          @click="range = value"
        >
          {{ t('grantsUsage.ranges.' + value) }}
        </el-button>
      </div>
      <el-button :loading="loading" :disabled="loading" :icon="Refresh" @click="load">{{
        t('grantsUsage.refresh')
      }}</el-button>
    </div>
    <div
      v-if="overview && (overview.apps.length >= 2 || selectedClientId)"
      class="ly-analytics-ranges ly-usage-apps"
      role="group"
      :aria-label="t('grantsUsage.appFilter')"
    >
      <el-button :aria-pressed="!selectedClientId" @click="emit('update:selectedClientId', '')">{{
        t('grantsUsage.allApps')
      }}</el-button>
      <el-button
        v-for="app in overview.apps"
        :key="app.clientId"
        :aria-pressed="selectedClientId === app.clientId"
        @click="select(app.clientId)"
        >{{ app.clientName }}</el-button
      >
    </div>
    <div :aria-busy="loading">
      <el-skeleton
        v-if="loading && !overview"
        class="ly-analytics-loading"
        :rows="6"
        animated
        :aria-label="t('common.loading')"
      />
      <template v-else-if="error">
        <TaskNotice :error="error" />
        <el-button @click="load">{{ t('common.retry') }}</el-button>
      </template>
      <template v-else-if="overview">
        <dl class="ly-analytics-kpis">
          <div>
            <dt>{{ t('grantsUsage.total') }}</dt>
            <dd data-testid="usage-total">{{ number(overview.summary.totalAccesses) }}</dd>
            <small>{{
              t('grantsUsage.breakdown', {
                tokens: number(overview.summary.tokenIssued),
                reads: number(overview.summary.userInfoReads),
              })
            }}</small>
          </div>
          <div>
            <dt>{{ t('grantsUsage.activeDays') }}</dt>
            <dd>{{ number(overview.summary.activeDays) }}</dd>
          </div>
          <div>
            <dt>{{ t(selectedClientId ? 'grantsUsage.lastAccess' : 'grantsUsage.topApp') }}</dt>
            <dd class="ly-analytics-text">
              {{
                selectedClientId
                  ? formatDateTime(overview.summary.lastAccessedAt)
                  : overview.summary.topClientName || '—'
              }}
            </dd>
          </div>
        </dl>
        <LEmptyState
          v-if="!overview.summary.totalAccesses"
          :title="t('grantsUsage.empty')"
          :description="t('grantsUsage.emptyHint')"
        />
        <template v-else>
          <svg
            ref="chart"
            class="ly-usage-chart"
            viewBox="0 0 640 190"
            role="group"
            :aria-label="t('grantsUsage.chartLabel')"
          >
            <g v-for="tick in scale" :key="tick" aria-hidden="true">
              <line
                x1="42"
                x2="626"
                :y1="160 - height(tick)"
                :y2="160 - height(tick)"
                class="ly-usage-grid"
              />
              <text x="34" :y="164 - height(tick)" text-anchor="end">{{ number(tick) }}</text>
            </g>
            <g
              v-for="(day, index) in overview.daily"
              :key="day.date"
              class="ly-usage-day"
              tabindex="0"
              role="button"
              :aria-label="reading(day)"
              :data-date="day.date"
              :data-total="day.total"
              @focus="active = day"
              @mouseenter="active = day"
              @click="active = day"
              @keydown="move($event, index)"
              @keydown.enter.prevent="active = day"
              @keydown.space.prevent="active = day"
            >
              <rect :x="44 + index * barWidth" y="12" :width="barWidth" height="150" fill="transparent" />
              <rect
                v-if="day.tokenIssued"
                class="ly-usage-token"
                :x="45 + index * barWidth"
                :y="160 - height(day.tokenIssued)"
                :width="Math.max(1, barWidth - 2)"
                :height="height(day.tokenIssued)"
                rx="2"
              />
              <rect
                v-if="day.userInfoReads"
                class="ly-usage-info"
                :x="45 + index * barWidth"
                :y="160 - height(day.total)"
                :width="Math.max(1, barWidth - 2)"
                :height="height(day.userInfoReads)"
                rx="2"
              />
              <rect
                v-if="!day.total"
                class="ly-usage-zero"
                :x="45 + index * barWidth"
                y="158"
                :width="Math.max(1, barWidth - 2)"
                height="2"
                rx="1"
              />
            </g>
            <text
              v-for="(day, index) in axisDays"
              :key="day.date"
              :x="[44, 334, 624][index]"
              y="184"
              :text-anchor="['start', 'middle', 'end'][index]"
            >
              {{ date(day.date) }}
            </text>
          </svg>
          <output class="ly-analytics-readout" aria-live="polite">{{
            active ? reading(active) : t('grantsUsage.explore')
          }}</output>
          <div class="ly-analytics-legend">
            <span><i class="ly-usage-token" />{{ t('grantsUsage.tokenIssued') }}</span>
            <span><i class="ly-usage-info" />{{ t('grantsUsage.userInfoReads') }}</span>
          </div>
        </template>
        <ul v-if="overview.apps.length" class="ly-usage-ranking" :aria-label="t('grantsUsage.ranking')">
          <li v-for="app in overview.apps" :key="app.clientId">
            <button
              type="button"
              :aria-pressed="selectedClientId === app.clientId"
              @click="select(app.clientId)"
            >
              <LAppIcon :src="app.iconUrl" :name="app.clientName" :size="24" />
              <span class="ly-usage-app-name"
                >{{ app.clientName }}
                <LStatusBadge v-if="!app.granted" size="sm">{{
                  t('grantsUsage.revoked')
                }}</LStatusBadge></span
              >
              <span class="ly-usage-count">{{ number(app.total) }} · {{ percent(app) }}</span>
              <span class="ly-usage-share" aria-hidden="true"
                ><i :style="{ width: share(app) * 100 + '%' }"
              /></span>
            </button>
          </li>
        </ul>
      </template>
    </div>
  </LSectionCard>
</template>

<style scoped>
.ly-usage-chart {
  display: block;
  width: 100%;
  min-width: 0;
}
.ly-usage-chart text {
  fill: var(--ly-text-muted);
  font-size: 10px;
}
.ly-usage-grid {
  stroke: var(--ly-border-strong);
  stroke-dasharray: 3 5;
}
.ly-usage-token {
  fill: var(--ly-accent);
  background: var(--ly-accent);
}
.ly-usage-info {
  fill: color-mix(in srgb, var(--ly-accent) 42%, var(--ly-bg-surface));
  background: color-mix(in srgb, var(--ly-accent) 42%, var(--ly-bg-surface));
}
.ly-usage-zero {
  fill: var(--ly-border-strong);
}
.ly-usage-day {
  cursor: crosshair;
}
.ly-usage-day:focus-visible {
  outline: 1px solid var(--ly-accent);
  outline-offset: 1px;
}
.ly-analytics-legend span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.ly-analytics-legend i {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 2px;
}
.ly-usage-ranking {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 250px), 1fr));
  gap: 10px;
  margin: 20px 0 0;
  padding: 0;
  list-style: none;
}
.ly-usage-ranking li {
  min-width: 0;
}
.ly-usage-ranking button {
  display: grid;
  width: 100%;
  grid-template-columns: 24px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  background: var(--ly-bg-surface);
  color: var(--ly-text-primary);
  text-align: start;
  font-size: 12px;
}
.ly-usage-ranking [aria-pressed='true'] {
  border-color: var(--ly-accent);
  background: var(--ly-accent-soft);
}
.ly-usage-app-name {
  min-width: 0;
  overflow-wrap: anywhere;
  line-height: 1.6;
}
.ly-usage-count {
  color: var(--ly-text-secondary);
  font-size: 11px;
}
.ly-usage-share {
  grid-column: 2 / -1;
  height: 4px;
  border-radius: 2px;
  background: var(--ly-bg-subtle);
  overflow: hidden;
}
.ly-usage-share i {
  display: block;
  height: 100%;
  background: var(--ly-accent);
}
</style>
