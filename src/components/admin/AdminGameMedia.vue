<script setup>
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { Link, Picture } from '@element-plus/icons-vue'
import { validMediaUrl } from '../games/game'

const props = defineProps({
  kind: { type: String, required: true },
  src: { type: String, default: '' },
  disabled: Boolean,
})
const emit = defineEmits(['error'])
// Undefined keeps the saved image. A file or URL replaces it, and an empty string removes it.
const change = defineModel({ type: [File, String] })
const { t } = useI18n()
const label = (key) => t('admin.gamesUi.' + key)
const source = computed(() => change.value ?? props.src)
const url = computed(() => {
  if (source.value instanceof File || (change.value == null && props.src.startsWith('/'))) return ''
  return source.value
})
const invalid = computed(() => !!url.value.trim() && !validMediaUrl(url.value.trim()))
const preview = ref('')
const failed = ref(false)

watch(
  source,
  (value, _, cleanup) => {
    failed.value = false
    preview.value = ''
    if (value instanceof File) {
      const blob = URL.createObjectURL(value)
      preview.value = blob
      cleanup(() => URL.revokeObjectURL(blob))
    } else if (change.value == null) {
      preview.value = value
    } else if (!invalid.value && value.trim()) {
      const timer = setTimeout(() => (preview.value = value.trim()), 450)
      cleanup(() => clearTimeout(timer))
    }
  },
  { immediate: true },
)

function setSource(value) {
  if (value instanceof File && value.size > (props.kind === 'icon' ? 262144 : 2097152)) {
    emit('error', 'GAME_' + props.kind.toUpperCase() + '_TOO_LARGE')
    return
  }
  emit('error', '')
  change.value = value
}
</script>

<template>
  <div class="media" :class="'media-' + kind" role="group" :aria-label="label(kind)">
    <div class="game-row heading">
      <strong>{{ label(kind) }}</strong>
      <el-button v-if="source" link type="danger" :disabled="disabled" @click="setSource('')">
        {{ label('remove') }}
      </el-button>
    </div>
    <div class="game-row">
      <div class="preview">
        <img
          v-if="preview && !failed"
          :key="preview"
          :src="preview"
          :alt="label(kind)"
          referrerpolicy="no-referrer"
          @error="failed = true"
        />
        <el-icon v-else aria-hidden="true"><Picture /></el-icon>
      </div>
      <el-upload
        action="#"
        accept="image/png,image/jpeg,image/webp"
        :disabled="disabled"
        :auto-upload="false"
        :show-file-list="false"
        :on-change="(file) => setSource(file.raw)"
      >
        <el-button :disabled="disabled">{{ label('choose') }}</el-button>
      </el-upload>
    </div>
    <small class="muted">{{ label(kind + 'Limit') }}</small>
    <el-input
      :model-value="url"
      type="url"
      :prefix-icon="Link"
      :aria-label="label(kind + 'Url')"
      :aria-invalid="invalid"
      :placeholder="label('urlPlaceholder')"
      :disabled="disabled"
      autocomplete="off"
      clearable
      @update:model-value="setSource"
    />
    <small v-if="invalid" class="warning" role="alert">{{ t('errors.GAME_MEDIA_URL_INVALID') }}</small>
    <small v-else-if="failed" class="warning" role="status">{{ label('previewFailed') }}</small>
  </div>
</template>

<style scoped>
.media {
  padding: 12px;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
}
.heading {
  justify-content: space-between;
  min-height: 24px;
}
.preview {
  display: grid;
  place-items: center;
  aspect-ratio: 1;
  height: 54px;
  overflow: hidden;
  border-radius: var(--ly-radius-sm);
  background: var(--ly-bg-subtle);
  color: var(--ly-text-muted);
  font-size: 22px;
}
.media-cover .preview {
  aspect-ratio: 16/9;
}
.preview img {
  width: 100%;
  height: 100%;
  min-height: 0;
  object-fit: cover;
}
.media small {
  font-size: 12px;
  line-height: 1.5;
}
.warning {
  color: var(--ly-warning);
}
</style>
