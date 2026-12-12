<script setup>
defineProps({
  eyebrow: { type: String, default: '' },
  title: { type: String, required: true },
  description: { type: String, default: '' },
})
</script>

<template>
  <header class="ly-page-header">
    <div class="ly-page-header-copy">
      <p v-if="eyebrow" class="ly-eyebrow">{{ eyebrow }}</p>
      <h1>{{ title }}</h1>
      <p v-if="description" class="ly-page-header-description">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="ly-page-header-actions">
      <slot name="actions" />
    </div>
  </header>
</template>

<style scoped>
.ly-page-header {
  display: flex;
  min-width: 0;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
}

.ly-page-header-copy {
  min-width: 0;
}

.ly-page-header-copy h1 {
  margin-bottom: 8px;
  overflow-wrap: anywhere;
}

.ly-page-header-copy .ly-eyebrow {
  margin-bottom: 8px;
}

.ly-page-header-description {
  max-width: 68ch;
  margin-bottom: 0;
  color: var(--ly-text-secondary);
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.ly-page-header-actions {
  display: flex;
  flex: 0 0 auto;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  max-width: 100%;
}

@media (max-width: 600px) {
  .ly-page-header {
    flex-direction: column;
    gap: 12px;
  }

  .ly-page-header-actions {
    width: 100%;
    justify-content: flex-start;
  }
}
</style>
