<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatDateTime } from '../../composables/useFormat'
const props = defineProps({ bars: { type: Array, required: true } })
const { t } = useI18n()
const selected = ref(0),
  active = ref(null)
function describe(bar) {
  return [
    formatDateTime(bar.start) + ' – ' + formatDateTime(bar.end),
    t('status.states.' + bar.status),
    t('status.samples', { count: bar.samples }),
    bar.avgLatencyMs == null ? '' : t('status.mean', { value: bar.avgLatencyMs }),
  ]
    .filter(Boolean)
    .join(' · ')
}
const descriptions = computed(() => props.bars.map(describe))
function move(event, index) {
  const next = Math.max(0, Math.min(props.bars.length - 1, index))
  event.currentTarget.parentElement.children[next].focus()
}
</script>
<template>
  <div class="uptime-track">
    <div class="uptime-bars" :style="{ '--bar-count': bars.length }" @mouseleave="active = null">
      <button
        v-for="(bar, index) in bars"
        :key="bar.start"
        type="button"
        :class="bar.status"
        :tabindex="index === Math.min(selected, bars.length - 1) ? 0 : -1"
        :aria-label="descriptions[index]"
        @mouseenter="active = index"
        @focus="selected = active = index"
        @click="active = index"
        @blur="active = null"
        @keydown.left.prevent="move($event, index - 1)"
        @keydown.right.prevent="move($event, index + 1)"
        @keydown.esc="active = null"
      />
    </div>
    <div v-if="active != null && bars[active]" class="bar-hint" role="tooltip">
      {{ descriptions[active] }}
    </div>
  </div>
</template>
<style scoped>
.uptime-track {
  position: relative;
  min-width: 0;
}
.uptime-bars {
  display: grid;
  grid-template-columns: repeat(var(--bar-count), minmax(0, 1fr));
  gap: clamp(2px, 0.36vw, 5px);
}
button {
  border: none;
  padding: 0;
  min-width: 0;
  height: 32px;
  border-radius: 4px;
  background: var(--ly-border-subtle);
  cursor: help;
  transition: transform var(--ly-dur-fast) var(--ly-ease);
}
button:hover,
button:focus-visible {
  transform: scaleY(1.16);
  outline: 2px solid var(--ly-text-secondary);
  outline-offset: 1px;
}
.OPERATIONAL {
  background: var(--ly-success);
}
.DEGRADED {
  background: var(--ly-warning);
}
.OUTAGE {
  background: var(--ly-danger);
}
.NOT_CONFIGURED {
  background: repeating-linear-gradient(
    135deg,
    var(--ly-border-strong) 0 2px,
    var(--ly-border-subtle) 2px 5px
  );
}
.bar-hint {
  position: absolute;
  bottom: calc(100% + 6px);
  right: 0;
  max-width: 100%;
  border: 1px solid var(--ly-border-strong);
  border-radius: var(--ly-radius-sm);
  background: var(--ly-bg-surface);
  color: var(--ly-text-primary);
  padding: 8px 12px;
  font-size: 12px;
  line-height: 1.5;
  box-shadow: var(--ly-shadow-float);
  font-variant-numeric: tabular-nums;
  pointer-events: none;
  z-index: 1;
}
@media (max-width: 600px) {
  .uptime-bars {
    gap: 2px;
  }
  button {
    height: 26px;
    border-radius: 2px;
  }
}
@media (prefers-reduced-motion: reduce) {
  button:hover,
  button:focus-visible {
    transform: none;
  }
}
</style>
