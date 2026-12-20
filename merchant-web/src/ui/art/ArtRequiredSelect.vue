
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElOption, ElSelect } from 'element-plus/es/components/select/index'

const props=defineProps<{
  label:string
  placeholder?:string
  options:{ value:string; label:string }[]
  disabled?:boolean
}>()
const model=defineModel<string>({required:true})
const emit=defineEmits<{change:[value:string]}>()
const picker=ref<InstanceType<typeof ElSelect>>()
const invalid=ref(false)
// A vanished option must fail validation even when the previous ID is still in the draft.
const selected=computed(()=>props.options.some(o=>o.value===model.value) ? model.value : '')
watch([selected,()=>props.disabled],()=>{ invalid.value=false })
function showError(event:Event) {
  invalid.value=true
  const input=event.currentTarget as HTMLInputElement
  if(input.form?.querySelector(':invalid')===input) picker.value?.focus()
}
</script>
<template>
  <div class="art-field">
    <span>{{ label }}</span>
    <ElSelect ref="picker" class="art-select" :model-value="selected" @update:model-value="model=$event" :disabled="disabled"
      :aria-label="label" aria-required="true" :aria-invalid="invalid" :placeholder="placeholder ?? '请选择'"
      @change="emit('change',$event)">
      <ElOption v-for="item in options" :key="item.value" :label="item.label" :value="item.value"/>
    </ElSelect>
    <input class="art-validation" aria-hidden="true" tabindex="-1" autocomplete="off" type="text"
      required :value="selected" :disabled="disabled" @invalid.prevent="showError" @beforeinput.prevent/>
    <small v-if="invalid" role="alert">请选择{{ label }}</small>
  </div>
</template>
