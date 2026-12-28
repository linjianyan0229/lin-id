<script setup>
import { ref, watch } from 'vue'
const props = defineProps({ src: { type: String, default: '' }, name: { type: String, required: true } })
const failed = ref(false)
watch(
  () => props.src,
  () => (failed.value = false),
)
</script>
<template>
  <div class="game-cover" aria-hidden="true">
    <img v-if="src && !failed" :src="src" alt="" referrerpolicy="no-referrer" @error="failed = true" />
    <template v-else>
      <svg viewBox="0 0 640 360" preserveAspectRatio="xMidYMid slice" fill="none">
        <g stroke="currentColor" stroke-width=".8">
          <ellipse
            v-for="i in 17"
            :key="i"
            cx="320"
            cy="180"
            :rx="104 + i * 13"
            :ry="90 + i * 4"
            :transform="'rotate(' + (i * 5 - 74) + ' 320 180)'"
            :opacity="0.55 - i * 0.024"
          />
          <path opacity=".3" d="M0 180H640M320 0V360M0 340 640 20M0 20 640 340" />
          <circle cx="162" cy="101" r="4" fill="currentColor" />
          <circle cx="555" cy="180" r="3" fill="currentColor" />
        </g>
      </svg>
      <strong>{{ Array.from(name)[0]?.toUpperCase() }}</strong>
    </template>
  </div>
</template>
<style scoped>
.game-cover {
  position: relative;
  display: grid;
  place-items: center;
  overflow: hidden;
  aspect-ratio: 16/9;
  container-type: inline-size;
  background:
    radial-gradient(ellipse at center, var(--ly-accent-border), transparent 68%), var(--ly-bg-brand-panel);
  color: var(--ly-game-glow);
}
.game-cover img,
.game-cover svg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.game-cover strong {
  display: grid;
  place-items: center;
  width: 21%;
  aspect-ratio: 1;
  transform: rotate(-12deg);
  border-radius: 32%;
  border: 1px solid currentColor;
  background: var(--ly-bg-brand-panel);
  box-shadow: 0 0 54px var(--ly-accent-border);
  font-size: 11cqw;
  text-shadow: 0 0 18px currentColor;
}
</style>
