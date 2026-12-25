<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { SwitchButton } from '@element-plus/icons-vue'

const emit = defineEmits(['exit'])
const { t } = useI18n()
const storage = 'linyan-game-bubble-pos'
const bubble = ref(null),
  left = ref(false),
  dragging = ref(false),
  offset = ref({ x: 0, y: 0 })
let fraction = 0.24,
  press,
  ignoreClick = false
const clamp = (v, max) => Math.max(0, Math.min(v, max))
function bounds() {
  const el = bubble.value
  return {
    x: el.parentElement.clientWidth - el.offsetWidth,
    y: el.parentElement.clientHeight - el.offsetHeight,
  }
}
function snap() {
  const max = bounds()
  offset.value = { x: left.value ? 0 : max.x, y: max.y * fraction }
}
function down(e) {
  if (!e.isPrimary || e.button !== 0) return
  ignoreClick = false
  press = { id: e.pointerId, x: e.clientX, y: e.clientY, start: offset.value }
  e.currentTarget.setPointerCapture(e.pointerId)
}
function move(e) {
  if (press?.id !== e.pointerId) return
  const dx = e.clientX - press.x,
    dy = e.clientY - press.y
  if (!dragging.value && Math.hypot(dx, dy) < 6) return
  dragging.value = true
  const max = bounds()
  offset.value = { x: clamp(press.start.x + dx, max.x), y: clamp(press.start.y + dy, max.y) }
}
function up(e) {
  if (press?.id !== e.pointerId) return
  if (e.type === 'pointerup') move(e)
  press = null
  if (!dragging.value) return
  ignoreClick = true
  dragging.value = false
  const max = bounds()
  left.value = offset.value.x < max.x / 2
  fraction = offset.value.y / Math.max(1, max.y)
  snap()
  try {
    localStorage.setItem(storage, JSON.stringify({ left: left.value, fraction }))
  } catch {
    /* storage may be disabled */
  }
}
function click(e) {
  if (!e.detail || !ignoreClick) emit('exit')
  ignoreClick = false
}
onMounted(() => {
  try {
    const saved = JSON.parse(localStorage.getItem(storage))
    if (saved && Number.isFinite(saved.fraction)) {
      fraction = clamp(saved.fraction, 1)
      left.value = !!saved.left
    }
  } catch {
    /* ignore damaged positions */
  }
  snap()
  window.addEventListener('resize', snap)
})
onBeforeUnmount(() => window.removeEventListener('resize', snap))
</script>
<template>
  <div class="bubble-track">
    <button
      ref="bubble"
      type="button"
      class="ly-game-exit-bubble"
      :class="{ left, dragging }"
      :aria-label="t('games.exit')"
      :style="{ transform: 'translate3d(' + offset.x + 'px,' + offset.y + 'px,0)' }"
      @pointerdown="down"
      @pointermove="move"
      @pointerup="up"
      @pointercancel="up"
      @lostpointercapture="up"
      @click="click"
    >
      <el-icon><SwitchButton /></el-icon><span>{{ t('games.exit') }}</span>
    </button>
  </div>
</template>
<style scoped>
.bubble-track {
  position: fixed;
  inset: calc(16px + env(safe-area-inset-top)) calc(16px + env(safe-area-inset-right))
    calc(16px + env(safe-area-inset-bottom)) calc(16px + env(safe-area-inset-left));
  pointer-events: none;
  z-index: var(--ly-z-sticky);
}
.ly-game-exit-bubble {
  --glass: rgb(10 16 24 / 72%);
  position: absolute;
  top: 0;
  left: 0;
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  touch-action: none;
  pointer-events: auto;
  user-select: none;
  border-radius: 50%;
  background: var(--glass);
  border: 1px solid rgb(45 212 191 / 42%);
  backdrop-filter: blur(12px);
  color: var(--ly-game-glow);
  box-shadow: var(--ly-shadow-float);
  font-size: 22px;
  transition: transform var(--ly-dur-base) var(--ly-ease);
}
.ly-game-exit-bubble.dragging {
  cursor: grabbing;
  transition: none;
}
span {
  position: absolute;
  right: calc(100% + 8px);
  padding: 6px 10px;
  border-radius: var(--ly-radius-pill);
  white-space: nowrap;
  background: var(--glass);
  color: var(--ly-text-on-brand);
  font-size: 12px;
  pointer-events: none;
  opacity: 0;
  transform: scale(0.94);
  transition: all var(--ly-dur-fast);
}
.left span {
  left: calc(100% + 8px);
  right: auto;
}
button:not(.dragging):is(:hover, :focus-visible) span {
  opacity: 1;
  transform: none;
}
@media (max-width: 600px) {
  .ly-game-exit-bubble {
    width: 44px;
    height: 44px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .ly-game-exit-bubble,
  span {
    transition: none;
  }
}
</style>
