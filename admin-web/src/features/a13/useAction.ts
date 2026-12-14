import {onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {AdminApiError,readableError,type AdminPath,type Mutation} from '../../core/api.ts'
import {receipt} from './partner.ts'
type Receipt=ReturnType<typeof receipt>
export function useAction(permission:string,after:()=>Promise<void>){
  const {api,session,can}=useAdmin()
  const pending=shallowRef<{label:string;doIt:Mutation<Receipt>;epoch:number}|null>(null)
  const busy=ref(false),error=ref(''),message=ref('')
  let ac:AbortController|undefined
  let serial=0
  function clear(){
    serial++;ac?.abort();ac=undefined
    pending.value=null;busy.value=false;message.value='';error.value=''
  }
  function stage(label:string,path:AdminPath,body:unknown){
    if(!can(permission)||busy.value||pending.value||session.value===null)return
    error.value='';message.value=''
    try{pending.value={label,doIt:api.prepareWrite('POST',path,{decode:receipt,body}),epoch:session.value.epoch}}
    catch(e){error.value=readableError(e)}
  }
  async function run(){
    const item=pending.value
    if(!item||busy.value||item.epoch!==session.value?.epoch||!can(permission))return
    const turn=++serial,c=new AbortController()
    ac=c;busy.value=true;error.value=''
    try{
      const result=await item.doIt.run(c.signal)
      if(turn!==serial||item.epoch!==session.value?.epoch)return
      pending.value=null
      message.value=result.state==='PENDING'?'已提交，待另一位管理员复核。':result.state==='APPROVED'?'服务端已确认通过。':'服务端已确认驳回。'
      await after()
    }catch(e){
      if(turn!==serial||item.epoch!==session.value?.epoch||c.signal.aborted)return
      error.value=readableError(e)
      if(!(e instanceof AdminApiError)||e.kind!=='transport')pending.value=null
      // Transport uncertainty leaves the frozen request and its original key;
      // an explicit retry never regenerates the key or changes the terms.
    }finally{if(turn===serial)busy.value=false}
  }
  watch([()=>session.value?.epoch,()=>can(permission)],clear,{flush:'sync'})
  onBeforeUnmount(clear)
  return {pending,busy,error,message,stage,run,clear}
}
