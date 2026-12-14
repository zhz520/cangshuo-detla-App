import {computed,onScopeDispose,ref,shallowRef,watch} from 'vue'
import {AdminApiError,readableError,type Mutation} from '../../core/api.ts'
import {useAdmin} from '../../core/context.ts'
import type {Receipt} from './contracts.ts'

export function useFinanceRead<P,T>(loader:(filter:P,signal:AbortSignal)=>Promise<T>) {
  const {session}=useAdmin()
  const result=shallowRef<T>(),loading=ref(false),error=ref('')
  let controller:AbortController|undefined
  function clear() {
    controller?.abort()
    controller=undefined
    result.value=undefined
    loading.value=false
    error.value=''
  }
  async function load(filter:P):Promise<void> {
    clear()
    const epoch=session.value?.epoch
    if(epoch===undefined) return
    const request=new AbortController()
    controller=request
    const valid=()=>controller===request&&!request.signal.aborted&&session.value?.epoch===epoch
    loading.value=true
    try {
      const data=await loader(filter,request.signal)
      if(valid()) result.value=data
    } catch(e) {
      if(valid()) error.value=readableError(e)
    } finally {
      if(valid()) loading.value=false
    }
  }
  watch(()=>session.value?.epoch,clear,{flush:'sync'})
  onScopeDispose(clear)
  return {result,loading,error,load,clear}
}

type Intent={label:string;permission:string;operation:Mutation<Receipt>}
type Phase='idle'|'confirm'|'sending'|'retry'|'verify'
export function useFinanceWrite(refresh:()=>void) {
  const {session,can}=useAdmin()
  const intent=shallowRef<Intent>(),phase=ref<Phase>('idle'),notice=ref(''),error=ref('')
  const locked=computed(()=>phase.value!=='idle')
  let controller:AbortController|undefined
  function reset() {
    controller?.abort()
    controller=undefined
    intent.value=undefined
    phase.value='idle'
    error.value=''
    notice.value=''
  }
  function prepare(label:string,permission:string,make:()=>Mutation<Receipt>) {
    if(locked.value || !session.value || !can(permission)) return
    error.value=''
    notice.value=''
    try {
      intent.value={label,permission,operation:make()}
      phase.value='confirm'
    } catch(e) { error.value=readableError(e) }
  }
  async function send() {
    const item=intent.value,epoch=session.value?.epoch
    if(!item||epoch===undefined||!can(item.permission)||!['confirm','retry'].includes(phase.value)) return
    const request=new AbortController()
    controller=request
    phase.value='sending'
    const valid=()=>controller===request&&!request.signal.aborted&&session.value?.epoch===epoch
    try {
      const receipt=await item.operation.run(request.signal)
      if(!valid()) return
      reset()
      notice.value='服务端已确认申请 #'+receipt.proposalId+'。'
      refresh()
    } catch(e) {
      if(!valid()) return
      error.value=readableError(e)
      if(e instanceof AdminApiError && e.kind==='transport') phase.value='retry'
      else {
        intent.value=undefined
        phase.value=e instanceof AdminApiError && (e.kind==='protocol'||e.code===40900)?'verify':'idle'
        refresh()
      }
    }
  }
  function cancel() {if(phase.value==='confirm') reset()}
  function verify() {if(phase.value==='verify'||phase.value==='retry') {reset();refresh()}}
  watch(()=>session.value?.epoch,reset,{flush:'sync'})
  onScopeDispose(reset)
  return {prepare,send,cancel,verify,locked,phase,intent,error,notice}
}
