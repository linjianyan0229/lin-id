<script setup>
import { computed, ref, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import LStatusBadge from '../common/LStatusBadge.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminGameCredentials from './AdminGameCredentials.vue'
const props = defineProps({ game: { type: Object, required: true } })
const emit = defineEmits(['closed', 'updated'])
const { t } = useI18n()
const label = (key) => t('admin.gamesUi.' + key)
const windowOrigin = window.location.origin
const open = ref(true),
  result = ref(props.game)
const { busy, run, error } = useTask()
const checks = computed(() => ({
  url: result.value.lastCheckError !== 'GAME_URL_INVALID' && !!result.value.verifiedAt,
  frame: result.value.frameStatus === 'ALLOWED',
  handshake: result.value.handshakeStatus === 'READY',
  provider: !!result.value.providerVerifiedAt,
}))
async function verify() {
  const response = await run(() =>
    http.post('/admin/games/' + props.game.id + '/verify', { confirmed: true }, { timeout: 20000 }),
  )
  if (response) {
    result.value = response.data
    emit('updated')
  }
}
onMounted(verify)
function rotated() {
  result.value = { ...result.value, providerVerifiedAt: null }
  emit('updated')
}
</script>
<template>
  <el-dialog
    v-model="open"
    :title="label('verify')"
    class="linyan-dialog game-dialog"
    width="min(560px,94vw)"
    top="6vh"
    @closed="emit('closed')"
  >
    <div class="game-stack">
      <div v-for="(ok, key) in checks" :key="key">
        <div class="game-row">
          <strong>{{ label(key) }}</strong
          ><LStatusBadge :tone="ok ? 'jade' : 'amber'">{{
            busy ? t('common.loading') : label(ok ? 'ok' : 'pending')
          }}</LStatusBadge>
          <code v-if="key === 'frame'">{{ result.frameStatus }}</code><code v-if="key === 'handshake'">{{
            result.handshakeStatus
          }}</code>
        </div>
        <small>{{ label(key + 'Help') }}</small>
        <pre
          v-if="key === 'frame' && !ok"
        ><code>Content-Security-Policy: frame-ancestors {{result.origin||windowOrigin}}</code></pre>
      </div>
      <TaskNotice :error="error || result.lastCheckError || ''" />
      <el-button class="primary-button" :loading="busy" @click="verify">{{ label('again') }}</el-button>
      <AdminGameCredentials :game="game" @updated="rotated" />
    </div>
  </el-dialog>
</template>
<style scoped>
.game-stack {
  gap: 16px;
}
small {
  display: block;
  line-height: 1.55;
  margin-top: 5px;
}
pre {
  overflow: auto;
  background: var(--ly-bg-subtle);
  padding: 10px;
}
</style>
