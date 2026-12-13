<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Refresh } from '@element-plus/icons-vue'
import { errorCode, http } from '../../api/http'
import { formatDateTime } from '../../composables/useFormat'
import LSectionCard from '../common/LSectionCard.vue'
import TaskNotice from '../common/TaskNotice.vue'
import '../../assets/styles/analytics.css'

const { t, locale } = useI18n()
const mode = ref('calendar')
const metric = ref('active')
const range = ref('26w')
const overview = ref(null)
const loading = ref(true)
const error = ref('')
const active = ref(null)
const grid = ref(null)
const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
let request
const ranges = computed(() => (mode.value === 'calendar' ? ['12w', '26w', '52w'] : ['30d', '90d']))

async function load(refresh = false) {
  request?.abort()
  const controller = new AbortController()
  request = controller
  loading.value = true
  error.value = ''
  active.value = null
  try {
    const { data } = await http.get('/admin/analytics/user-heatmap', {
      params: { mode: mode.value, metric: metric.value, range: range.value, tz: timezone, refresh },
      signal: controller.signal,
    })
    if (!controller.signal.aborted) overview.value = data
  } catch (failure) {
    if (!controller.signal.aborted) error.value = errorCode(failure)
  } finally {
    if (request === controller) loading.value = false
  }
}
watch([mode, metric, range], () => load(), { immediate: true })
onBeforeUnmount(() => request?.abort())
function changeMode(value) {
  if (mode.value === value) return
  mode.value = value
  range.value = value === 'calendar' ? '26w' : '30d'
}
const number = (value) => new Intl.NumberFormat(locale.value).format(value)
const weekday = (value) => t('admin.heatmap.weekdays.' + value)
const hour = (value) => String(value).padStart(2, '0') + ':00'
const date = (value) =>
  new Intl.DateTimeFormat(locale.value, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    weekday: 'short',
  }).format(new Date(value + 'T12:00:00'))
const cells = computed(() => overview.value?.[mode.value] || [])
const months = computed(() => {
  const result = []
  let previous = ''
  for (let index = 0; index < cells.value.length; index += 7) {
    const value =
      cells.value.slice(index, index + 7).find((cell) => cell.date.slice(8) === '01') || cells.value[index]
    const month = value.date.slice(0, 7)
    if (month !== previous) {
      result.push({
        column: index / 7 + 1,
        label: new Intl.DateTimeFormat(locale.value, { month: 'short' }).format(
          new Date(value.date + 'T12:00:00'),
        ),
      })
      previous = month
    }
  }
  return result
})
const peak = computed(() => {
  const label = overview.value.summary.peakLabel
  if (!label) return '—'
  if (mode.value === 'calendar') return date(label)
  const [day, time] = label.split(' ')
  return weekday(day) + ' ' + time
})
function reading(cell) {
  const label =
    mode.value === 'calendar'
      ? date(cell.date)
      : weekday(cell.weekday) + ' ' + hour(cell.hour) + '–' + String(cell.hour).padStart(2, '0') + ':59'
  return t('admin.heatmap.reading', {
    label,
    metric: t('admin.heatmap.metrics.' + metric.value),
    value: t('admin.heatmap.values.' + metric.value, { value: number(cell.value) }),
  })
}
function move(event, index) {
  const offsets =
    mode.value === 'calendar'
      ? { ArrowLeft: -7, ArrowRight: 7, ArrowUp: -1, ArrowDown: 1 }
      : { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -24, ArrowDown: 24 }
  const offset = offsets[event.key]
  if (!offset) return
  event.preventDefault()
  const next = Math.max(0, Math.min(cells.value.length - 1, index + offset))
  grid.value.querySelectorAll('.ly-heatmap-cell')[next]?.focus({ preventScroll: true })
  grid.value
    .querySelectorAll('.ly-heatmap-cell')
    [next]?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}
function legend(level) {
  return level === 0
    ? t('admin.heatmap.zero')
    : t('admin.heatmap.level', {
        level: number(level),
        value: number(overview.value.thresholds[level - 1]),
      })
}
</script>

