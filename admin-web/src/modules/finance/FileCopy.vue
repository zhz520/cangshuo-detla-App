<script setup lang="ts">
import {onScopeDispose,ref,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {type AdminPath} from '../../core/api.ts'
import {privateCopy} from './privateFile.ts'
const {api,session}=useAdmin()
const props=defineProps<{path:AdminPath;label:string}>()
const url=ref(''),failure=ref(false),loading=ref(false)
let request:AbortController|undefined
function clear(){
  request?.abort();request=undefined;failure.value=false;loading.value=false
  if(url.value)URL.revokeObjectURL(url.value)
  url.value=''
}
async function load(){
  clear()
  const epoch=session.value?.epoch,task=new AbortController()
  request=task;loading.value=true
  try{
    const file=await api.get(props.path,{signal:task.signal,decode:x=>x})
    const blob=await privateCopy(file)
    if(request===task&&session.value?.epoch===epoch)url.value=URL.createObjectURL(blob)
  }catch{if(request===task)failure.value=true}
  finally{if(request===task)loading.value=false}
}
watch([()=>session.value?.epoch,()=>props.path],clear,{flush:'sync'})
onScopeDispose(clear)
</script>
<template>
  <button type="button" class="ui-btn" :disabled="loading" @click="url?clear():load()">{{url?'关闭预览':label}}</button>
  <span v-if="failure" class="ui-error" role="alert">凭证读取或完整性核验失败。</span>
  <div v-if="url"><img :src="url" :alt="label" width="230"><br>
    <a class="ui-btn" :href="url" download="财务凭证.jpg">下载凭证副本</a>
  </div>
</template>
