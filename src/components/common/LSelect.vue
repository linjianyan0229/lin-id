<script setup>
defineOptions({ inheritAttrs: false })

defineProps({
  modelValue: { type: [String, Array], default: '' },
  options: { type: Array, required: true },
  label: { type: String, required: true },
  multiple: Boolean,
  disabled: Boolean,
  clearable: Boolean,
  loading: Boolean,
  placeholder: { type: String, default: '' },
  size: { type: String, default: '' },
})

defineEmits(['update:modelValue'])
</script>

<template>
  <el-select
    v-bind="$attrs"
    :model-value="modelValue"
    :multiple="multiple"
    :disabled="disabled"
    :clearable="clearable"
    :loading="loading"
    :placeholder="placeholder"
    :size="size || undefined"
    :aria-label="label"
    popper-class="linyan-popper"
    @update:model-value="$emit('update:modelValue', $event)"
  >
    <el-option
      v-for="item in options"
      :key="item.value"
      :label="item.label"
      :value="item.value"
      :disabled="item.disabled"
    >
      <div class="ly-select-option">
        <span>{{ item.label }}</span>
        <span v-if="item.description" class="ly-select-option-description">
          {{ item.description }}
        </span>
      </div>
    </el-option>
  </el-select>
</template>
