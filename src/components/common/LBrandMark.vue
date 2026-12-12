<script setup>
defineProps({
  size: { type: String, default: 'md', validator: (value) => ['sm', 'md', 'lg'].includes(value) },
  tone: { type: String, default: 'auto', validator: (value) => ['auto', 'light', 'glow'].includes(value) },
})
</script>

<template>
  <svg
    class="ly-brand-mark"
    :class="[`size-${size}`, `tone-${tone}`]"
    viewBox="0 0 40 40"
    fill="none"
    aria-hidden="true"
  >
    <path class="mark-outer" d="M7 12 15 4v24h20l-8 8H7V12Z" />
    <path class="mark-inner" d="M11 8v24h20" />
  </svg>
</template>

<style scoped>
.ly-brand-mark {
  display: inline-block;
  flex: 0 0 auto;
  color: var(--ly-text-primary);
  overflow: visible;
}

.size-sm {
  width: 28px;
  height: 28px;
}

.size-md {
  width: 40px;
  height: 40px;
}

.size-lg {
  width: 64px;
  height: 64px;
}

.mark-outer,
.mark-inner {
  stroke: currentColor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.5;
}

.mark-inner {
  opacity: 0.72;
}

.tone-light {
  color: var(--ly-text-on-brand);
}

.tone-glow {
  color: var(--ly-accent);
  filter: drop-shadow(0 0 5px color-mix(in srgb, var(--ly-accent) 38%, transparent));
}
</style>
