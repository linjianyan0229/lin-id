<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Bell } from '@element-plus/icons-vue'
import LAnnouncementBar from './LAnnouncementBar.vue'

// Account toolbar entry for reviewing live workspace notices, including dismissed banners.
const { t } = useI18n()
const open = ref(false)
</script>

<template>
  <el-button
    class="ly-announcement-button"
    :aria-label="t('announcements.heading')"
    :title="t('announcements.heading')"
    aria-haspopup="dialog"
    @click="open = true"
  >
    <el-icon aria-hidden="true"><Bell /></el-icon>
    <span class="ly-announcement-label">{{ t('announcements.button') }}</span>
  </el-button>
  <el-dialog
    v-model="open"
    append-to-body
    destroy-on-close
    class="linyan-dialog ly-announcement-dialog"
    width="min(560px, 94vw)"
    :title="t('announcements.heading')"
  >
    <LAnnouncementBar placement="WORKSPACE" review />
  </el-dialog>
</template>

<style scoped>
:global(.ly-announcement-dialog .el-dialog__body) {
  max-height: min(64vh, 600px);
  overflow-y: auto;
  padding: clamp(14px, 4vw, 20px) clamp(14px, 4vw, 24px);
}
</style>
