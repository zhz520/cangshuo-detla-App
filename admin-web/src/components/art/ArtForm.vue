<!-- Art Design Pro · forms/art-form · MIT · public/art-design-pro.LICENSE.txt -->
<template>
  <ElForm ref="formRef" class="art-form" :model="modelValue" :label-position="labelPosition" v-bind="$attrs">
      <ElRow v-if="visibleFormItems.length" :gutter="gutter">
        <ElCol
          v-for="item in visibleFormItems"
          :key="item.key"
          :xs="getColSpan(item.span, 'xs')"
          :sm="getColSpan(item.span, 'sm')"
          :md="getColSpan(item.span, 'md')"
          :lg="getColSpan(item.span, 'lg')"
          :xl="getColSpan(item.span, 'xl')"
        >
          <ElFormItem
            :prop="item.key"
            :label-width="item.labelWidth"
          >
            <template #label v-if="item.label">
              <span>{{ item.label }}</span>
            </template>
            <slot :name="item.key" :item="item" :model-value="modelValue" />
          </ElFormItem>
        </ElCol>
      </ElRow>
      <!-- Keep native credential/file controls and submit events inside this same form. -->
      <slot />
  </ElForm>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { FormInstance } from 'element-plus'
defineOptions({ inheritAttrs: false })
type Breakpoint = 'xs' | 'sm' | 'md' | 'lg' | 'xl'
type Span = number | Partial<Record<Breakpoint, number>>
interface FormItem {
  key: string
  label: string
  labelWidth?: string
  span?: Span
  hidden?: boolean
}
const props = withDefaults(defineProps<{
  modelValue?: Record<string, unknown>
  labelPosition?: 'left' | 'right' | 'top'
  items?: FormItem[]
  gutter?: number
}>(), { gutter: 16 })
const formRef = ref<FormInstance>()
const visibleFormItems = computed(() => props.items?.filter(item => !item.hidden) ?? [])
function getColSpan(span: Span | undefined, breakpoint: Breakpoint) {
  return typeof span === 'number' ? span : span?.[breakpoint] ?? 24
}
defineExpose({ formRef })
</script>