<template>
  <LSectionCard
    class="ly-analytics ly-user-heatmap"
    :title="t('admin.heatmap.title')"
    :description="t('admin.heatmap.lead')"
  >
    <div class="ly-analytics-controls">
      <div class="ly-analytics-ranges" role="group" :aria-label="t('admin.heatmap.mode')">
        <el-button
          v-for="value in ['calendar', 'weekly']"
          :key="value"
          :aria-pressed="mode === value"
          @click="changeMode(value)"
          >{{ t('admin.heatmap.modes.' + value) }}</el-button
        >
      </div>
      <el-button :icon="Refresh" :loading="loading" :disabled="loading" @click="load(true)">{{
        t('admin.heatmap.refresh')
      }}</el-button>
    </div>
    <div class="ly-analytics-controls">
      <div class="ly-analytics-ranges" role="group" :aria-label="t('admin.heatmap.metric')">
        <el-button
          v-for="value in ['active', 'new', 'logins']"
          :key="value"
          :aria-pressed="metric === value"
          @click="metric = value"
          >{{ t('admin.heatmap.metrics.' + value) }}</el-button
        >
      </div>
      <div class="ly-analytics-ranges" role="group" :aria-label="t('admin.heatmap.range')">
        <el-button
          v-for="value in ranges"
          :key="value"
          :aria-pressed="range === value"
          @click="range = value"
          >{{ t('admin.heatmap.ranges.' + value) }}</el-button
        >
      </div>
    </div>
    <div :aria-busy="loading">
      <el-skeleton
        v-if="loading"
        class="ly-analytics-loading"
        :rows="6"
        animated
        :aria-label="t('common.loading')"
      />
      <template v-else-if="error">
        <TaskNotice :error="error" />
        <el-button @click="load(true)">{{ t('common.retry') }}</el-button>
      </template>
      <template v-else-if="overview">
        <dl class="ly-analytics-kpis">
          <div>
            <dt>{{ t('admin.heatmap.totalUsers') }}</dt>
            <dd>{{ number(overview.summary.totalUsers) }}</dd>
            <small>{{
              t('admin.heatmap.verified', { count: number(overview.summary.verifiedUsers) })
            }}</small>
          </div>
          <div>
            <dt>{{ t('admin.heatmap.today.' + metric) }}</dt>
            <dd>{{ number(overview.summary.todayValue) }}</dd>
          </div>
          <div>
            <dt>{{ t('admin.heatmap.active30d') }}</dt>
            <dd>{{ number(overview.summary.activeUsers30d) }}</dd>
          </div>
          <div>
            <dt>{{ t('admin.heatmap.peak') }}</dt>
            <dd>{{ number(overview.summary.peakValue) }}</dd>
            <small>{{ peak }}</small>
          </div>
        </dl>
        <output class="ly-analytics-readout ly-heatmap-readout" aria-live="polite">{{
          active ? reading(active) : t('admin.heatmap.explore')
        }}</output>
        <div class="ly-heatmap-scroll" role="region" :aria-label="t('admin.heatmap.modes.' + mode)">
          <div class="ly-heatmap-layout" :class="mode">
            <div class="ly-heatmap-axis" aria-hidden="true">
              <template v-if="mode === 'calendar'">
                <span v-for="month in months" :key="month.column" :style="{ gridColumn: month.column }">{{
                  month.label
                }}</span>
              </template>
              <template v-else>
                <span
                  v-for="value in [0, 3, 6, 9, 12, 15, 18, 21]"
                  :key="value"
                  :style="{ gridColumn: value + 1 }"
                  >{{ hour(value) }}</span
                >
              </template>
            </div>
            <div class="ly-heatmap-days" aria-hidden="true">
              <span v-for="day in 7" :key="day">{{ mode === 'weekly' || day % 2 ? weekday(day) : '' }}</span>
            </div>
            <div
              ref="grid"
              class="ly-heatmap-grid"
              role="group"
              :aria-label="t('admin.heatmap.metrics.' + metric)"
            >
              <button
                v-for="(cell, index) in cells"
                :key="cell.date || cell.weekday + '-' + cell.hour"
                type="button"
                class="ly-heatmap-cell"
                :data-level="cell.level"
                :data-value="cell.value"
                :aria-label="reading(cell)"
                @mouseenter="active = cell"
                @focus="active = cell"
                @click="active = cell"
                @keydown="move($event, index)"
              />
            </div>
          </div>
        </div>
        <div class="ly-heatmap-footer">
          <div class="ly-analytics-legend ly-heatmap-meta">
            <span>{{ t('admin.heatmap.timezone', { zone: overview.timezone }) }}</span>
            <span>{{ t('admin.heatmap.updated', { date: formatDateTime(overview.generatedAt) }) }}</span>
          </div>
          <div class="ly-analytics-legend" :aria-label="t('admin.heatmap.legend')">
            <span>{{ t('admin.heatmap.less') }}</span>
            <span
              v-for="level in [0, 1, 2, 3, 4]"
              :key="level"
              class="ly-heatmap-swatch"
              :data-level="level"
              role="img"
              :aria-label="legend(level)"
              :title="legend(level)"
            />
            <span>{{ t('admin.heatmap.more') }}</span>
          </div>
        </div>
      </template>
    </div>
  </LSectionCard>
