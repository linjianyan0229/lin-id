<script setup>
import { watch, ref, onBeforeUnmount } from 'vue'
import { useI18n } from 'vue-i18n'
import { Search } from '@element-plus/icons-vue'
defineProps({ items: { type: Array, required: true }, group: { type: String, required: true } })
const emit = defineEmits(['change'])
const { t } = useI18n()
const selected = ref('ALL'),
  query = ref('')
let timer
function submit(value = selected.value) {
  clearTimeout(timer)
  selected.value = value
  emit('change', value, query.value.trim())
}
watch(query, () => {
  clearTimeout(timer)
  timer = setTimeout(() => submit(), 300)
})
onBeforeUnmount(() => clearTimeout(timer))
</script>
<template>
  <div class="game-row filters">
    <div class="game-row">
      <button
        v-for="key in ['ALL', ...items]"
        :key="key"
        type="button"
        :aria-pressed="key === selected"
        @click="submit(key)"
      >
        {{ t(key === 'ALL' ? 'games.all' : 'games.' + group + '.' + key) }}
      </button>
    </div>
    <el-input
      v-model="query"
      :maxlength="120"
      :prefix-icon="Search"
      clearable
      :aria-label="t('games.search')"
      :placeholder="t('games.search')"
      @keyup.enter="submit()"
    />
  </div>
</template>
<style scoped>
.filters {
  justify-content: space-between;
  gap: 14px;
}
.filters .game-row {
  gap: 4px;
}
button {
  background: transparent;
  color: var(--ly-text-secondary);
  font-size: 13px;
  border: 1px solid transparent;
  padding: 8px 12px;
  border-radius: var(--ly-radius-pill);
}
button:hover {
  background: var(--ly-bg-hover);
}
button[aria-pressed='true'] {
  background: var(--ly-cta-bg);
  color: var(--ly-cta-text);
}
.el-input {
  max-width: 260px;
}
@media (max-width: 740px) {
  .el-input {
    max-width: 100%;
  }
}
</style>
