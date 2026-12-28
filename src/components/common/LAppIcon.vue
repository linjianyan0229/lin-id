<script setup>
import { ref, watch } from 'vue'
const props = defineProps({
  src: { type: String, default: '' },
  name: { type: String, default: '' },
  size: { type: Number, default: 44 },
})
const failed = ref(false)
watch(
  () => props.src,
  () => {
    failed.value = false
  },
)
</script>
<template>
  <span class="ly-app-icon" :style="{ width: size + 'px', height: size + 'px' }" aria-hidden="true">
    <img v-if="src && !failed" :src="src" alt="" referrerpolicy="no-referrer" @error="failed = true" />
    <span v-else>{{ Array.from(name)[0]?.toUpperCase() || 'L' }}</span>
  </span>
</template>
<style scoped>
.ly-app-icon {
  display: inline-grid;
  flex: 0 0 auto;
  place-items: center;
  overflow: hidden;
  border: 1px solid var(--ly-accent-border);
  border-radius: var(--ly-radius-md);
  background: var(--ly-accent-soft);
  color: var(--ly-accent);
  font-weight: 600;
  font-size: 18px;
}
.ly-app-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
</style>
