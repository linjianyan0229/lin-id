<script setup>
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Plus, Document } from '@element-plus/icons-vue'
import { useTask } from '../../composables/useTask'
import { http } from '../../api/http'
import { confirmAction } from '../common/ConfirmAction'
import { useGame } from '../games/game'
import GameFilters from '../games/GameFilters.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LAppIcon from '../common/LAppIcon.vue'
import LEmptyState from '../common/LEmptyState.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AdminGameDialog from './AdminGameDialog.vue'
import AdminGameVerifyDialog from './AdminGameVerifyDialog.vue'
defineProps({ rows: { type: Array, required: true } })
const emit = defineEmits(['filter', 'updated'])
const { t } = useI18n(),
  { name } = useGame()
const { busy, error, run } = useTask()
const selected = ref(null),
  checking = ref(null)
const statuses = ['ACTIVE', 'PENDING_VERIFY', 'DRAFT', 'MAINTENANCE', 'DISABLED']
const label = (key) => t('admin.gamesUi.' + key)
function actions(g) {
  return ['ACTIVE', 'MAINTENANCE', 'DISABLED', 'DRAFT', 'delete'].filter(
    (a) => a !== g.status && !(a === 'delete' && g.status === 'ACTIVE'),
  )
}
async function change(game, status) {
  const action = label(status)
  const key = status === 'delete' ? 'admin.gamesUi.confirmDelete' : 'admin.gamesUi.confirm'
  const message = t(key, { action, name: name(game) })
  if (!(await confirmAction(message, { title: action, confirmText: action }))) return
  const url = '/admin/games/' + game.id
  const result = await run(() =>
    status === 'delete'
      ? http.delete(url, { params: { confirmed: true } })
      : http.patch(url + '/status', { status, confirmed: true }),
  )
  if (result) emit('updated')
}
</script>
<template>
  <div class="game-stack">
    <GameFilters :items="statuses" group="status" @change="(value, q) => emit('filter', value, q)" />
    <TaskNotice :error="error" />
    <LSectionCard :title="label('directory')" flush>
      <template #extra>
        <router-link class="secondary-button" to="/admin/games/docs"
          ><el-icon><Document /></el-icon>{{ t('page.adminGameDocs') }}</router-link
        >
        <el-button class="primary-button" @click="selected = {}"
          ><el-icon><Plus /></el-icon>{{ label('create') }}</el-button
        >
      </template>
      <div v-if="rows.length" class="ly-table-scroll">
        <el-table :data="rows" class="ly-admin-table game-table" :aria-label="label('directory')" stripe>
          <el-table-column :label="label('game')" min-width="170">
            <template #default="{ row }"
              ><div class="ly-admin-app">
                <LAppIcon :src="row.iconUrl" :size="32" :name="name(row)" />
                <div>
                  <strong>{{ name(row) }}</strong><code>{{ row.slug }}</code>
                </div>
              </div></template
            >
          </el-table-column>
          <el-table-column :label="label('mode')" width="108"
            ><template #default="{ row }">{{
              row.protocol ? label(row.protocol) : ''
            }}</template></el-table-column
          >
          <el-table-column :label="label('checks')" width="142">
            <template #default="{ row }"
              ><div class="checks">
                <LStatusBadge
                  v-for="(ok, key) in {
                    handshake: row.handshakeStatus === 'READY',
                    provider: !!row.providerVerifiedAt,
                    frame: row.frameStatus === 'ALLOWED',
                  }"
                  :key="key"
                  :tone="ok ? 'jade' : 'amber'"
                  size="sm"
                  >{{ label(key) }} · {{ label(ok ? 'ok' : 'pending') }}</LStatusBadge
                >
              </div></template
            >
          </el-table-column>
          <el-table-column :label="t('admin.status')" width="114"
            ><template #default="{ row }"
              ><LStatusBadge :tone="row.status === 'ACTIVE' ? 'jade' : 'slate'" size="sm">{{
                t('games.status.' + row.status)
              }}</LStatusBadge></template
            ></el-table-column
          >
          <el-table-column :label="t('admin.action')" min-width="226">
            <template #default="{ row }">
              <div class="game-row">
                <el-button link @click="selected = { game: row }">{{ t('admin.edit') }}</el-button>
                <el-button link @click="checking = row">{{ label('verify') }}</el-button>
                <router-link :to="'/admin/games/docs?game=' + row.id">{{ label('docs') }}</router-link>
                <el-button link @click="selected = { game: row, credentials: true }">{{
                  label('credentials')
                }}</el-button>
                <el-button
                  v-for="a in actions(row)"
                  :key="a"
                  link
                  :type="a === 'delete' ? 'danger' : a === 'ACTIVE' ? 'success' : 'default'"
                  :disabled="busy"
                  @click="change(row, a)"
                  >{{ label(a) }}</el-button
                >
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <LEmptyState v-else :title="t('games.empty')" />
    </LSectionCard>
    <AdminGameDialog v-if="selected" v-bind="selected" @closed="selected = null" @updated="emit('updated')" />
    <AdminGameVerifyDialog
      v-if="checking"
      :game="checking"
      @updated="emit('updated')"
      @closed="checking = null"
    />
  </div>
</template>
<style scoped>
.checks {
  display: grid;
  justify-items: start;
  gap: 4px;
}
.game-table .game-row {
  gap: 6px;
}
.game-table .el-button {
  font-size: 12px;
}
</style>
