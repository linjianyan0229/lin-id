<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Bell, Warning, Tools, CircleClose, Close } from '@element-plus/icons-vue'
import { useAnnouncements } from '../../composables/useAnnouncements'
import LEmptyState from './LEmptyState.vue'

// Expanded banners show inline text. Review mode also includes dismissed notices, read-only.
const props = defineProps({ placement: { type: String, required: true }, expanded: Boolean, review: Boolean })
const { t, locale } = useI18n()
const { activeItems, visibleItems, dismiss, state, refresh } = useAnnouncements(props.placement)
const items = computed(() => (props.review ? activeItems.value : visibleItems.value))
const icons = { INFO: Bell, WARNING: Warning, MAINTENANCE: Tools, CRITICAL: CircleClose }
const detail = ref(null),
  open = ref(false)
const text = (item, key) => item[key + (locale.value === 'zh-CN' ? 'Zh' : 'En')]
function view(item) {
  detail.value = item
  open.value = true
}
watch(visibleItems, (items) => {
  if (detail.value && !items.some((i) => i.id === detail.value.id && i.updatedAt === detail.value.updatedAt))
    open.value = false
})
</script>
<template>
  <section
    v-if="items.length"
    class="ly-announcements"
    :class="{ 'is-review': review }"
    :aria-label="t('announcements.heading')"
  >
    <article v-for="item in items" :key="item.id" class="ly-announcement" :class="item.level">
      <el-icon :aria-label="t('announcements.levels.' + item.level)" role="img"
        ><component :is="icons[item.level]"
      /></el-icon>
      <div>
        <strong
          ><small v-if="item.pinned">{{ t('announcements.pinned') }}</small
          >{{ text(item, 'title') }}</strong
        >
        <p v-if="expanded || review" class="ly-announcement-text">{{ text(item, 'content') }}</p>
      </div>
      <el-button v-if="!expanded && !review" link @click="view(item)">{{
        t('announcements.details')
      }}</el-button>
      <el-button
        v-if="item.dismissible && !review"
        link
        :aria-label="t('announcements.dismiss', { title: text(item, 'title') })"
        :icon="Close"
        @click="dismiss(item)"
      />
    </article>
    <el-dialog
      v-if="!expanded && !review"
      v-model="open"
      append-to-body
      class="linyan-dialog ly-announcement-detail"
      width="min(500px, 94vw)"
      :title="detail ? text(detail, 'title') : ''"
    >
      <p v-if="detail" class="ly-announcement-text">{{ text(detail, 'content') }}</p>
    </el-dialog>
  </section>
  <template v-else-if="review">
    <p v-if="state === 'loading'" role="status">{{ t('common.loading') }}</p>
    <LEmptyState v-else-if="state === 'failed'" :title="t('announcements.loadFailed')">
      <template #icon
        ><el-icon aria-hidden="true"><Warning /></el-icon
      ></template>
      <template #action
        ><el-button @click="refresh">{{ t('common.retry') }}</el-button></template
      >
    </LEmptyState>
    <LEmptyState v-else :title="t('announcements.noActive')">
      <template #icon
        ><el-icon aria-hidden="true"><Bell /></el-icon
      ></template>
    </LEmptyState>
  </template>
</template>
<style scoped>
.ly-announcements {
  display: grid;
  gap: 8px;
  margin-bottom: 18px;
  min-width: 0;
}
.ly-announcements.is-review {
  margin-bottom: 0;
  gap: 12px;
}
.ly-announcements.is-review .ly-announcement {
  padding: 16px;
  font-size: 14px;
  color: var(--ly-text-primary);
}
.ly-announcement {
  --notice: var(--ly-accent-hover);
  display: flex;
  align-items: flex-start;
  gap: 9px;
  border: 1px solid color-mix(in srgb, var(--notice) 28%, transparent);
  background: color-mix(in srgb, var(--notice) 7%, var(--ly-bg-surface));
  border-radius: var(--ly-radius-md);
  padding: 12px 14px;
  font-size: 13px;
  line-height: 22px;
  overflow-wrap: anywhere;
}
.ly-announcement.WARNING {
  --notice: var(--ly-warning);
}
.ly-announcement.CRITICAL {
  --notice: var(--ly-danger);
}
.ly-announcement.MAINTENANCE {
  --notice: var(--ly-text-secondary);
}
.ly-announcement > .el-icon {
  flex: none;
  font-size: 17px;
  margin-top: 2px;
  color: var(--notice);
}
.ly-announcement > div {
  min-width: 0;
  flex: 1;
}
small {
  margin-right: 8px;
  color: var(--notice);
  font-size: 11px;
}
.ly-announcement > .el-button {
  margin: 0;
  min-height: 22px;
  padding: 0;
  font-size: 12px;
  color: var(--notice);
}
.ly-announcement-text {
  white-space: pre-line;
  text-wrap: pretty;
  overflow-wrap: anywhere;
  margin: 6px 0 0;
  line-height: 1.7;
  color: var(--ly-text-secondary);
}
:global(.ly-announcement-detail .ly-announcement-text) {
  max-height: 60vh;
  overflow: auto;
}
</style>
