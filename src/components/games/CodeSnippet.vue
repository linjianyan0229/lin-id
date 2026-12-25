<script setup>
import { ref, onBeforeUnmount } from 'vue'
import { useI18n } from 'vue-i18n'
import { CopyDocument, Check } from '@element-plus/icons-vue'
import TaskNotice from '../common/TaskNotice.vue'
const props = defineProps({
  title: { type: String, required: true },
  code: { type: String, required: true },
  language: { type: String, required: true },
})
const { t } = useI18n()
const copied = ref(false),
  failed = ref(false)
let timer
async function copy() {
  failed.value = false
  try {
    await navigator.clipboard.writeText(props.code)
    copied.value = true
    clearTimeout(timer)
    timer = setTimeout(() => (copied.value = false), 2000)
  } catch {
    failed.value = true
  }
}
onBeforeUnmount(() => clearTimeout(timer))
</script>
<template>
  <section class="snippet">
    <header class="game-row">
      <strong>{{ title }}</strong
      ><small>{{ language }}</small>
      <el-button link :aria-label="t('common.copy') + ' ' + title" @click="copy"
        ><el-icon><Check v-if="copied" /><CopyDocument v-else /></el-icon
        >{{ t(copied ? 'common.copied' : 'common.copy') }}</el-button
      >
    </header>
    <TaskNotice v-if="failed" error="CLIPBOARD_UNAVAILABLE" />
    <pre class="ly-mono" tabindex="0"><code>{{code}}</code></pre>
  </section>
</template>
<style scoped>
.snippet {
  min-width: 0;
  max-width: 100%;
  margin-block: 14px;
  overflow: hidden;
  border-radius: var(--ly-radius-md);
  border: 1px solid var(--ly-border-subtle);
  background: var(--ly-bg-subtle);
}
header {
  padding: 10px 16px;
  border-bottom: 1px solid var(--ly-border-subtle);
  font-size: 13px;
}
small {
  color: var(--ly-accent-hover);
  padding: 3px 7px;
  border-radius: var(--ly-radius-sm);
  background: var(--ly-accent-soft);
}
.el-button {
  margin-left: auto;
}
pre {
  overflow: auto;
  max-height: 480px;
  margin: 0;
  padding: 16px;
  line-height: 1.7;
  color: var(--ly-text-primary);
  font-size: 12px;
}
</style>
