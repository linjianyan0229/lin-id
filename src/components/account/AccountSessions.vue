<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Monitor } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { formatDateTime, shortId } from '../../composables/useFormat'
import { useTask } from '../../composables/useTask'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LEmptyState from '../common/LEmptyState.vue'
import TaskNotice from '../common/TaskNotice.vue'

const props = defineProps({ sessions: { type: Array, default: () => [] } })
const emit = defineEmits(['removed', 'removed-others'])
const { t } = useI18n()
const { busy: actionBusy, error, success, run } = useTask()
const busyId = ref('')
const hasOthers = computed(() => props.sessions.some((item) => !item.current))
async function remove(item) {
  if (actionBusy.value || item.current) return
  busyId.value = item.id
  await run(async () => {
    await http.delete('/account/sessions/' + encodeURIComponent(item.id))
    emit('removed', item.id)
  }, 'account.sessionRemoved')
  busyId.value = ''
}
async function removeOthers() {
  if (actionBusy.value || !hasOthers.value) return
  busyId.value = 'others'
  await run(async () => {
    await http.delete('/account/sessions')
    emit('removed-others')
  }, 'account.otherSessionsRemoved')
  busyId.value = ''
}
</script>

<template>
  <div>
    <LPageHeader
      :eyebrow="t('brand')"
      :title="t('account.sessions')"
      :description="t('account.sessionsLead')"
    >
      <template #actions
        ><el-button
          class="secondary-button ly-account-secondary"
          :disabled="actionBusy || !hasOthers"
          :loading="actionBusy && busyId === 'others'"
          @click="removeOthers"
          >{{ t('account.signOutOthers') }}</el-button
        ></template
      >
    </LPageHeader>
    <TaskNotice :error="error" :success="success" />
    <LSectionCard flush>
      <ul v-if="sessions.length" class="ly-account-list">
        <li v-for="item in sessions" :key="item.id" class="ly-session-row" :data-session-id="item.id">
          <span class="ly-session-icon"
            ><el-icon aria-hidden="true"><Monitor /></el-icon
          ></span>
          <div class="ly-session-copy">
            <div class="ly-session-heading">
              <h2>{{ t(item.current ? 'account.currentSession' : 'account.browserSession') }}</h2>
              <LStatusBadge v-if="item.current" tone="jade" size="sm" pulse>{{
                t('account.activeNow')
              }}</LStatusBadge>
            </div>
            <p class="ly-session-id ly-mono" :title="item.id">#{{ shortId(item.id) }}</p>
            <dl>
              <div>
                <dt>{{ t('account.createdAt') }}</dt>
                <dd>{{ formatDateTime(item.createdAt) }}</dd>
              </div>
              <div>
                <dt>{{ t('account.lastSeen') }}</dt>
                <dd>{{ formatDateTime(item.lastAccessAt) }}</dd>
              </div>
            </dl>
          </div>
          <el-button
            v-if="!item.current"
            type="danger"
            plain
            class="ly-account-danger"
            :disabled="actionBusy"
            :loading="actionBusy && busyId === item.id"
            @click="remove(item)"
            >{{ t('common.logout') }}</el-button
          >
        </li>
      </ul>
      <LEmptyState v-else :title="t('account.sessionsEmpty')"
        ><template #icon
          ><el-icon aria-hidden="true"><Monitor /></el-icon></template
      ></LEmptyState>
    </LSectionCard>
  </div>
</template>

<style scoped>
.ly-session-row {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  padding: 22px;
}
.ly-session-row + .ly-session-row {
  border-top: 1px solid var(--ly-border-subtle);
}
.ly-session-icon {
  display: grid;
  width: 42px;
  height: 42px;
  flex: 0 0 auto;
  place-items: center;
  border: 1px solid var(--ly-border-subtle);
  border-radius: var(--ly-radius-md);
  background: var(--ly-bg-subtle);
  color: var(--ly-text-secondary);
  font-size: 20px;
}
.ly-session-copy {
  min-width: 0;
  flex: 1;
}
.ly-session-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.ly-session-heading h2 {
  margin: 0;
  font-size: 14px;
  line-height: 1.6;
}
.ly-session-id {
  margin: 6px 0 12px;
  color: var(--ly-text-muted);
  font-size: 11px;
}
.ly-session-copy dl {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  margin: 0;
  color: var(--ly-text-secondary);
  font-size: 11px;
  line-height: 1.6;
  font-variant-numeric: tabular-nums;
}
.ly-session-copy dl > div {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
}
.ly-session-copy dt {
  color: var(--ly-text-muted);
}
.ly-session-copy dd {
  margin: 0;
}
@media (max-width: 600px) {
  .ly-session-row {
    flex-wrap: wrap;
    gap: 12px;
    padding: 18px 16px;
  }
  .ly-session-copy {
    flex-basis: calc(100% - 54px);
  }
  .ly-session-row > .el-button {
    margin-left: 54px;
  }
  .ly-session-icon {
    width: 38px;
    height: 38px;
  }
}
</style>
