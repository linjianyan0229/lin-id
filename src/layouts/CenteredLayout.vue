<script setup>
import { useI18n } from 'vue-i18n'
import { useAuth } from '../stores/auth'
import LBrandMark from '../components/common/LBrandMark.vue'
import LPreferences from '../components/common/LPreferences.vue'
import LLogoutButton from '../components/common/LLogoutButton.vue'

const { t } = useI18n()
const auth = useAuth()
</script>

<template>
  <div class="ly-centered-layout">
    <header class="ly-centered-toolbar">
      <router-link class="ly-brand-link" :to="auth.user ? '/account' : '/login'">
        <LBrandMark size="sm" /><span>{{ t('brand') }}</span>
      </router-link>
      <div class="ly-toolbar-actions">
        <LPreferences compact />
        <LLogoutButton v-if="auth.user" />
      </div>
    </header>
    <main id="main-content" class="ly-centered-main" tabindex="-1">
      <div class="ly-centered-content" :class="{ 'is-wide': $route.meta.wide }"><slot /></div>
    </main>
  </div>
</template>
