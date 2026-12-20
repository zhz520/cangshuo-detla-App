<script setup lang="ts">
import ArtField from '../../components/art/ArtField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtSecureDialog from '../../components/art/ArtSecureDialog.vue'
import {onScopeDispose,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {AdminApiError,readableError,type AdminPath,type Mutation} from '../../core/api.ts'
import {record,text} from '../../features/a4/contracts.ts'
const props=defineProps<{
  permission:string;path:AdminPath;body:unknown;title:string;detail:string
  disabled?:boolean;danger?:boolean
}>()
const emit=defineEmits<{done:[state:string]}>()
const {api,can,session}=useAdmin()
const dialog=ref<InstanceType<typeof ArtSecureDialog>>(),password=ref<HTMLInputElement>(),error=ref(''),message=ref('')
const pending=shallowRef<Mutation<string>>(),sending=ref(false),snapshot=ref('')
let controller:AbortController|undefined
const labels:Record<string,string>={
  AWAITING_CONTRACT:'资格已审核，等待电子签约核验',ACTIVE:'签约核验通过，已入驻',PERIOD_CLOSED:'已按账证封账',
  REVIEWED:'已核对，尚未确认付款',DOCUMENT_ATTACHED:'凭证已登记，尚未确认结清',OFFLINE_SETTLED:'已复核线下结清',
  AWAITING_TAX_PROVIDER:'已批准，等待开票',OFFLINE_DOCUMENT_REGISTERED:'已登记线下凭证，不代表税务平台核验',
  REVIEWED_INACTIVE:'已核准，未激活',SANDBOX_ACTIVE:'仅在隔离沙箱激活',
  APPLIED:'已生效',PENDING:'已提交，等待另一位管理员复核',INVESTIGATE:'已登记待核查，未执行冲正',
  REJECTED:'已驳回',PAYMENT_OFF:'实收未开启，无分账授权',NOT_VERIFIABLE:'缺少可信渠道证据，无法核验',
  STORE_UNAVAILABLE:'门店非营业状态',HEALTHY:'隔离环境签名核验通过',PASS:'九项均通过',FAIL:'巡检有异常',
  EXPIRED:'授权过期',DISABLED:'未授权',NO_PROOF:'无有效凭证',INVALID_PROOF:'验签失败',OFF:'未开启',
  BELOW_FEE:'分账上限低于费率',NEED_NEW_PROOF:'需要新授权',NO_ACTIVE_CONFIGURATION:'无有效收款配置'
}
function clear(){
  controller?.abort(); controller=undefined;pending.value=undefined; sending.value=false
  if(password.value)password.value.value=''
  dialog.value?.close();error.value='';snapshot.value=''
}
function prepare(){
  if(pending.value||!can(props.permission)||!session.value||props.disabled)return
  message.value='';error.value=''
  try{
    snapshot.value=props.detail
    pending.value=api.prepareWrite('POST',props.path,{body:props.body,decode:value=>text(record(value).state)})
    dialog.value?.showModal()
  }catch(e){clear();error.value=readableError(e)}
}
async function send(){
  const op=pending.value,epoch=session.value?.epoch
  if(!op||epoch===undefined||sending.value||!can(props.permission))return
  const request=new AbortController()
  sending.value=true;controller=request;error.value=''
  const valid=()=>controller===request&&!request.signal.aborted&&session.value?.epoch===epoch
  try{
    const reply=op.run(request.signal,password.value?.value)
    if(password.value)password.value.value=''
    const state=await reply
    if(!valid())return
    clear()
    message.value=labels[state]??state
    emit('done',state)
  }catch(e){
    if(!valid())return
    if(password.value)password.value.value=''
    if(e instanceof AdminApiError && e.kind==='transport'){
      sending.value=false
      error.value='请求结果未确认。可用相同请求重试，或关闭后刷新核对。'
    }else{clear();error.value=readableError(e)}
  }
}
watch(()=>session.value?.epoch,()=>{clear();message.value=''},{flush:'sync'})
onScopeDispose(clear)
</script>
<template>
  <template v-if="can(permission)">
    <ArtButton class="ui-btn" :class="danger?'ui-btn--danger':'ui-btn--primary'" native-type="button"
      :disabled="disabled || !!pending" @click="prepare">{{title}}</ArtButton>
    <span v-if="message" role="status" class="ui-status">{{message}}</span>
    <span v-if="error&&!pending" role="alert" class="ui-error">{{error}}</span>
    <ArtSecureDialog ref="dialog" class="finance-confirm" :aria-label="title" @cancel.prevent="!sending&&clear()">
      <ArtForm class="ui-panel" @submit.prevent="send">
        <h2>{{title}}</h2>
        <p>{{snapshot}}</p>
        <label>当前管理员密码
          <ArtField secret><input ref="password" type="password" autocomplete="current-password" required maxlength="128" :disabled="sending" /></ArtField>
        </label>
        <p v-if="error" role="alert" class="ui-error">{{error}}</p>
        <div class="ui-toolbar">
          <ArtButton class="ui-btn" native-type="button" :disabled="sending" @click="clear">取消</ArtButton>
          <ArtButton :loading="sending" class="ui-btn" :class="danger?'ui-btn--danger':'ui-btn--primary'" native-type="submit" :disabled="sending">{{ '确认'+title}}</ArtButton>
        </div>
      </ArtForm>
    </ArtSecureDialog>
  </template>
</template>
<style scoped>
.finance-confirm{border:none;padding:0;max-width:min(28rem,92vw);border-radius:16px;color:inherit}
.finance-confirm::backdrop{background:rgb(12 23 44 / 37%)}
.finance-confirm .ui-panel{margin:0;display:grid;gap:16px;overflow-wrap:anywhere}
.finance-confirm label{display:grid;gap:8px}
.finance-confirm .ui-toolbar{justify-content:flex-end}
</style>
