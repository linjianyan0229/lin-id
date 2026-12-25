<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import {
  ArrowLeft,
  Bell,
  Compass,
  Trophy,
  DataLine,
  Document,
  Grid,
  Key,
  Lock,
  Monitor,
  Connection,
  Setting,
  User,
} from '@element-plus/icons-vue'
import { useAuth } from '../stores/auth'
import LBrandMark from '../components/common/LBrandMark.vue'
import LAnnouncementBar from '../components/common/LAnnouncementBar.vue'
import LAnnouncementButton from '../components/common/LAnnouncementButton.vue'
import LPreferences from '../components/common/LPreferences.vue'
import LLogoutButton from '../components/common/LLogoutButton.vue'

const route = useRoute()
const { t } = useI18n()
const auth = useAuth()
const isAdmin = computed(() => route.meta.workspace === 'admin')
const workspaceTitle = computed(() => t(isAdmin.value ? 'page.admin' : 'page.account'))
const section = computed(() =>
  String(route.meta.navSection || route.params.section || (isAdmin.value ? 'users' : 'overview')),
)
const accountLinks = [
  { key: 'overview', to: '/account', icon: Grid },
  { key: 'profile', to: '/account/profile', icon: User },
  { key: 'security', to: '/account/security', icon: Lock },
  { key: 'sessions', to: '/account/sessions', icon: Monitor },
  { key: 'apps', to: '/account/apps', icon: Connection },
  { key: 'games', to: '/games', icon: Compass },
  { key: 'grants', to: '/account/grants', icon: Key },
  { key: 'audit', to: '/account/audit', icon: Document },
]
const adminLinks = [
  { key: 'users', to: '/admin/users', icon: User },
  { key: 'applications', to: '/admin/applications', icon: Connection },
  { key: 'games', to: '/admin/games', icon: Trophy },
  { key: 'audit', to: '/admin/audit', icon: Document },
  { key: 'announcements', to: '/admin/announcements', icon: Bell },
  { key: 'settings', to: '/admin/settings', icon: Setting },
]
const links = computed(() => (isAdmin.value ? adminLinks : accountLinks))
const sectionTitle = computed(() =>
  links.value.some((item) => item.key === section.value)
    ? t((isAdmin.value ? 'admin.' : 'account.') + section.value)
    : workspaceTitle.value,
)
</script>

<template>
  <div class="ly-workspace-layout">
    <aside class="ly-sidebar">
      <router-link class="ly-sidebar-brand ly-brand-link" :to="isAdmin ? '/admin/users' : '/account'">
        <LBrandMark />
        <span class="ly-sidebar-brand-copy">
          <strong>{{ t('brand') }}</strong><small>{{ workspaceTitle }}</small>
        </span>
      </router-link>
      <nav class="ly-workspace-nav" :aria-label="workspaceTitle">
        <router-link
          v-for="item in links"
          :key="item.key"
          :to="item.to"
          class="ly-nav-link"
          :class="{ 'is-active': section === item.key }"
          :aria-current="section === item.key ? 'page' : undefined"
        >
          <el-icon aria-hidden="true"><component :is="item.icon" /></el-icon>
          <span>{{ t((isAdmin ? 'admin.' : 'account.') + item.key) }}</span>
        </router-link>
        <router-link
          v-if="isAdmin || auth.user?.role === 'ADMIN'"
          class="ly-nav-link ly-workspace-switch"
          :to="isAdmin ? '/account' : '/admin/users'"
        >
          <el-icon aria-hidden="true"><ArrowLeft v-if="isAdmin" /><Setting v-else /></el-icon>
          <span>{{ t(isAdmin ? 'account.backToAccount' : 'account.adminConsole') }}</span>
        </router-link>
        <router-link class="ly-nav-link" to="/status"
          ><el-icon aria-hidden="true"><DataLine /></el-icon><span>{{ t('page.status') }}</span></router-link
        >
      </nav>
      <div v-if="auth.user" class="ly-sidebar-user">
        <img :src="auth.user.avatar" :alt="t('account.avatar')" />
        <div class="ly-sidebar-user-copy">
          <strong :title="auth.user.nickname">{{ auth.user.nickname }}</strong>
          <small :title="auth.user.email">{{ auth.user.email }}</small>
        </div>
        <LLogoutButton icon-only />
      </div>
    </aside>
    <div class="ly-workspace-main">
      <header class="ly-workspace-toolbar">
        <router-link class="ly-brand-link ly-workspace-mobile-brand" to="/account">
          <LBrandMark size="sm" /><span>{{ t('brand') }}</span>
        </router-link>
        <nav class="ly-workspace-breadcrumb" :aria-label="t('common.breadcrumb')">
          <span>{{ workspaceTitle }}</span><span aria-hidden="true">/</span>
          <template v-if="route.meta.navSection"
            ><router-link to="/admin/games">{{ sectionTitle }}</router-link
            ><span aria-hidden="true">/</span></template
          >
          <span aria-current="page">{{ route.meta.navSection ? t(route.meta.titleKey) : sectionTitle }}</span>
        </nav>
        <div class="ly-toolbar-actions">
          <LAnnouncementButton v-if="!isAdmin" />
          <LPreferences compact />
          <LLogoutButton />
        </div>
      </header>
      <main id="main-content" class="ly-workspace-content" tabindex="-1">
        <LAnnouncementBar placement="WORKSPACE" /><slot />
      </main>
    </div>
  </div>
</template>
