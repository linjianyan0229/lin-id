<script setup>
import { computed, ref, onBeforeUnmount, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { VideoPlay, Clock, Compass } from '@element-plus/icons-vue'
import { http, errorCode } from '../api/http'
import { categories, useGame } from '../components/games/game'
import GameCover from '../components/games/GameCover.vue'
import GameCard from '../components/games/GameCard.vue'
import GameFilters from '../components/games/GameFilters.vue'
import LEmptyState from '../components/common/LEmptyState.vue'
import LAppIcon from '../components/common/LAppIcon.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
const { t } = useI18n()
const { name, summary, play, stats } = useGame()
const page = ref(1),
  category = ref('ALL'),
  q = ref(''),
  error = ref(''),
  loading = ref(true)
const result = ref({ items: [], recent: [], total: 0 })
const featured = computed(() => result.value.items.find((g) => g.featured && g.status === 'ACTIVE'))
let read
async function load() {
  read?.abort()
  const controller = new AbortController()
  read = controller
  loading.value = true
  error.value = ''
  try {
    const { data } = await http.get('/games', {
      params: { page: page.value, category: category.value, q: q.value },
      signal: read.signal,
    })
    if (!controller.signal.aborted) result.value = data
  } catch (e) {
    if (!controller.signal.aborted) error.value = errorCode(e)
  } finally {
    if (read === controller) loading.value = false
  }
}
watch([page, category, q], load, { immediate: true })
onBeforeUnmount(() => read?.abort())
function search(value, text) {
  category.value = value
  q.value = text
  page.value = 1
}
</script>
<template>
  <section class="game-stack">
    <header class="hero">
      <GameCover :name="featured ? name(featured) : t('brand')" :src="featured?.coverUrl" />
      <div class="copy">
        <h1>
          <el-icon><Compass /></el-icon>{{ t('page.games') }}
        </h1>
        <h2>{{ featured ? name(featured) : t('games.welcome') }}</h2>
        <p>{{ featured ? summary(featured) : t('games.lead') }}</p>
        <router-link v-if="featured" class="primary-button" :to="play(featured)"
          ><el-icon><VideoPlay /></el-icon>{{ t('games.start') }}</router-link
        >
      </div>
    </header>
    <section v-if="result.recent.length">
      <h2 class="game-row">
        <el-icon><Clock /></el-icon>{{ t('games.recent') }}
      </h2>
      <div class="recent">
        <article v-for="g in result.recent" :key="g.slug" class="panel">
          <LAppIcon :name="name(g)" :src="g.iconUrl" />
          <div>
            <router-link :to="'/games/' + g.slug">{{ name(g) }}</router-link
            ><small>{{ stats(g.binding) }}</small>
          </div>
          <router-link v-if="g.status === 'ACTIVE'" :to="play(g)" class="secondary-button">{{
            t('games.resume')
          }}</router-link>
          <span v-else>{{ t('games.status.MAINTENANCE') }}</span>
        </article>
      </div>
    </section>
    <GameFilters :items="categories" group="categories" @change="search" />
    <el-skeleton v-if="loading" animated :rows="5" :aria-label="t('common.loading')" />
    <div v-else-if="error">
      <TaskNotice :error="error" /><el-button @click="load">{{ t('common.retry') }}</el-button>
    </div>
    <div v-else-if="result.items.length" class="grid">
      <GameCard v-for="g in result.items" :key="g.slug" :game="g" />
    </div>
    <LEmptyState v-else :title="t('games.empty')" :description="t('games.emptyHint')" />
    <el-pagination
      v-if="result.total > 24"
      v-model:current-page="page"
      :page-size="24"
      :total="result.total"
      :pager-count="5"
      layout="prev,pager,next"
    />
  </section>
</template>
<style scoped>
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 300px), 1fr));
  gap: 20px;
}
.hero {
  display: grid;
  grid-template-columns: 45% 55%;
  background: var(--ly-bg-brand-panel);
  color: var(--ly-text-on-brand);
  border-radius: var(--ly-radius-xl);
  overflow: hidden;
}
.hero .game-cover {
  grid-area: 1/2;
  width: 100%;
  height: 100%;
  mask-image: linear-gradient(to right, transparent, black 35%);
  min-height: 268px;
  aspect-ratio: auto;
}
.copy {
  padding: clamp(24px, 4vw, 54px);
  grid-area: 1/1;
  align-self: center;
}
.copy h1 {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ly-game-glow);
  font-size: 15px;
  letter-spacing: 0.05em;
}
.copy h2 {
  font-size: clamp(26px, 3.3vw, 46px);
  margin: 16px 0 10px;
  letter-spacing: -0.03em;
}
.copy p {
  font-size: 14px;
  opacity: 0.85;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.copy .primary-button {
  background: var(--ly-game-glow);
  color: var(--ly-game-ink);
  margin-top: 6px;
}
.recent {
  display: flex;
  overflow-x: auto;
  gap: 14px;
  padding: 3px 3px 8px;
}
.recent article {
  display: flex;
  gap: 12px;
  align-items: center;
  padding: 16px;
  flex: 0 0 min(100%, 380px);
}
.recent article div {
  flex: 1;
  font-weight: 600;
}
small {
  display: block;
  margin-top: 6px;
  font-weight: 400;
  color: var(--ly-text-secondary);
}
@media (max-width: 680px) {
  .hero {
    display: flex;
    flex-direction: column;
  }
  .hero .game-cover {
    aspect-ratio: 2.4;
    min-height: 0;
    mask-image: linear-gradient(black 65%, transparent);
  }
  .copy {
    width: 100%;
    padding-top: 6px;
  }
  .recent article {
    padding: 12px;
    gap: 8px;
  }
}
</style>
