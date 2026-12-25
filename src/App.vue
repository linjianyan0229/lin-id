<script setup>
import { computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useAuth } from './stores/auth'
import GamePlayerLayout from './layouts/GamePlayerLayout.vue'
import AuthLayout from './layouts/AuthLayout.vue'
import CenteredLayout from './layouts/CenteredLayout.vue'
import WorkspaceLayout from './layouts/WorkspaceLayout.vue'
import { syncLocale, useLocale } from './composables/useLocale'
import { useTheme } from './composables/useTheme'
const route = useRoute(),
  router = useRouter(),
  auth = useAuth(),
  { t } = useI18n(),
  { locale, elementLocale } = useLocale(),
  { startThemeSync, stopThemeSync } = useTheme()
const layouts = {
  game: GamePlayerLayout,
  auth: AuthLayout,
  centered: CenteredLayout,
  workspace: WorkspaceLayout,
}
const layout = computed(() => layouts[route.meta.layout] || CenteredLayout)
watch([locale, () => route.meta.titleKey], ([, titleKey]) => syncLocale(titleKey), { immediate: true })
function expired() {
  auth.user = null
  if (route.meta.auth) router.push('/login')
}
onMounted(async () => {
  startThemeSync()
  window.addEventListener('session-expired', expired)
  try {
    await auth.load()
  } catch {
    auth.user = null
  }
})
onBeforeUnmount(() => {
  stopThemeSync()
  window.removeEventListener('session-expired', expired)
})
</script>
<template>
  <el-config-provider :locale="elementLocale">
    <a v-if="route.meta.layout !== 'game'" class="ly-skip-link" href="#main-content">{{
      t('common.skipToContent')
    }}</a>
    <component :is="layout">
      <router-view v-slot="{ Component }">
        <transition name="page" mode="out-in">
          <component :is="Component" :key="route.fullPath" />
        </transition>
      </router-view>
    </component>
  </el-config-provider>
</template>
