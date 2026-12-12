<script setup>
// Shared sign-out action. iconOnly keeps an accessible name for compact toolbars and identity cards.
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { SwitchButton } from '@element-plus/icons-vue'
import { useAuth } from '../../stores/auth'
import { useTask } from '../../composables/useTask'

defineProps({ iconOnly: Boolean })

const router = useRouter()
const auth = useAuth()
const { t } = useI18n()
const task = useTask()

async function logout() {
  await task.run(async () => {
    await auth.logout()
    await router.push('/login')
  })
  if (task.error.value) ElMessage.error(t('errors.' + task.error.value, t('errors.INTERNAL_ERROR')))
}
</script>

<template>
  <el-button
    class="ly-logout-button"
    :class="{ 'is-icon-only': iconOnly }"
    :aria-label="t('common.logout')"
    :title="t('common.logout')"
    :loading="task.busy.value"
    @click="logout"
  >
    <el-icon v-if="!task.busy.value" aria-hidden="true"><SwitchButton /></el-icon>
    <span v-if="!iconOnly" class="ly-logout-label">{{ t('common.logout') }}</span>
  </el-button>
</template>
