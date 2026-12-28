<script setup>
import { computed, onMounted, ref, reactive } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../api/http'
import { categories, validMediaUrl } from '../games/game'
import { useTask } from '../../composables/useTask'
import TaskNotice from '../common/TaskNotice.vue'
import LSelect from '../common/LSelect.vue'
import AdminGameCredentials from './AdminGameCredentials.vue'
import AdminGameMedia from './AdminGameMedia.vue'
const props = defineProps({ game: { type: Object, default: null }, credentials: Boolean })
const emit = defineEmits(['closed', 'updated'])
const { t } = useI18n()
const label = (key) => t('admin.gamesUi.' + key)
const { busy, error, run } = useTask()
const open = ref(true),
  tab = ref('basic'),
  secret = ref(''),
  ready = ref(!props.game || props.credentials)
const form = reactive({
  category: 'OTHER',
  sortOrder: 100,
  ticketParam: 'ly_ticket',
  authMode: 'HMAC_SHA256',
  confirmExit: true,
  requireVerifiedEmail: true,
  shareEmail: false,
  allowModals: false,
  featured: false,
  ...props.game,
  providerKey: '',
})
const title = computed(() =>
  secret.value || props.credentials ? label('credentials') : props.game ? label('edit') : label('create'),
)
const media = reactive({})
let customSlug = !!props.game
function suggest(value) {
  if (!customSlug)
    form.slug = value
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .slice(0, 64)
      .replace(/^-|-$/g, '')
}
async function load() {
  const result = await run(() => http.get('/admin/games/' + form.id))
  if (result) {
    Object.assign(form, result.data)
    ready.value = true
  }
}
onMounted(() => {
  if (!ready.value) load()
})
async function save() {
  if (!form.nameZh?.trim() || !form.nameEn?.trim() || !/^[-_a-zA-Z0-9]{1,64}$/.test(form.slug || '')) {
    tab.value = 'basic'
    error.value = 'VALIDATION_ERROR'
    return
  }
  if (Object.values(media).some((v) => typeof v === 'string' && v.trim() && !validMediaUrl(v.trim()))) {
    tab.value = 'basic'
    error.value = 'GAME_MEDIA_URL_INVALID'
    return
  }
  if (
    !form.launchUrl ||
    (!form.id && !form.providerKey) ||
    !/^[_a-zA-Z][_a-zA-Z0-9]{0,31}$/.test(form.ticketParam)
  ) {
    tab.value = 'security'
    error.value = 'VALIDATION_ERROR'
    return
  }
  const saved = await run(async () => {
    const body = { ...form, confirmed: true }
    for (const kind of ['icon', 'cover']) {
      const value = media[kind]
      body[kind + 'Url'] = typeof value === 'string' ? value.trim() : undefined
    }
    const url = '/admin/games'
    if (form.id) Object.assign(form, (await http.put(url + '/' + form.id, body)).data)
    else {
      const { data } = await http.post(url, body)
      Object.assign(form, data.game)
      secret.value = data.platformSecret
    }
    form.providerKey = ''
    emit('updated')
    for (const [kind, file] of Object.entries(media)) {
      if (!(file instanceof File)) continue
      const path = url + '/' + form.id + '/media/' + kind + '?confirmed=true'
      const data = new FormData()
      data.append('file', file)
      await http.post(path, data)
    }
    return true
  })
  if (error.value === 'GAME_MEDIA_URL_INVALID') tab.value = 'basic'
  if (saved) {
    emit('updated')
    if (!secret.value) open.value = false
  }
}
</script>
<template>
  <el-dialog
    v-model="open"
    class="linyan-dialog game-dialog"
    :title="title"
    width="min(660px,94vw)"
    top="6vh"
    :close-on-click-modal="false"
    :show-close="!busy"
    :close-on-press-escape="!busy"
    @closed="emit('closed')"
  >
    <AdminGameCredentials
      v-if="credentials || secret"
      :game="form"
      :issued="secret"
      @updated="emit('updated')"
    />
    <el-skeleton v-else-if="!ready && busy" :rows="5" />
    <el-button v-else-if="!ready" @click="load">{{ t('common.retry') }}</el-button>
    <el-tabs v-else v-model="tab">
      <el-tab-pane name="basic" :label="label('basic')">
        <div class="fields">
          <label v-for="key in ['nameZh', 'nameEn', 'summaryZh', 'summaryEn']" :key="key">
            {{ label(key)
            }}<el-input
              v-model="form[key]"
              :aria-label="label(key)"
              :type="key.startsWith('summary') ? 'textarea' : 'text'"
              :maxlength="key.startsWith('summary') ? 400 : 120"
              @input="key === 'nameEn' && suggest($event)"
            />
          </label>
          <label
            >Slug<el-input v-model="form.slug" aria-label="Slug" maxlength="64" @input="customSlug = true"
          /></label>
          <label
            >{{ label('category')
            }}<LSelect
              v-model="form.category"
              :label="label('category')"
              :options="categories.map((value) => ({ value, label: t('games.categories.' + value) }))"
          /></label>
          <label
            >{{ label('sortOrder')
            }}<el-input-number
              v-model="form.sortOrder"
              :precision="0"
              :min="0"
              :max="999999"
              :aria-label="label('sortOrder')"
          /></label>
          <label
            >{{ label('featured') }}<el-switch v-model="form.featured" :aria-label="label('featured')"
          /></label>
          <AdminGameMedia
            v-for="kind in ['icon', 'cover']"
            :key="kind"
            v-model="media[kind]"
            :kind="kind"
            :src="form[kind + 'Url']"
            :disabled="busy"
            @error="error = $event"
          />
          <small class="wide muted">{{ label('mediaHint') }}</small>
        </div>
      </el-tab-pane>
      <el-tab-pane name="security" :label="label('security')">
        <div class="fields">
          <label v-for="key in ['launchUrl', 'authEndpointUrl']" :key="key" class="wide"
            >{{ label(key)
            }}<el-input v-model="form[key]" :aria-label="label(key)" maxlength="512" placeholder="https://"
          /></label>
          <label
            >{{ label('authMode')
            }}<LSelect
              v-model="form.authMode"
              :label="label('authMode')"
              :options="['HMAC_SHA256', 'BEARER_KEY'].map((value) => ({ value, label: value }))"
          /></label>
          <label
            >{{ label('providerKey')
            }}<el-input
              v-model="form.providerKey"
              :aria-label="label('providerKey')"
              maxlength="1024"
              type="password"
              autocomplete="new-password"
              :placeholder="form.providerKeyMask || label('keyHint')"
          /></label>
          <label v-for="key in ['ticketParam', 'oidcClientId']" :key="key"
            >{{ label(key)
            }}<el-input
              v-model="form[key]"
              :aria-label="label(key)"
              :maxlength="key === 'ticketParam' ? 32 : 100"
          /></label>
          <label
            v-for="key in ['shareEmail', 'requireVerifiedEmail', 'confirmExit', 'allowModals']"
            :key="key"
            class="game-row"
            ><el-switch v-model="form[key]" :aria-label="label(key)" />{{ label(key) }}</label
          >
          <p v-if="game" class="wide muted">{{ label('unchanged') }}</p>
        </div>
      </el-tab-pane>
    </el-tabs>
    <TaskNotice :error="error" />
    <template #footer>
      <div class="game-row footer">
        <el-button :disabled="busy" @click="open = false">{{
          t(secret || credentials ? 'common.done' : 'common.cancel')
        }}</el-button>
        <el-button
          v-if="!secret && !credentials && ready"
          class="primary-button"
          :loading="busy"
          @click="save"
          >{{ t('common.save') }}</el-button
        >
      </div>
    </template>
  </el-dialog>
</template>
<style>
.game-dialog .el-dialog__body {
  max-height: min(72vh, 680px);
  overflow-y: auto;
}
.game-dialog .fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 240px), 1fr));
  gap: 18px;
  padding-block: 4px;
}
.game-dialog .fields > * {
  min-width: 0;
  font-size: 13px;
}
.game-dialog .fields > *:not(.game-row) {
  display: grid;
  gap: 8px;
  align-content: start;
}
.game-dialog .fields .wide {
  grid-column: 1/-1;
}
.game-dialog .footer {
  justify-content: flex-end;
}
</style>
