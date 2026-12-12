<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { Connection, Plus } from '@element-plus/icons-vue'
import { http } from '../../api/http'
import { useTask } from '../../composables/useTask'
import { confirmAction } from '../common/ConfirmAction'
import LPageHeader from '../common/LPageHeader.vue'
import LSectionCard from '../common/LSectionCard.vue'
import LStatusBadge from '../common/LStatusBadge.vue'
import LEmptyState from '../common/LEmptyState.vue'
import LAppIcon from '../common/LAppIcon.vue'
import LCopyField from '../common/LCopyField.vue'
import TaskNotice from '../common/TaskNotice.vue'
import AccountAppDialog from './AccountAppDialog.vue'
import AccountAppCredentials from './AccountAppCredentials.vue'
const props = defineProps({ data: { type: Object, required: true }, user: { type: Object, required: true } })
const emit = defineEmits(['refresh'])
const { t } = useI18n()
const open = ref(false),
  selected = ref(null),
  issued = ref(null),
  pending = ref('')
const { busy, error, success, run } = useTask()
const canCreate = computed(
  () => props.user.verified && props.data.allowCreation && props.data.count < props.data.maxAllowed,
)
function edit(app = null) {
  selected.value = app
  open.value = true
}
async function action(app, kind) {
  if (pending.value || busy.value) return
  pending.value = app.id
  try {
    const enabling = !app.enabled
    const text =
      kind === 'delete'
        ? t('apps.deleteConfirm', { name: app.name })
        : kind === 'secret'
          ? t('apps.resetConfirm', { name: app.name })
          : t('apps.statusConfirm', {
              name: app.name,
              action: t(enabling ? 'admin.enable' : 'admin.disable'),
            })
    if (
      !(await confirmAction(text, {
        title: app.name,
        confirmText: t(
          kind === 'delete'
            ? 'apps.delete'
            : kind === 'secret'
              ? 'apps.reset'
              : enabling
                ? 'admin.enable'
                : 'admin.disable',
        ),
      }))
    )
      return
    await run(
      async () => {
        if (kind === 'delete') await http.delete('/account/apps/' + app.id, { params: { confirmed: true } })
        else if (kind === 'secret')
          issued.value = {
            ...app,
            ...(await http.post('/account/apps/' + app.id + '/secret', { confirmed: true })).data,
          }
        else await http.patch('/account/apps/' + app.id + '/status', { enabled: enabling, confirmed: true })
        emit('refresh')
        return true
      },
      kind === 'delete' ? 'apps.deleted' : kind === 'status' ? 'apps.updated' : '',
    )
  } finally {
    pending.value = ''
  }
}
const fields = [
  ['clientId', 'id'],
  ['homepage', 'homepageUrl'],
  ['backend', 'backendCallbackUrl'],
  ['frontend', 'frontendCallbackUrl'],
]
</script>
<template>
  <div class="ly-account-apps">
    <LPageHeader :eyebrow="t('brand')" :title="t('account.apps')" :description="t('apps.lead')">
      <template #actions
        ><LStatusBadge tone="slate">{{
          t('apps.quota', { count: data.count, max: data.maxAllowed })
        }}</LStatusBadge
        ><el-button class="primary-button" :disabled="!canCreate || !!pending" @click="edit()"
          ><el-icon aria-hidden="true"><Plus /></el-icon>{{ t('apps.create') }}</el-button
        ></template
      >
    </LPageHeader>
    <p
      v-if="!user.verified || !data.allowCreation || data.count >= data.maxAllowed"
      class="ly-app-policy"
      role="status"
    >
      {{
        t(
          !user.verified
            ? 'apps.verifiedRequired'
            : !data.allowCreation
              ? 'apps.creationDisabled'
              : 'apps.quotaReached',
        )
      }}
    </p>
    <TaskNotice :error="error" :success="success" />
    <div v-if="data.items.length" class="ly-app-grid">
      <LSectionCard v-for="app in data.items" :key="app.id" class="ly-app-card" :data-app-id="app.id">
        <div class="ly-app-heading">
          <LAppIcon :src="app.iconUrl" :name="app.name" />
          <div>
            <h2>{{ app.name }}</h2>
            <small>{{ t(app.type === 'PUBLIC' ? 'admin.public' : 'admin.confidential') }}</small>
          </div>
        </div>
        <LStatusBadge
          class="ly-app-status"
          :tone="app.enabled ? 'jade' : app.disabledByAdmin ? 'rose' : 'slate'"
          >{{
            t(app.disabledByAdmin ? 'apps.adminDisabled' : app.enabled ? 'apps.enabled' : 'apps.disabled')
          }}</LStatusBadge
        >
        <div class="ly-app-details">
          <LCopyField
            v-for="[label, key] in fields"
            :key="key"
            :label="t('apps.' + label)"
            :value="app[key]"
          />
        </div>
        <template #footer
          ><div class="ly-app-actions">
            <el-button link :disabled="!!pending || !user.verified" @click="edit(app)">{{
              t('apps.edit')
            }}</el-button>
            <el-button
              v-if="app.type === 'CONFIDENTIAL'"
              link
              :disabled="!!pending || !user.verified"
              @click="action(app, 'secret')"
              >{{ t('apps.reset') }}</el-button
            >
            <el-button
              link
              :disabled="!!pending || !user.verified || app.disabledByAdmin"
              @click="action(app, 'status')"
              >{{ t(app.enabled ? 'admin.disable' : 'admin.enable') }}</el-button
            >
            <el-button
              link
              type="danger"
              :disabled="!!pending || !user.verified"
              @click="action(app, 'delete')"
              >{{ t('apps.delete') }}</el-button
            >
          </div></template
        >
      </LSectionCard>
    </div>
    <LSectionCard v-else
      ><LEmptyState :title="t('apps.empty')" :description="t('apps.emptyLead')"
        ><template #icon
          ><el-icon aria-hidden="true"><Connection /></el-icon></template></LEmptyState
    ></LSectionCard>
    <LSectionCard class="ly-app-endpoints"
      ><el-collapse
        ><el-collapse-item :title="t('apps.endpoints')" name="endpoints"
          ><div class="ly-app-endpoint-list">
            <LCopyField
              v-for="(value, key) in data.oidc"
              :key="key"
              :label="t('apps.' + key)"
              :value="value"
            /></div></el-collapse-item></el-collapse
    ></LSectionCard>
    <AccountAppDialog
      v-model="open"
      :application="selected"
      :issuer="data.oidc.issuer"
      @saved="emit('refresh')"
    />
    <el-dialog
      :model-value="!!issued"
      class="linyan-dialog"
      :title="t('apps.credentials')"
      width="min(620px, 94vw)"
      :close-on-click-modal="false"
      @update:model-value="issued = null"
    >
      <AccountAppCredentials v-if="issued" :application="issued" :issuer="data.oidc.issuer" />
      <template #footer
        ><el-button class="primary-button" @click="issued = null">{{ t('common.done') }}</el-button></template
      >
    </el-dialog>
  </div>
</template>
<style scoped>
.ly-app-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.ly-app-card {
  display: flex;
  flex-direction: column;
}
.ly-app-card :deep(.ly-section-card-body) {
  flex: 1;
}
.ly-app-heading {
  display: flex;
  align-items: center;
  gap: 12px;
}
.ly-app-heading > div {
  min-width: 0;
}
.ly-app-heading h2 {
  margin: 0 0 5px;
  font-size: 16px;
  overflow-wrap: anywhere;
}
.ly-app-heading small {
  color: var(--ly-text-muted);
  font-size: 11px;
}
.ly-app-status {
  margin-block: 18px;
}
.ly-app-details,
.ly-app-endpoint-list {
  display: grid;
  gap: 16px;
}
.ly-app-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 16px;
}
.ly-app-actions .el-button {
  margin: 0;
  font-size: 12px;
}
.ly-app-endpoints {
  margin-top: 20px;
}
.ly-app-policy {
  padding: 12px 16px;
  border: 1px solid color-mix(in srgb, var(--ly-warning) 25%, transparent);
  border-radius: var(--ly-radius-md);
  background: var(--ly-warning-soft);
  color: var(--ly-warning);
  font-size: 13px;
}
@media (max-width: 767px) {
  .ly-app-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
