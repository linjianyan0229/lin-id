<script setup>
defineProps({
  title: { type: String, default: '' },
  description: { type: String, default: '' },
  flush: Boolean,
})
</script>

<template>
  <section class="ly-section-card">
    <header v-if="title || description || $slots.extra" class="ly-section-card-header">
      <div class="ly-section-card-heading">
        <h2 v-if="title">{{ title }}</h2>
        <p v-if="description">{{ description }}</p>
      </div>
      <div v-if="$slots.extra" class="ly-section-card-extra">
        <slot name="extra" />
      </div>
    </header>
    <div class="ly-section-card-body" :class="{ flush }">
      <slot />
    </div>
    <footer v-if="$slots.footer" class="ly-section-card-footer">
      <slot name="footer" />
    </footer>
  </section>
</template>

<style scoped>
.ly-section-card {
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-lg);
  background: var(--ly-bg-surface);
  box-shadow: var(--ly-shadow-card);
}

.ly-section-card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  border-bottom: 1px solid var(--ly-border-subtle);
  padding: 18px 20px;
}

.ly-section-card-heading {
  min-width: 0;
}

.ly-section-card-heading h2 {
  margin: 0;
  color: var(--ly-text-primary);
  font-size: 15px;
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.ly-section-card-heading p {
  margin: 5px 0 0;
  color: var(--ly-text-secondary);
  font-size: 13px;
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.ly-section-card-extra {
  display: flex;
  flex: 0 0 auto;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
  max-width: 100%;
}

.ly-section-card-body {
  min-width: 0;
  padding: 20px;
}

.ly-section-card-body.flush {
  padding: 0;
}

.ly-section-card-footer {
  border-top: 1px solid var(--ly-border-subtle);
  padding: 14px 20px;
}

@media (max-width: 600px) {
  .ly-section-card-header {
    flex-wrap: wrap;
    padding: 16px;
  }

  .ly-section-card-extra {
    justify-content: flex-start;
  }

  .ly-section-card-body {
    padding: 16px;
  }

  .ly-section-card-body.flush {
    padding: 0;
  }

  .ly-section-card-footer {
    padding: 12px 16px;
  }
}
</style>
