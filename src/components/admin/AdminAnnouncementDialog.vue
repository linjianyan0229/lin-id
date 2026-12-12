<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LSelect from '../common/LSelect.vue'
import TaskNotice from '../common/TaskNotice.vue'
const props = defineProps({ modelValue: Boolean, item: { type: Object, default: null } })
const emit = defineEmits(['update:modelValue', 'saved'])
const { t, locale } = useI18n()
const { busy, error, run } = useTask()
const form = ref({}),
  language = ref('Zh')
const options = (group, values) =>
  computed(() => values.map((value) => ({ value, label: t('announcements.' + group + '.' + value) })))
const levels = options('levels', ['INFO', 'WARNING', 'MAINTENANCE', 'CRITICAL'])
const placements = options('placements', ['ALL', 'AUTH', 'WORKSPACE', 'STATUS'])
const preview = (key) =>
  form.value[key + language.value]?.trim() ||
  form.value[key + (language.value === 'Zh' ? 'En' : 'Zh')]?.trim()
watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    language.value = locale.value === 'zh-CN' ? 'Zh' : 'En'
    error.value = ''
    const item = props.item
    form.value = {
      titleZh: '',
      titleEn: '',
      contentZh: '',
      contentEn: '',
      level: 'INFO',
      placement: 'ALL',
      pinned: false,
      dismissible: true,
      active: true,
      confirmed: false,
    }
    if (item) for (const key of Object.keys(form.value)) if (key !== 'confirmed') form.value[key] = item[key]
    for (const key of ['startsAt', 'endsAt']) form.value[key] = item?.[key] ? new Date(item[key]) : null
  },
)
async function save() {
  const data = form.value
  if (!['Zh', 'En'].some((lang) => data['title' + lang].trim() && data['content' + lang].trim())) {
    error.value = 'ANNOUNCEMENT_TEXT_REQUIRED'
    return
  }
  if (data.startsAt && data.endsAt && data.endsAt <= data.startsAt) {
    error.value = 'ANNOUNCEMENT_WINDOW_INVALID'
    return
  }
  // The pickers return local Date objects. JSON serializes them as UTC instants.
  const result = await run(() =>
    props.item
      ? http.put('/admin/announcements/' + props.item.id, data)
      : http.post('/admin/announcements', data),
  )
  if (result) {
    emit('update:modelValue', false)
    emit('saved')
  }
}
</script>
<template>
  <el-dialog
    :model-value="modelValue"
    class="linyan-dialog ly-announcement-dialog"
    top="5vh"
    width="min(600px, 94vw)"
    :title="t(item ? 'announcements.editTitle' : 'announcements.create')"
    :show-close="!busy"
    :close-on-press-escape="!busy"
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <form id="announcement-form" class="ly-admin-dialog-form" @submit.prevent="save">
      <el-tabs v-model="language"
        ><el-tab-pane name="Zh" :label="t('common.chinese')" /><el-tab-pane
          name="En"
          :label="t('common.english')"
      /></el-tabs>
      <p class="ly-admin-field-hint">{{ t('announcements.hint') }}</p>
      <fieldset class="ly-admin-dialog-fields" :disabled="busy">
        <label for="notice-title"
          >{{ t('announcements.title')
          }}<el-input id="notice-title" v-model="form['title' + language]" maxlength="160"
        /></label>
        <label for="notice-body"
          >{{ t('announcements.content')
          }}<el-input
            id="notice-body"
            v-model="form['content' + language]"
            type="textarea"
            :rows="3"
            maxlength="10000"
        /></label>
        <div class="notice-grid">
          <label
            >{{ t('announcements.level')
            }}<LSelect
              v-model="form.level"
              :disabled="busy"
              :label="t('announcements.level')"
              :options="levels"
          /></label>
          <label
            >{{ t('announcements.placement')
            }}<LSelect
              v-model="form.placement"
              :disabled="busy"
              :label="t('announcements.placement')"
              :options="placements"
          /></label>
          <label v-for="key in ['startsAt', 'endsAt']" :key="key"
            >{{ t('announcements.' + key)
            }}<el-date-picker
              v-model="form[key]"
              :disabled="busy"
              type="datetime"
              :aria-label="t('announcements.' + key)"
              :placeholder="t('announcements.unlimited')"
          /></label>
        </div>
        <div class="notice-switches">
          <label v-for="key in ['pinned', 'dismissible', 'active']" :key="key"
            >{{ t('announcements.' + key)
            }}<el-switch v-model="form[key]" :aria-label="t('announcements.' + key)" :disabled="busy"
          /></label>
        </div>
        <aside class="notice-preview" :class="form.level">
          <strong>{{ preview('title') || t('announcements.preview') }}</strong>
          <div>{{ preview('content') }}</div>
        </aside>
        <div class="ly-confirm-strip">
          <el-checkbox v-model="form.confirmed" :disabled="busy">{{ t('admin.confirm') }}</el-checkbox>
        </div>
      </fieldset>
    </form>
    <template #footer>
      <TaskNotice :error="error" />
      <el-button class="secondary-button" :disabled="busy" @click="emit('update:modelValue', false)">{{
        t('common.cancel')
      }}</el-button>
      <el-button
        form="announcement-form"
        native-type="submit"
        class="primary-button"
        :loading="busy"
        :disabled="!form.confirmed || busy"
        >{{ t('common.save') }}</el-button
      >
    </template>
  </el-dialog>
</template>
<style scoped>
:global(.ly-announcement-dialog .el-dialog__footer) {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 10px;
}
:global(.ly-announcement-dialog .el-dialog__footer .ly-notice) {
  flex-basis: 100%;
  margin: 0;
  text-align: start;
}
:global(.ly-announcement-dialog .el-dialog__body) {
  max-height: min(72vh, 680px, calc(90dvh - 168px));
  overflow-y: auto;
}
.notice-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 215px), 1fr));
  gap: 14px;
}
.notice-grid label {
  display: grid;
  gap: 7px;
  min-width: 0;
  font-size: 12px;
  font-weight: 600;
}
.notice-grid :deep(.el-date-editor) {
  width: 100%;
  min-width: 0;
}
.notice-switches,
.notice-switches label {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
  font-size: 12px;
}
.notice-switches {
  justify-content: space-between;
}
.notice-preview {
  --notice: var(--ly-accent);
  padding: 12px;
  border-radius: var(--ly-radius-md);
  border-left: 3px solid var(--notice);
  background: color-mix(in srgb, var(--notice) 8%, var(--ly-bg-surface));
  white-space: pre-line;
  overflow-wrap: anywhere;
  max-height: 140px;
  overflow: auto;
  font-size: 13px;
  line-height: 1.6;
}
.WARNING {
  --notice: var(--ly-warning);
}
.MAINTENANCE {
  --notice: var(--ly-text-muted);
}
.CRITICAL {
  --notice: var(--ly-danger);
}
.ly-admin-dialog-form :deep(.el-tabs__header) {
  margin: 0;
}
</style>
