<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { CopyDocument, Download } from '@element-plus/icons-vue'
import { http } from '../api/http'
import { useTask } from '../composables/useTask'
import LPageHeader from '../components/common/LPageHeader.vue'
import LSectionCard from '../components/common/LSectionCard.vue'
import LSelect from '../components/common/LSelect.vue'
import LCopyField from '../components/common/LCopyField.vue'
import TaskNotice from '../components/common/TaskNotice.vue'
import CodeSnippet from '../components/games/CodeSnippet.vue'
import { useGame } from '../components/games/game'
import { buildGuide, generic } from '../components/games/integrationGuide'
const { t } = useI18n(),
  { name } = useGame(),
  route = useRoute()
const { busy, error, run } = useTask()
const meta = ref(null),
  selected = ref('generic'),
  mode = ref('A'),
  language = ref('Node.js'),
  notice = ref(''),
  copyError = ref('')
const d = (key) => t('admin.gameDocs.' + key)
const options = computed(() => [
  { value: 'generic', label: d('generic') },
  ...meta.value.games.map((g) => ({ value: g.id, label: name(g) + ' · ' + g.slug })),
])
const game = computed(() => meta.value.games.find((g) => g.id === selected.value) || generic)
const guide = computed(() => buildGuide(meta.value, game.value, t))
function load() {
  run(async () => {
    meta.value = (await http.get('/admin/games/docs-meta')).data
    if (meta.value.games.some((g) => g.id === route.query.game)) selected.value = route.query.game
  })
}
onMounted(load)
function clearFeedback() {
  copyError.value = ''
  notice.value = ''
}
async function copy() {
  clearFeedback()
  try {
    await navigator.clipboard.writeText(guide.value.markdown)
    notice.value = 'common.copied'
  } catch {
    copyError.value = 'CLIPBOARD_UNAVAILABLE'
  }
}
function download() {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([guide.value.markdown], { type: 'text/markdown;charset=utf-8' }))
  link.download = 'linyan-' + game.value.slug + '.md'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
</script>
<template>
  <section class="docs">
    <LPageHeader :title="t('page.adminGameDocs')" :eyebrow="t('admin.games')" :description="d('lead')">
      <template #actions
        ><router-link class="secondary-button" to="/admin/games"
          >← {{ t('admin.games') }}</router-link
        ></template
      >
    </LPageHeader>
    <el-skeleton v-if="busy" :rows="8" animated />
    <template v-if="error"
      ><TaskNotice :error="error" /><el-button @click="load">{{ t('common.retry') }}</el-button></template
    >
    <div v-if="meta" class="game-stack">
      <LSectionCard :title="d('params')">
        <div class="game-stack">
          <LSelect
            v-model="selected"
            :label="d('params')"
            :options="options"
            @update:model-value="clearFeedback"
          />
          <div class="game-row">
            <el-button class="primary-button" @click="copy"
              ><el-icon><CopyDocument /></el-icon>{{ d('copy') }}</el-button
            >
            <el-button class="secondary-button" @click="download"
              ><el-icon><Download /></el-icon>{{ d('download') }}</el-button
            >
          </div>
        </div>
        <TaskNotice :error="copyError" :success="notice" />
        <CodeSnippet
          :title="selected === 'generic' ? d('generic') : name(game)"
          language="JSON"
          :code="guide.config"
        />
      </LSectionCard>
      <LSectionCard :title="d('endpoints')">
        <div class="game-stack">
          <LCopyField v-for="(value, key) in guide.endpoints" :key="key" :label="d(key)" :value="value" />
        </div>
      </LSectionCard>
      <LSectionCard :title="d('steps')"
        ><ol>
          <li v-for="s in guide.steps" :key="s">{{ s }}</li>
        </ol></LSectionCard
      >
      <LSectionCard :title="d('protocol')">
        <p>{{ d('auth') }}</p>
        <CodeSnippet v-bind="guide.verify" />
        <el-tabs v-model="mode"
          ><el-tab-pane v-for="key in ['A', 'B']" :key="key" :name="key" :label="d('mode' + key)"
        /></el-tabs>
        <p>{{ guide.notes[mode] }}</p>
        <CodeSnippet v-for="block in guide.modes[mode]" :key="block.title" v-bind="block" />
      </LSectionCard>
      <LSectionCard :title="d('examples')" :description="d('sampleNote')">
        <el-tabs v-model="language"
          ><el-tab-pane v-for="lang in Object.keys(guide.examples)" :key="lang" :label="lang" :name="lang"
        /></el-tabs>
        <CodeSnippet
          :key="language"
          :title="d('examples')"
          :language="language"
          :code="guide.examples[language]"
        />
      </LSectionCard>
      <LSectionCard :title="d('frame')" :description="d('cookies')">
        <CodeSnippet
          v-for="(code, title) in guide.headers"
          :key="title"
          :title="title"
          :language="title"
          :code="code"
        />
      </LSectionCard>
      <LSectionCard :title="d('security')" :description="d('safe')">
        <div class="scroll" tabindex="0">
          <table>
            <thead>
              <tr>
                <th>{{ d('code') }}</th>
                <th>HTTP</th>
                <th>{{ d('fix') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in guide.errors" :key="item.code">
                <td>
                  <code>{{ item.code }}</code>
                </td>
                <td>{{ item.status }}</td>
                <td>{{ item.message }} {{ item.fix }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </LSectionCard>
    </div>
  </section>
</template>
<style scoped>
.docs {
  min-width: 0;
  font-size: 14px;
  overflow-wrap: anywhere;
}
.docs .game-stack {
  gap: 16px;
}
li {
  padding: 5px;
  line-height: 1.6;
}
li::marker {
  font-weight: 700;
  color: var(--ly-accent-hover);
}
ol {
  margin: 0;
  padding-left: 20px;
}
.scroll {
  overflow-x: auto;
}
table {
  width: 100%;
  min-width: 640px;
  font-size: 13px;
  border-collapse: collapse;
}
td,
th {
  border-bottom: 1px solid var(--ly-border-subtle);
  padding: 12px;
  text-align: left;
  line-height: 1.6;
}
td code {
  white-space: nowrap;
  color: var(--ly-accent-hover);
}
</style>