</template>

<style scoped>
.ly-user-heatmap {
  --heatmap-0: var(--ly-bg-subtle);
  --heatmap-1: color-mix(in srgb, var(--ly-accent) 22%, var(--ly-bg-surface));
  --heatmap-2: color-mix(in srgb, var(--ly-accent) 46%, var(--ly-bg-surface));
  --heatmap-3: color-mix(in srgb, var(--ly-accent) 74%, var(--ly-bg-surface));
  --heatmap-4: var(--ly-accent);
}
.ly-heatmap-scroll {
  overflow-x: auto;
  max-width: 100%;
  padding: 4px 3px 9px;
  overscroll-behavior-inline: contain;
}
.ly-heatmap-layout {
  display: grid;
  width: max-content;
  grid-template-columns: auto 1fr;
  gap: 8px;
}
.ly-heatmap-axis {
  grid-column: 2;
  display: grid;
  font-size: 10px;
  line-height: 18px;
  color: var(--ly-text-muted);
}
.calendar .ly-heatmap-axis {
  grid-auto-columns: 13px;
  column-gap: 3px;
}
.ly-heatmap-axis span {
  white-space: nowrap;
}
.ly-heatmap-days {
  display: grid;
  grid-template-rows: repeat(7, 13px);
  gap: 3px;
  color: var(--ly-text-muted);
  font-size: 10px;
  line-height: 13px;
  padding-right: 4px;
}
.ly-heatmap-grid {
  display: grid;
  gap: 3px;
}
.calendar .ly-heatmap-grid {
  grid-auto-flow: column;
  grid-template-rows: repeat(7, 13px);
  grid-auto-columns: 13px;
}
.weekly .ly-heatmap-grid,
.weekly .ly-heatmap-axis {
  grid-template-columns: repeat(24, 22px);
  column-gap: 3px;
}
.weekly .ly-heatmap-grid {
  grid-template-rows: repeat(7, 22px);
}
.weekly .ly-heatmap-days {
  grid-template-rows: repeat(7, 22px);
  line-height: 22px;
}
.ly-heatmap-cell,
.ly-heatmap-swatch {
  border: 1px solid var(--ly-border-subtle);
  border-radius: 3px;
  padding: 0;
}
.ly-heatmap-cell {
  display: block;
  width: 100%;
  height: 100%;
}
.ly-heatmap-cell:hover,
.ly-heatmap-cell:focus-visible {
  outline: 2px solid var(--ly-accent-hover);
  outline-offset: 1px;
}
.ly-heatmap-swatch {
  width: 13px;
  height: 13px;
}
[data-level='0'] {
  background: var(--heatmap-0);
}
[data-level='1'] {
  background: var(--heatmap-1);
}
[data-level='2'] {
  background: var(--heatmap-2);
}
[data-level='3'] {
  background: var(--heatmap-3);
}
[data-level='4'] {
  background: var(--heatmap-4);
}
.ly-heatmap-footer {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 16px;
}
.ly-heatmap-meta {
  overflow-wrap: anywhere;
}
</style>
