<script setup>
import { ref, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { http, errorCode } from '../../api/http'
import { confirmAction } from '../common/ConfirmAction'
import { useTask } from '../../composables/useTask'
import LCopyField from '../common/LCopyField.vue'
import TaskNotice from '../common/TaskNotice.vue'
const props = defineProps({ game: { type: Object, required: true }, issued: { type: String, default: '' } })
const emit = defineEmits(['updated'])
const { t } = useI18n()
const secret = ref(props.issued),
  meta = ref(null),
  loadError = ref('')
const { run, error, busy } = useTask()
async function load() {
  loadError.value = ''
  try {
    meta.value = (await http.get('/admin/games/docs-meta')).data
  } catch (e) {
    loadError.value = errorCode(e)
  }
}
onMounted(load)
async function rotate() {
  const action = t('admin.gamesUi.rotate')
  if (!(await confirmAction(t('admin.gamesUi.rotateHint'), { title: action, confirmText: action }))) return
  const result = await run(() => http.post('/admin/games/' + props.game.id + '/secret', { confirmed: true }))
  if (result) {
    secret.value = result.data.platformSecret
    emit('updated')
  }
}
</script>
<template>
  <div class="game-stack">
    <LCopyField label="platformGameId" :value="game.platformGameId" />
    <template v-if="secret"
      ><LCopyField label="platformSecret" :value="secret" secret /><strong class="warning">{{
        t('admin.gamesUi.once')
      }}</strong></template
    >
    <el-button v-else class="secondary-button" :loading="busy" @click="rotate">{{
      t('admin.gamesUi.rotate')
    }}</el-button>
    <TaskNotice :error="error || loadError" />
    <el-button v-if="loadError" @click="load">{{ t('common.retry') }}</el-button>
    <template v-if="meta"
      ><LCopyField
        v-for="key in ['verifyEndpoint', 'exchangeEndpoint', 'ackEndpoint']"
        :key="key"
        :label="t('admin.gameDocs.' + key)"
        :value="meta[key]"
    /></template>
    <router-link :to="'/admin/games/docs?game=' + game.id">{{ t('admin.gamesUi.openDocs') }} →</router-link>
  </div>
</template>
<style scoped>
.game-stack {
  gap: 14px;
}
.warning {
  color: var(--ly-warning);
}
</style>
