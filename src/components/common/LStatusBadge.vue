<script setup>
defineProps({
  tone: {
    type: String,
    default: 'slate',
    validator: (value) => ['jade', 'amber', 'rose', 'slate'].includes(value),
  },
  pulse: Boolean,
  size: { type: String, default: 'md', validator: (value) => ['sm', 'md'].includes(value) },
})
</script>

<template>
  <span class="ly-badge" :class="[tone, size]">
    <span class="ly-badge-dot" :class="{ pulse }" aria-hidden="true" />
    <slot />
  </span>
</template>

<style scoped>
.ly-badge {
  display: inline-flex;
  max-width: 100%;
  align-items: center;
  gap: 7px;
  border: 1px solid;
  border-radius: var(--ly-radius-pill);
  font-weight: 600;
  line-height: 1.35;
  overflow-wrap: anywhere;
}

.sm {
  min-height: 22px;
  padding: 2px 8px;
  font-size: 11px;
}

.md {
  min-height: 26px;
  padding: 3px 10px;
  font-size: 12px;
}

.ly-badge-dot {
  width: 6px;
  height: 6px;
  flex: 0 0 auto;
  border-radius: 50%;
  background: currentColor;
}

.ly-badge-dot.pulse {
  animation: ly-badge-pulse 1.8s ease-out infinite;
}

.jade {
  border-color: color-mix(in srgb, var(--ly-success) 26%, transparent);
  background: var(--ly-success-soft);
  color: var(--ly-success);
}

.amber {
  border-color: color-mix(in srgb, var(--ly-warning) 28%, transparent);
  background: var(--ly-warning-soft);
  color: var(--ly-warning);
}

.rose {
  border-color: color-mix(in srgb, var(--ly-danger) 26%, transparent);
  background: var(--ly-danger-soft);
  color: var(--ly-danger);
}

.slate {
  border-color: var(--ly-border-subtle);
  background: var(--ly-bg-subtle);
  color: var(--ly-text-secondary);
}

@keyframes ly-badge-pulse {
  0%,
  100% {
    box-shadow: 0 0 0 0 currentColor;
  }

  55% {
    box-shadow: 0 0 0 4px transparent;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ly-badge-dot.pulse {
    animation: none;
  }
}
</style>
