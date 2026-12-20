<script setup lang="ts">
import ArtFilePicker from '../../components/art/ArtFilePicker.vue'
import {onScopeDispose,ref} from 'vue'
import {invoiceEvidence,type InvoiceAttachment} from './privateFile.ts'
const emit=defineEmits<{change:[file:InvoiceAttachment|null]}>()
const error=ref(false)
let version=0
async function pick(event:Event) {
  const file=(event.target as HTMLInputElement).files?.[0],current=++version
  emit('change',null);error.value=false
  if(!file)return
  try{
    const copy=await invoiceEvidence(file)
    if(version===current)emit('change',copy)
  }catch{if(version===current)error.value=true}
}
onScopeDispose(()=>version++)
</script>
<template>
  <label>发票原件或影像（PDF / JPG / PNG，最多 1 MiB）
    <ArtFilePicker accept="application/pdf,image/png,image/jpeg,.pdf" @change="pick" />
  </label>
  <p v-if="error" class="ui-error" role="alert">文件不在允许的格式或大小范围内。</p>
</template>
