<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ArrowLeft, VideoPlay, Lock } from '@element-plus/icons-vue'
import { http } from '../api/http'
import { useTask } from '../composables/useTask'
import { useGame } from '../components/games/game'
import GameCover from '../components/games/GameCover.vue'
import LSectionCard from '../components/common/LSectionCard.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
const { name, summary, stats, play } = useGame()
const { t } = useI18n(),
  game = ref(null),
  slug = useRoute().params.slug
const { busy, error, run } = useTask()
function load() {
  run(async () => (game.value = (await http.get('/games/' + encodeURIComponent(slug))).data))
}
onMounted(load)
</script>
<template>
  <section class="game-stack">
    <nav>
      <router-link class="game-row" to="/games"
        ><el-icon><ArrowLeft /></el-icon>{{ t('page.games') }}</router-link
      >
    </nav>
    <div class="detail">
      <GameCover v-if="game" :name="name(game)" :src="game.coverUrl" />
      <div>
        <p v-if="game" class="ly-eyebrow">{{ t('games.categories.' + game.category) }}</p>
        <h1>{{ game ? name(game) : t('page.gameDetail') }}</h1>
        <el-skeleton v-if="busy" animated :rows="3" />
        <template v-else-if="error"
          ><TaskNotice :error="error" /><el-button @click="load">{{ t('common.retry') }}</el-button></template
        >
        <template v-else-if="game">
          <p class="muted">{{ summary(game) }}</p>
          <button v-if="game.status === 'MAINTENANCE'" class="primary-button" disabled>
            {{ t('games.status.MAINTENANCE') }}
          </button>
          <TaskNotice v-else-if="game.frameStatus === 'BLOCKED'" error="GAME_FRAME_BLOCKED" />
          <router-link v-else class="primary-button" :to="play(game)"
            ><el-icon><VideoPlay /></el-icon>{{ t('games.start') }}</router-link
          >
        </template>
      </div>
    </div>
    <div v-if="game" class="info">
      <LSectionCard :title="t('games.binding')">
        <template v-if="game.binding?.status === 'BOUND'">
          <p>
            {{ t('games.bound') }} ·
            <code>{{ game.binding.playerOpenId.slice(0, 8) }}…{{ game.binding.playerOpenId.slice(-4) }}</code>
          </p>
          <strong>{{ stats(game.binding) }}</strong>
        </template>
        <p v-else>{{ t('games.first') }}</p>
      </LSectionCard>
      <LSectionCard :title="t('games.privacy')">
        <p>
          <el-icon><Lock /></el-icon> {{ t('games.profile') }}
          {{ t(game.shareEmail ? 'games.email' : 'games.noEmail') }}
        </p>
        <small v-if="game.requireVerifiedEmail">{{ t('games.verified') }}</small>
      </LSectionCard>
    </div>
  </section>
</template>
<style scoped>
.detail,
.info {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
  gap: 28px;
  align-items: center;
}
.detail .game-cover {
  border-radius: var(--ly-radius-xl);
}
.detail h1 {
  font-size: clamp(28px, 4vw, 48px);
}
.info {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: stretch;
  color: var(--ly-text-secondary);
  font-size: 14px;
}
.info p:last-child {
  margin: 0;
}
@media (max-width: 740px) {
  .detail,
  .info {
    grid-template-columns: 100%;
    gap: 16px;
  }
}
</style>
