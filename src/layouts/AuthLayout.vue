<script setup>
import { useI18n } from 'vue-i18n'
import LAnnouncementBar from '../components/common/LAnnouncementBar.vue'
import { ArrowRight, DataLine } from '@element-plus/icons-vue'
import { useAuth } from '../stores/auth'
import LBrandMark from '../components/common/LBrandMark.vue'
import LPreferences from '../components/common/LPreferences.vue'

const { t } = useI18n()
const auth = useAuth()
</script>

<template>
  <div class="ly-auth-layout">
    <aside class="ly-auth-brand" :aria-label="t('brand')">
      <svg class="ly-auth-grid" viewBox="0 0 640 900" fill="none" aria-hidden="true">
        <g stroke="currentColor" stroke-width="0.7">
          <path d="M80 0v900M240 0v900M400 0v900M560 0v900M0 180h640M0 360h640M0 540h640M0 720h640" />
          <path d="M0 580 580 0M60 900 640 320M80 540a240 240 0 0 1 480 0M560 360a240 240 0 0 1-480 0" />
        </g>
      </svg>
      <p class="ly-eyebrow ly-auth-identity">LINYAN · IDENTITY</p>
      <div class="ly-auth-brand-copy">
        <LBrandMark size="lg" tone="glow" />
        <h2>{{ t('brand') }}</h2>
        <p>{{ t('tagline') }}</p>
        <p class="ly-auth-lead">{{ t('auth.lead') }}</p>
      </div>
      <p class="ly-auth-protocol ly-mono">{{ t('auth.protocolBadge') }}</p>
    </aside>
    <div class="ly-auth-stage">
      <header class="ly-auth-toolbar">
        <router-link class="ly-brand-link ly-auth-mobile-brand" :to="auth.user ? '/account' : '/login'">
          <LBrandMark size="sm" tone="glow" /><span>{{ t('brand') }}</span>
        </router-link>
        <div class="ly-toolbar-actions">
          <LPreferences compact />
          <router-link
            v-if="auth.user"
            class="ly-account-return"
            to="/account"
            :aria-label="t('account.backToAccount')"
            :title="t('account.backToAccount')"
          >
            <span>{{ t('account.backToAccount') }}</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
        </div>
      </header>
      <main id="main-content" class="ly-auth-content" tabindex="-1">
        <div class="ly-auth-form-container"><LAnnouncementBar placement="AUTH" /><slot /></div>
      </main>
      <footer class="ly-layout-footer">
        © {{ new Date().getFullYear() }} {{ t('brand')
        }}<router-link class="ly-status-link" to="/status"
          ><el-icon aria-hidden="true"><DataLine /></el-icon>{{ t('page.status') }}</router-link
        >
        <router-link class="ly-status-link" to="/games">{{ t('page.games') }}</router-link>
      </footer>
    </div>
  </div>
</template>
