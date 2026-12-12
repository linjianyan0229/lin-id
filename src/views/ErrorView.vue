<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ArrowLeft, CircleClose, Lock } from '@element-plus/icons-vue'
import LPageHeader from '../components/common/LPageHeader.vue'
import LSectionCard from '../components/common/LSectionCard.vue'

const route = useRoute()
const router = useRouter()
const { t } = useI18n()
const forbidden = computed(() => route.path === '/forbidden')
function goBack() {
  if (router.options.history.state.back) router.back()
  else router.push('/account')
}
</script>

<template>
  <LSectionCard class="ly-error-panel">
    <div class="ly-error-code" :class="{ 'is-forbidden': forbidden }" aria-hidden="true">
      <span>{{ forbidden ? '403' : '404' }}</span>
      <el-icon><Lock v-if="forbidden" /><CircleClose v-else /></el-icon>
    </div>
    <LPageHeader
      :eyebrow="t('brand')"
      :title="t(forbidden ? 'page.forbidden' : 'page.notFound')"
      :description="t(forbidden ? 'page.forbiddenLead' : 'page.notFoundLead')"
    />
    <div class="ly-error-actions">
      <router-link class="primary-button" to="/account">{{ t('common.backHome') }}</router-link>
      <el-button class="secondary-button" @click="goBack">
        <el-icon aria-hidden="true"><ArrowLeft /></el-icon>{{ t('common.goBack') }}
      </el-button>
    </div>
  </LSectionCard>
</template>

<style scoped>
.ly-error-panel {
  width: min(100%, 620px);
  margin: 32px auto;
}
.ly-error-panel :deep(.ly-section-card-body) {
  padding: clamp(24px, 5vw, 44px);
}
.ly-error-code {
  display: flex;
  align-items: center;
  gap: 13px;
  margin-bottom: 23px;
  color: var(--ly-danger);
}
.ly-error-code.is-forbidden {
  color: var(--ly-warning);
}
.ly-error-code > span {
  font-family: var(--ly-font-mono);
  font-size: clamp(64px, 10vw, 84px);
  font-variant-numeric: tabular-nums;
  font-weight: 650;
}
.ly-error-code > .el-icon {
  width: 54px;
  height: 54px;
  flex: 0 0 auto;
  border: 1px solid color-mix(in srgb, currentColor 28%, transparent);
  border-radius: 50%;
  background: color-mix(in srgb, currentColor 10%, transparent);
  color: currentColor;
  font-size: 23px;
}
.ly-error-panel :deep(.ly-page-header) {
  margin-bottom: 25px;
}
.ly-error-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.ly-error-actions .el-button {
  margin: 0;
}
@media (max-width: 480px) {
  .ly-error-actions {
    flex-direction: column;
  }
  .ly-error-actions > * {
    width: 100%;
  }
}
</style>
