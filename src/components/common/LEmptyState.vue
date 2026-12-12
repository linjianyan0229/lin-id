<script setup>
import { Document } from '@element-plus/icons-vue'

defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' },
})
</script>

<template>
  <section class="ly-empty-state" role="status">
    <div class="ly-empty-state-icon">
      <slot name="icon">
        <el-icon aria-hidden="true"><Document /></el-icon>
      </slot>
    </div>
    <slot name="heading"
      ><h2>{{ title }}</h2></slot
    >
    <p v-if="description">{{ description }}</p>
    <div v-if="$slots.action" class="ly-empty-state-action">
      <slot name="action" />
    </div>
  </section>
</template>

<style scoped>
.ly-empty-state {
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 36px 20px;
  text-align: center;
}

.ly-empty-state-icon {
  display: grid;
  width: 48px;
  height: 48px;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid var(--ly-accent-border);
  border-radius: 50%;
  margin-bottom: 16px;
  background: var(--ly-accent-soft);
  color: var(--ly-accent);
  font-size: 21px;
}

.ly-empty-state h2 {
  margin: 0;
  color: var(--ly-text-primary);
  font-size: 15px;
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.ly-empty-state p {
  max-width: 56ch;
  margin: 7px 0 0;
  color: var(--ly-text-secondary);
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.ly-empty-state-action {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
  margin-top: 18px;
  max-width: 100%;
}
</style>
