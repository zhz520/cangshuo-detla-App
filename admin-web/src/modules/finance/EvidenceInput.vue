<script setup lang="ts">
import ArtFilePicker from '../../components/art/ArtFilePicker.vue'
import {onScopeDispose,ref} from 'vue'
import {evidence,type ReceiptImage} from './privateFile.ts'
const emit=defineEmits<{change:[file:ReceiptImage|null]}>()
const error=ref(false)
let version=0
async function pick(event:Event) {
  const file=(event.target as HTMLInputElement).files?.[0],current=++version
  emit('change',null);error.value=false
  if(!file)return
  try{
    const copy=await evidence(file)
    if(version===current)emit('change',copy)
  }catch{if(version===current)error.value=true}
}
onScopeDispose(()=>version++)
</script>
<template>
  <label>凭证影像（JPG / PNG，最多 1 MiB）
    <ArtFilePicker accept="image/png,image/jpeg" @change="pick" />
  </label>
  <p v-if="error" class="ui-error" role="alert">文件不符合格式或大小限制。</p>
</template>
