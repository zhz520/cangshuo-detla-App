import {computed,onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {readableError,type AdminPath,type Mutation,type Query} from '../../core/api.ts'
import {receipt} from './contracts.ts'
export function useDesk(area:'A7'|'A8'|'A9'|'A10'|'A11'){
  const {api,session,can}=useAdmin()
  const write=computed(()=>can(area+'.write')&&session.value?.roles.includes('SUPER_ADMIN')===true)
  const life=new AbortController()
  const error=ref(''),notice=ref(''),busy=ref(false)
  const confirm=shallowRef<{label:string;action:Mutation<ReturnType<typeof receipt>>;epoch:number}|null>(null)
  let serial=0
  function reset(){serial++;confirm.value=null;error.value='';notice.value='';busy.value=false}
  watch(()=>session.value?.epoch,reset)
  onBeforeUnmount(()=>{reset();life.abort()})
  function prepare(path:AdminPath,body:unknown,label:string){
    if(busy.value||!write.value||!session.value||confirm.value)return
    error.value='';notice.value=''
    try{ confirm.value={label,action:api.prepareWrite('POST',path,{body,decode:receipt}),epoch:session.value.epoch} }
    catch(e){error.value=readableError(e)}
  }
  function read<T>(path:AdminPath,decode:(x:unknown)=>T,query?:Query){
    return api.get(path,{decode,signal:life.signal,query})
  }
  async function load<T>(task:()=>Promise<T>,apply:(result:T)=>void){
    const now=++serial
    busy.value=true;error.value='';confirm.value=null
    try{const dto=await task();if(now===serial)apply(dto)}
    catch(e){if(now===serial)error.value=readableError(e)}
    finally{if(now===serial)busy.value=false}
  }
  async function commit(password:string,reload:()=>Promise<void>){
    const ticket=confirm.value
    if(!ticket||!write.value||busy.value||ticket.epoch!==session.value?.epoch)return
    const now=++serial
    busy.value=true;confirm.value=null
    try{
      const result=await ticket.action.run(life.signal,password)
      if(now!==serial)return
      const messages:Record<string,string>={SCANNED:'抽检已完成。',RESOLVED:'告警已处理。',DISMISSED:'告警已排除。',RESTRICTED:'已限制发送并结案。',PASSED:'复核通过。',REMOVED:'已驳回下架。',DRAFT:'草稿已保存，尚未生效。',CLEARED:'清账审核已通过，尚未注销。',REJECTED:'已驳回申请。',ERASED:'已注销并清除个人资料，审计记录保留。'}
      notice.value=messages[result.state]??'已生效 · 第 '+result.revision+' 版'
      await reload()
    }catch(e){if(now===serial)error.value=readableError(e)}
    finally{if(now===serial)busy.value=false}
  }
  return {write,error,notice,busy,confirm,prepare,read,load,commit}
}
