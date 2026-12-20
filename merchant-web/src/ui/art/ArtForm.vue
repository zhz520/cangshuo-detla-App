<!-- Art Design Pro · forms/art-form · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <ElForm ref="formRef" :model="modelValue" :label-position="labelPosition" class="art-form">
    <ElRow v-if="items?.length" :gutter="gutter">
      <ElCol v-for="item in visibleFormItems" :key="item.key" :xs="24" :sm="12" :lg="item.span ?? 6">
        <ElFormItem :prop="item.key" :label="item.label">
          <slot :name="item.key" :item="item" :model-value="modelValue"/>
        </ElFormItem>
      </ElCol>
    </ElRow>
    <slot/>
  </ElForm>
</template>
<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElForm, ElFormItem } from 'element-plus/es/components/form/index'
import { ElRow } from 'element-plus/es/components/row/index'
import { ElCol } from 'element-plus/es/components/col/index'
export interface FormItem { key:string; label:string; span?:number; hidden?:boolean }
const props=withDefaults(defineProps<{
  items?:FormItem[]
  modelValue?:Record<string,unknown>
  labelPosition?:'top'|'left'|'right'
  gutter?:number
}>(),{ labelPosition:'top', gutter:16 })
const visibleFormItems=computed(()=>props.items?.filter(item=>!item.hidden))
const formRef=ref<InstanceType<typeof ElForm>>()
defineExpose({formRef})
</script>
