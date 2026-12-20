<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import {onScopeDispose,ref,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {type AdminPath} from '../../core/api.ts'
import {privateCopy} from './privateFile.ts'
const {api,session}=useAdmin()
const props=defineProps<{path:AdminPath;label:string;pdfAttachment?:boolean}>()
const url=ref(''),failure=ref(false),loading=ref(false)
let request:AbortController|undefined,attachment='',expiry:ReturnType<typeof setTimeout>|undefined
function clear(){
  if(expiry!==undefined)clearTimeout(expiry)
  if(attachment)URL.revokeObjectURL(attachment)
  attachment='';expiry=undefined
  request?.abort();request=undefined;failure.value=false;loading.value=false
  if(url.value)URL.revokeObjectURL(url.value)
  url.value=''
}
async function load(){
  clear()
  const epoch=session.value?.epoch
  if(epoch===undefined)return
  const task=new AbortController()
  request=task;loading.value=true
  try{
    const file=await api.get(props.path,{signal:task.signal,decode:x=>x})
    const blob=await privateCopy(file,props.pdfAttachment===true)
    if(request!==task||task.signal.aborted||session.value?.epoch!==epoch)return
    if(blob.type==='application/octet-stream'){
      attachment=URL.createObjectURL(blob)
      const download=document.createElement('a')
      download.href=attachment;download.download='发票原件.pdf'
      download.hidden=true
      expiry=setTimeout(()=>{if(attachment)URL.revokeObjectURL(attachment);attachment='';expiry=undefined},10000)
      document.body.append(download)
      try{download.click()}finally{download.remove()}
    }else url.value=URL.createObjectURL(blob)
  }catch{if(request===task)failure.value=true}
  finally{if(request===task)loading.value=false}
}
watch([()=>session.value?.epoch,()=>props.path,()=>props.pdfAttachment],clear,{flush:'sync'})
onScopeDispose(clear)
</script>
<template>
  <ArtButton :loading="loading" native-type="button" class="ui-btn" :disabled="loading" @click="url?clear():load()">{{url?'关闭预览':label}}</ArtButton>
  <span v-if="failure" class="ui-error" role="alert">凭证读取或完整性核验失败。</span>
  <div v-if="url"><img :src="url" :alt="label" width="230"><br>
    <ElLink type="primary" :href="url" download="财务凭证.jpg">下载凭证副本</ElLink>
  </div>
</template>
