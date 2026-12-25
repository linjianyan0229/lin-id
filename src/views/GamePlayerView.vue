<script setup>
import { ref, computed, onBeforeUnmount, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { http, errorCode, postKeepalive } from '../api/http'
import { confirmAction } from '../components/common/ConfirmAction'
import GameExitBubble from '../components/games/GameExitBubble.vue'
import { useGame } from '../components/games/game'
const { t } = useI18n(),
  { name } = useGame()
const router = useRouter(),
  slug = encodeURIComponent(useRoute().params.slug)
const session = ref(null),
  error = ref(''),
  loaded = ref(false),
  frame = ref(null)
const sandbox = computed(
  () =>
    'allow-scripts allow-same-origin allow-forms allow-pointer-lock allow-popups allow-downloads' +
    (session.value?.allowModals ? ' allow-modals' : ''),
)
let ending = false,
  confirming = false,
  reason
function stop(why) {
  reason = reason || why
  if (frame.value) {
    frame.value.src = 'about:blank'
    frame.value.remove()
  }
  const game = session.value
  session.value = null
  if (game) postKeepalive('/games/' + slug + '/sessions/' + game.launchId + '/end', { reason })
}
function closed() {
  stop('WINDOW_CLOSED')
}
function restored(e) {
  if (e.persisted) router.replace('/games')
}
async function exit() {
  if (ending || confirming) return
  confirming = true
  const leave =
    !session.value?.confirmExit ||
    (await confirmAction(t('games.exitText'), { title: t('games.exit'), confirmText: t('games.exit') }))
  confirming = false
  if (!leave) return
  ending = true
  stop('USER_EXIT')
  await router.replace('/games')
}
function failed() {
  error.value = 'GAME_FRAME_BLOCKED'
  stop('IFRAME_ERROR')
}
onMounted(async () => {
  window.addEventListener('pagehide', closed)
  window.addEventListener('pageshow', restored)
  try {
    const { data } = await http.post('/games/' + slug + '/launch')
    session.value = data
    if (reason) stop(reason)
    else if (data.frameStatus === 'BLOCKED') failed()
  } catch (e) {
    error.value = errorCode(e)
  }
})
onBeforeUnmount(() => {
  window.removeEventListener('pagehide', closed)
  window.removeEventListener('pageshow', restored)
  closed()
})
</script>
<template>
  <section class="game-screen">
    <div :class="{ 'sr-only': loaded && !error }" class="game-message" role="status">
      <h1>{{ session ? name(session) : t('page.gamePlay') }}</h1>
      <p v-if="error">{{ t('errors.' + error) }} · {{ t('games.returnHint') }}</p>
      <p v-else-if="!loaded">{{ t('games.launching') }}</p>
    </div>
    <!-- Keep Vue's conditional anchor in the DOM while stop() synchronously detaches the frame. -->
    <div v-if="session" class="frame-host">
      <iframe
        ref="frame"
        class="ly-game-frame"
        :class="{ ready: loaded }"
        :src="session.embedUrl"
        :sandbox="sandbox"
        allow="fullscreen; gamepad; autoplay; clipboard-write"
        referrerpolicy="no-referrer"
        :title="name(session)"
        @load="loaded = true"
        @error="failed"
      />
    </div>
    <GameExitBubble @exit="exit" />
  </section>
</template>
<style scoped>
.game-screen {
  display: grid;
  place-items: center;
  height: 100%;
  background: var(--ly-bg-brand-panel);
}
.game-message {
  padding: 32px;
  text-align: center;
  overflow-wrap: anywhere;
  max-width: 100%;
}
.game-message p {
  color: var(--ly-game-glow);
}
.game-message:not(.sr-only)::before {
  content: '';
  display: inline-block;
  width: 30px;
  height: 30px;
  margin-bottom: 20px;
  border-radius: 32%;
  border: 2px solid var(--ly-game-glow);
  transform: rotate(45deg);
  box-shadow: 0 0 30px var(--ly-accent-border);
}
@media (prefers-reduced-motion: no-preference) {
  .game-message:not(.sr-only)::before {
    animation: glow 1.4s ease-in-out infinite alternate;
  }
}
@keyframes glow {
  to {
    transform: rotate(135deg) scale(0.8);
    opacity: 0.35;
  }
}
.sr-only {
  position: absolute;
  clip-path: inset(50%);
  width: 1px;
  height: 1px;
  overflow: hidden;
  padding: 0;
}
.frame-host {
  position: absolute;
  inset: 0;
}
.ly-game-frame {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  border: 0;
  opacity: 0;
}
.ly-game-frame.ready {
  opacity: 1;
}
</style>
