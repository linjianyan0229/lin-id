<script setup>
import { useI18n } from 'vue-i18n'
import { ArrowRight } from '@element-plus/icons-vue'
import LAppIcon from '../common/LAppIcon.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import GameCover from './GameCover.vue'
import { useGame } from './game'
defineProps({ game: { type: Object, required: true } })
const { t } = useI18n()
const { name, summary, stats } = useGame()
</script>
<template>
  <router-link class="game-card panel" :to="'/games/' + game.slug">
    <GameCover :name="name(game)" :src="game.coverUrl" />
    <div class="info">
      <div class="game-row">
        <LAppIcon :size="36" :src="game.iconUrl" :name="name(game)" />
        <h3>{{ name(game) }}</h3>
        <el-icon><ArrowRight /></el-icon>
      </div>
      <p class="muted">{{ summary(game) }}</p>
      <div class="game-row">
        <LStatusBadge size="sm">{{ t('games.categories.' + game.category) }}</LStatusBadge>
        <LStatusBadge v-if="game.status === 'MAINTENANCE'" tone="amber" size="sm">{{
          t('games.status.MAINTENANCE')
        }}</LStatusBadge>
        <LStatusBadge v-else-if="game.binding?.status === 'BOUND'" tone="jade" size="sm">{{
          t('games.bound')
        }}</LStatusBadge>
      </div>
      <small v-if="game.binding">{{ stats(game.binding) }}</small>
    </div>
  </router-link>
</template>
<style scoped>
.game-card {
  display: block;
  min-width: 0;
  overflow: hidden;
  color: inherit;
  transition:
    box-shadow var(--ly-dur-base),
    transform var(--ly-dur-base);
}
.game-card:hover {
  box-shadow: var(--ly-shadow-float);
  transform: translateY(-3px);
}
.info {
  padding: 18px;
  display: grid;
  gap: 12px;
}
h3 {
  margin: 0;
  flex: 1;
  font-size: 17px;
}
p {
  margin: 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  height: 3.4em;
}
small {
  color: var(--ly-text-secondary);
}
@media (prefers-reduced-motion: reduce) {
  .game-card:hover {
    transform: none;
  }
}
</style>
