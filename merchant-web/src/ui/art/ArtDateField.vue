
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElDatePicker } from 'element-plus/es/components/date-picker/index'
import { ElTimePicker } from 'element-plus/es/components/time-picker/index'
import 'element-plus/es/components/date-picker/style/css.mjs'
import 'element-plus/es/components/time-picker/style/css.mjs'

const props=defineProps<{
  type:'date'|'month'|'datetime-local'|'time'
  label:string
  hideLabel?:boolean
  required?:boolean
  max?:string
}>()
const model=defineModel<string>({required:true})
const emit=defineEmits<{change:[]}>()
const invalid=ref(false)
const formats={date:'YYYY-MM-DD',month:'YYYY-MM','datetime-local':'YYYY-MM-DD[T]HH:mm',time:'HH:mm'}
const format=computed(()=>formats[props.type])
// Preserve wall-clock strings. No ISO/UTC conversion of business dates or duty times.
function setValue(value:unknown){
  const next=typeof value==='string'?value:''
  if(model.value===next)return
  model.value=next
  emit('change')
}
function afterMax(day:Date){
  if(!props.max)return false
  return day.getTime()>new Date(props.max+'T23:59:59').getTime()
}
watch(model,()=>{ invalid.value=false })
function showError(event:Event){
  invalid.value=true
  const input=event.currentTarget as HTMLInputElement
  if(input.form?.querySelector(':invalid')===input) input.parentElement?.querySelector<HTMLInputElement>('.el-input__inner')?.focus()
}
</script>

<template>
  <div class="art-field">
    <span v-if="!hideLabel">{{ label }}</span>
    <ElTimePicker v-if="type==='time'" :model-value="model" :value-format="format" :format="format"
      :aria-label="label" :aria-required="required" :aria-invalid="invalid" placeholder="选择时间" @update:model-value="setValue"/>
    <ElDatePicker v-else :model-value="model" :type="type==='datetime-local'?'datetime':type"
      :value-format="format" :format="type==='datetime-local'?'YYYY-MM-DD HH:mm':format"
      :aria-label="label" :aria-required="required" :aria-invalid="invalid" :disabled-date="afterMax"
      :placeholder="type==='month'?'选择月份':'选择日期'" @update:model-value="setValue"/>
    <input v-if="required || max" class="art-validation" :type="type" :value="model" :required="required" :max="max"
      tabindex="-1" aria-hidden="true" autocomplete="off" @invalid.prevent="showError" @beforeinput.prevent/>
    <small v-if="invalid" role="alert">请选择有效的{{ label }}</small>
  </div>
</template>
