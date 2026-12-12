<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatDateTime } from '../../composables/useFormat'
import LEmptyState from '../common/LEmptyState.vue'
const props = defineProps({
  series: { type: Array, required: true },
  summary: { type: Object, required: true },
  start: { type: String, required: true },
  end: { type: String, required: true },
})
const { t } = useI18n()
const active = ref(null)
const scale = computed(() => Math.max(4, Math.ceil(Math.max(...props.series.map((p) => p.ms)) / 4) * 4))
const groups = computed(() => {
  const start = Date.parse(props.start),
    span = Math.max(1, Date.parse(props.end) - start)
  const lines = []
  for (const point of props.series) {
    const x = 10 + (620 * (Date.parse(point.at) - start)) / span,
      y = 162 - (144 * point.ms) / scale.value
    const previous = lines.at(-1)?.at(-1)
    if (!previous || Date.parse(point.at) - Date.parse(previous.at) > Math.max(120000, span / 30))
      lines.push([])
    lines.at(-1).push({ ...point, x, y })
  }
  return lines
})
const coords = (line) => line.map((p) => p.x + ',' + p.y).join(' ')
const reading = (point) => formatDateTime(point.at) + ' · ' + point.ms + ' ms'
</script>
<template>
  <LEmptyState v-if="!series.length" :title="t('status.states.NO_DATA')" />
  <div v-else class="latency-chart">
    <div class="metrics">
      <span v-for="key in ['currentMs', 'p50Ms', 'p95Ms']" :key="key"
        >{{ t('status.' + key) }} <strong>{{ summary[key] }} ms</strong></span
      >
    </div>
    <div class="chart-body">
      <div class="scale">
        <span v-for="n in [4, 3, 2, 1, 0]" :key="n">{{ (scale * n) / 4 }}</span>
      </div>
      <svg viewBox="0 0 640 180" role="group" :aria-label="t('status.trend')" @mouseleave="active = null">
        <defs>
          <linearGradient id="latency-fill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stop-color="var(--ly-accent)" stop-opacity=".3" />
            <stop offset="1" stop-color="var(--ly-accent)" stop-opacity=".01" />
          </linearGradient>
        </defs>
        <path
          v-for="i in [18, 54, 90, 126, 162]"
          :key="i"
          :d="'M10 ' + i + 'H630'"
          stroke="var(--ly-border-strong)"
          stroke-dasharray="4 5"
        />
        <g v-for="line in groups" :key="line[0].at">
          <polygon
            v-if="line.length > 1"
            :points="line[0].x + ',162 ' + coords(line) + ' ' + line.at(-1).x + ',162'"
            fill="url(#latency-fill)"
          />
          <polyline
            :points="coords(line)"
            stroke="var(--ly-accent)"
            stroke-width="2.5"
            fill="none"
            stroke-linejoin="round"
          />
          <circle
            v-for="p in line"
            :key="p.at"
            :cx="p.x"
            :cy="p.y"
            :r="active === p || line.length === 1 ? 5 : 3"
            tabindex="0"
            role="img"
            :aria-label="reading(p)"
            fill="var(--ly-accent)"
            stroke="transparent"
            stroke-width="7"
            @focus="active = p"
            @blur="active = null"
            @mouseenter="active = p"
            @click="active = p"
          />
        </g>
      </svg>
      <output v-if="active">{{ reading(active) }}</output>
    </div>
    <div class="axis">
      <span>{{ formatDateTime(start) }}</span><span>{{ formatDateTime(end) }}</span>
    </div>
  </div>
</template>
<style scoped>
.metrics,
.axis {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  color: var(--ly-text-secondary);
  font-size: 12px;
}
.metrics span {
  background: var(--ly-bg-subtle);
  border-radius: var(--ly-radius-pill);
  padding: 7px 12px;
}
strong {
  font-family: var(--ly-font-mono);
  color: var(--ly-text-primary);
  margin-left: 4px;
}
.chart-body {
  position: relative;
  display: flex;
  margin-top: 14px;
  gap: 8px;
}
svg {
  display: block;
  width: 100%;
  min-width: 0;
  color: var(--ly-accent);
}
circle {
  cursor: crosshair;
}
circle:focus-visible {
  outline: 2px solid currentColor;
}
.scale {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  margin-block: 0;
  align-items: flex-end;
  padding-block: calc(2.81% - 7px);
  line-height: 12px;
}
.scale,
.axis {
  font-variant-numeric: tabular-nums;
  color: var(--ly-text-muted);
  font-size: 11px;
}
.axis {
  justify-content: space-between;
}
output {
  position: absolute;
  top: 0;
  left: 50%;
  transform: translateX(-50%);
  width: max-content;
  max-width: 100%;
  padding: 6px 12px;
  border-radius: var(--ly-radius-sm);
  font-size: 12px;
  background: var(--ly-bg-subtle);
  pointer-events: none;
}
</style>
