<script setup>
import { computed, ref } from 'vue'
import { ArrowDown, Check } from '@element-plus/icons-vue'

const props = defineProps({
  label: { type: String, required: true },
  value: { type: String, default: '' },
  options: { type: Array, required: true },
  compact: Boolean,
})
defineEmits(['change'])

const isOpen = ref(false)
const selectedOption = computed(() => props.options.find((item) => item.value === props.value))
</script>

<template>
  <el-dropdown
    trigger="click"
    popper-class="linyan-popper"
    @command="$emit('change', $event)"
    @visible-change="isOpen = $event"
  >
    <el-button
      class="preference-button ly-dropdown-trigger"
      :class="{ 'is-compact': compact }"
      :aria-label="label"
      :title="selectedOption?.label || label"
    >
      <slot name="icon" />
      <span class="ly-dropdown-label">{{ selectedOption?.label || label }}</span>
      <span class="ly-dropdown-arrow" :class="{ 'is-open': isOpen }" aria-hidden="true">
        <ArrowDown />
      </span>
    </el-button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="item in options"
          :key="item.value"
          :command="item.value"
          :disabled="item.disabled"
          :class="{ selected: item.value === value }"
        >
          <span>{{ item.label }}</span>
          <el-icon v-if="item.value === value" class="ly-dropdown-check" aria-hidden="true">
            <Check />
          </el-icon>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<style scoped>
.ly-dropdown-trigger :deep(> span) {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-left: 0;
}

.ly-dropdown-trigger.is-compact {
  padding-inline: 8px;
}

.ly-dropdown-trigger .ly-dropdown-arrow {
  display: inline-flex;
  align-items: center;
  margin-left: 0;
  transition: transform var(--ly-dur-fast) var(--ly-ease);
}

.ly-dropdown-arrow.is-open {
  transform: rotate(180deg);
}

.ly-dropdown-arrow :deep(svg) {
  width: 12px;
  height: 12px;
}
</style>
