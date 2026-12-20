
<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
const model=defineModel<boolean>({required:true})
const invalid=ref(false)
watch(model,()=>{ invalid.value=false })
function showError(event:Event) {
  invalid.value=true
  const input=event.currentTarget as HTMLInputElement
  if(input.form?.querySelector(':invalid')===input) input.parentElement?.querySelector<HTMLInputElement>('.el-checkbox input')?.focus()
}
</script>
<template>
  <div class="art-field">
    <ElCheckbox v-model="model" :aria-invalid="invalid"><slot/></ElCheckbox>
    <input class="art-validation" type="checkbox" :checked="model" required aria-hidden="true" tabindex="-1"
      @invalid.prevent="showError" @click.prevent/>
    <small v-if="invalid" role="alert">请先勾选确认</small>
  </div>
</template>
