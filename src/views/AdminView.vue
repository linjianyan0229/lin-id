<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { errorCode, http } from '../api/http'
import LPageHeader from '../components/common/LPageHeader.vue'
import LSectionCard from '../components/common/LSectionCard.vue'
import LStatusBadge from '../components/common/LStatusBadge.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
import AdminGamesPanel from '../components/admin/AdminGamesPanel.vue'
import AdminUsersPanel from '../components/admin/AdminUsersPanel.vue'
import AdminApplicationsPanel from '../components/admin/AdminApplicationsPanel.vue'
import AdminAnnouncementsPanel from '../components/admin/AdminAnnouncementsPanel.vue'
import AdminAuditPanel from '../components/admin/AdminAuditPanel.vue'
import AdminSettingsPanel from '../components/admin/AdminSettingsPanel.vue'
import '../components/admin/admin.css'

const route = useRoute()
const { t } = useI18n()
const section = computed(() => String(route.params.section || 'users'))
const page = ref(1)
const query = ref('')
const filter = ref('ALL')
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const hasData = ref(false)
const loadError = ref('')
let activeRead

async function load() {
  activeRead?.abort()
  if (section.value === 'settings') {
    loading.value = false
    hasData.value = false
    return
  }
  const controller = new AbortController()
  activeRead = controller
  const currentSection = section.value
  loading.value = true
  loadError.value = ''
  try {
    const response = await http.get('/admin/' + currentSection, {
      params: {
        page: page.value,
        ...(currentSection === 'games' ? { status: filter.value, q: query.value } : {}),
        ...(currentSection === 'announcements' ? { filter: filter.value } : {}),
        ...(currentSection === 'users' ? { q: query.value } : {}),
      },
      signal: controller.signal,
    })
    if (controller.signal.aborted) return
    if (page.value > 1 && !response.data.items.length) {
      page.value = Math.max(1, Math.ceil(response.data.total / 20))
      return
    }
    rows.value = response.data.items
    total.value = response.data.total
    hasData.value = true
  } catch (error) {
    if (!controller.signal.aborted) loadError.value = errorCode(error)
  } finally {
    if (activeRead === controller) loading.value = false
  }
}

watch(
  [section, page],
  ([currentSection, currentPage], previous = []) => {
    const [previousSection] = previous
    if (currentSection !== previousSection) {
      hasData.value = false
      rows.value = []
      query.value = ''
      filter.value = 'ALL'
      if (currentPage !== 1) {
        page.value = 1
        return
      }
    }
    load()
  },
  { immediate: true },
)
onBeforeUnmount(() => activeRead?.abort())

function filterNotices(value) {
  filter.value = value
  search('')
}
function search(value) {
  query.value = value
  if (page.value === 1) load()
  else page.value = 1
}
function updateUser(change) {
  rows.value = rows.value.map((item) => (item.id === change.id ? { ...item, ...change } : item))
}
function updateApplication(change) {
  if (change.created) load()
  else rows.value = rows.value.map((item) => (item.id === change.id ? { ...item, ...change } : item))
}
</script>

<template>
  <section class="ly-admin-content">
    <LPageHeader
      :eyebrow="t('brand')"
      :title="t('admin.' + section)"
      :description="t('admin.' + section + 'Lead')"
    >
      <template #actions>
        <div v-if="hasData" class="ly-admin-total">
          <LStatusBadge tone="slate" size="sm">{{ t('admin.totalRecords', { count: total }) }}</LStatusBadge>
        </div>
      </template>
    </LPageHeader>
    <AdminSettingsPanel v-if="section === 'settings'" />
    <template v-else-if="!hasData">
      <el-skeleton
        v-if="loading"
        :rows="6"
        animated
        class="ly-admin-loading"
        :aria-label="t('common.loading')"
      />
      <LSectionCard v-else class="ly-admin-load-error">
        <TaskNotice :error="loadError" />
        <el-button class="secondary-button" @click="load">{{ t('common.retry') }}</el-button>
      </LSectionCard>
    </template>
    <div v-else v-loading="loading" :aria-busy="loading">
      <TaskNotice :error="loadError" />
      <el-button v-if="loadError" class="secondary-button" @click="load">{{ t('common.retry') }}</el-button>
      <AdminUsersPanel v-if="section === 'users'" :rows="rows" @search="search" @updated="updateUser" />
      <AdminGamesPanel
        v-else-if="section === 'games'"
        :rows="rows"
        @filter="
          (status, q) => {
            filter = status
            search(q)
          }
        "
        @updated="load"
      />
      <AdminApplicationsPanel
        v-else-if="section === 'applications'"
        :rows="rows"
        @updated="updateApplication"
      />
      <AdminAnnouncementsPanel
        v-else-if="section === 'announcements'"
        :rows="rows"
        :filter="filter"
        @filter="filterNotices"
        @updated="load"
      />
      <AdminAuditPanel v-else :rows="rows" />
      <nav v-if="total > 20" class="ly-admin-pagination" :aria-label="t('admin.pagination')">
        <span>{{
          t('admin.pageSummary', { start: (page - 1) * 20 + 1, end: Math.min(page * 20, total), total })
        }}</span>
        <el-pagination
          v-model:current-page="page"
          :page-size="20"
          :total="total"
          :pager-count="5"
          :disabled="loading"
          layout="prev, pager, next"
        />
      </nav>
    </div>
  </section>
</template>
