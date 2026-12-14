import { onBeforeUnmount, ref, shallowRef } from 'vue'
import { useMerchant } from '../../core/context'
import { formatCents } from '../../core/decimal'
import type { Decode, MerchantPath, Query } from '../../core/api'

export const centsText = (value: string) => '¥' + formatCents(value)
export const timeText = (value: string | null) => value?.replace('T', ' ') ?? '—'
export function faultCode(e: unknown) {
  if (!e || typeof e !== 'object') return null
  const value = Reflect.get(e, 'code')
  if (typeof value === 'number' && value > 0) return value
  const status = Reflect.get(e,'status')
  return typeof status === 'number' && status >= 400 ? status * 100 : null
}
export function failureText(e: unknown) {
  switch (faultCode(e)) {
    case 40000: return '请检查输入后再试。'
    case 40100: return '会话已失效，请重新登录。'
    case 40203: return '微信分账授权未通过，操作未放行。'
    case 40301: case 40302: return '当前门店未授权此操作。'
    case 40400: return '记录不存在，或此能力未开放。'
    case 40900: return '重试内容与原操作不一致，请先刷新核对结果。'
    case 40904: return '不能使用自己或关联主体的推广码。'
    case 40906: return '存在未结算或待核验事项。'
    case 40907: return '记录状态已改变，请刷新后重新核对。'
    case 42900: return '请求过多，请稍后再试。'
    case 50300: return '服务当前不可用。'
    default: return '无法确认请求结果，请先核对记录。'
  }
}
export function usePanel<T>(loader: (signal:AbortSignal)=>Promise<T>) {
  const data=shallowRef<T|null>(null), state=ref<'idle'|'loading'|'ready'|'error'>('idle')
  const error=ref(''), code=ref<number|null>(null)
  let running: AbortController|undefined
  const load=async()=>{
    running?.abort()
    const operation=running=new AbortController()
    state.value='loading';data.value=null;error.value='';code.value=null
    try {
      const result=await loader(operation.signal)
      if(!operation.signal.aborted){data.value=result;state.value='ready'}
    } catch(e) {
      if(!operation.signal.aborted){state.value='error';error.value=failureText(e);code.value=faultCode(e)}
    }
  }
  const clear=()=>{running?.abort();data.value=null;state.value='idle'}
  onBeforeUnmount(clear)
  return {data,state,error,code,load,clear}
}
export function useAction() {
  const merchant=useMerchant()
  const busy=ref(false), error=ref(''), note=ref(''), canRetry=ref(false)
  let pending:((signal:AbortSignal)=>Promise<void>)|null=null
  let active:AbortController|undefined
  const clear=()=>{active?.abort();active=undefined;pending=null;busy.value=false;canRetry.value=false;note.value='';error.value=''}
  onBeforeUnmount(clear)
  const retry=async()=>{
    if(!pending||busy.value)return
    busy.value=true;canRetry.value=false;error.value='';note.value=''
    const operation=active=new AbortController()
    try { await pending(operation.signal); pending=null }
    catch (e) {
      if (!operation.signal.aborted) {
        const code=faultCode(e)
        if (code!==null && code>=40000 && code<50000)pending=null
        error.value=failureText(e);canRetry.value=pending!==null
      }
    } finally {if(active===operation)busy.value=false}
  }
  const submit=<T>(method:'POST'|'PUT'|'DELETE',path:MerchantPath,
    options:{decode:Decode<T>;query?:Query;body?:unknown},
    success:(result:T)=>void, message='已保存')=>{
    if(busy.value||pending)return
    try {
      const draft=merchant.api.prepareWrite<T>(method,path,options)
      pending=async signal=>{
        const result=await draft.run(signal)
        if(signal.aborted)return
        success(result)
        note.value=message
      }
      void retry()
    } catch(e){error.value=failureText(e)}
  }
  function beforeSubmit(enabled:boolean) {return enabled&&!busy.value&&!canRetry.value}
  function reject(message:string) {error.value=message;note.value=''}
  return {busy,error,note,canRetry,clear,retry,submit,beforeSubmit,reject}
}
