<script setup lang="ts">
import {onBeforeUnmount,onMounted,ref,watch} from 'vue'
import {useAdmin} from '../../core/context'
import type {AdminPath} from '../../core/api'
import {result} from './lifecycle'
const props=defineProps<{title:string;description:string;path:AdminPath;body:unknown;expect:string;club?:string}>()
const emit=defineEmits<{cancel:[];saved:[status:string,club?:string]}>()
const {session,api}=useAdmin()
const dialog=ref<HTMLDialogElement>(),password=ref(''),error=ref(''),busy=ref(false)
const epoch=session.value?.epoch
const ctrl=new AbortController()
const ready=ref(false)
let task:ReturnType<typeof prepare>|undefined
function prepare(){
  return api.prepareWrite('POST',props.path,{body:props.body,decode:result(props.expect,props.club)})
}
onMounted(()=>{
  dialog.value?.showModal()
  try{task=prepare();ready.value=true}catch{error.value='提交内容不符合要求，请返回检查。'}
})
function discard(){ctrl.abort();password.value='';dialog.value?.close()}
watch(()=>session.value?.epoch,()=>{discard();emit('cancel')})
onBeforeUnmount(discard)
async function submit(){
  if(busy.value||!password.value||!task)return
  busy.value=true;error.value=''
  try{
    const answer=task.run(ctrl.signal,password.value)
    password.value=''
    const receipt=await answer
    if(!ctrl.signal.aborted&&epoch===session.value?.epoch)emit('saved',receipt.status,receipt.club)
  }catch(e){
    const kind=(e as {kind?:string}).kind
    if(!ctrl.signal.aborted)error.value=kind==='transport'||kind==='protocol'
      ?'服务器结果尚未确认，可在此重试同一笔请求或返回刷新。':e instanceof Error?e.message:'操作未完成。'
  }finally{password.value='';busy.value=false}
}
</script>
<template>
  <dialog ref="dialog" class="ui-panel lc-confirm" aria-labelledby="confirm-action-title" @cancel.prevent="!busy&&emit('cancel')">
    <form @submit.prevent="submit">
      <h2 id="confirm-action-title">{{title}}</h2>
      <p>{{description}}</p>
      <label>当前管理员密码<input v-model="password" class="ui-input" type="password"
          autocomplete="current-password" :disabled="busy" required autofocus /></label>
      <p v-if="error" class="ui-error" role="alert">{{error}}</p>
      <div class="ui-toolbar">
        <button type="button" class="ui-btn" :disabled="busy" @click="emit('cancel')">取消</button>
        <button type="submit" class="ui-btn ui-btn--primary" :disabled="busy||!password||!ready">{{busy?'正在提交…':'确认提交'}}</button>
      </div>
    </form>
  </dialog>
</template>
<style scoped>
.lc-confirm{width:min(28rem,92vw);margin:auto;padding:1.5rem;color:inherit;overflow-wrap:anywhere}
.lc-confirm::backdrop{background:rgb(12 24 46 / 36%)}
.lc-confirm p{white-space:pre-line;line-height:1.65}
.lc-confirm input{width:100%;margin:.6rem 0 1rem}
.lc-confirm .ui-toolbar{justify-content:flex-end}
</style>
