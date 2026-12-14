import {onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {readableError,type AdminPath,type Decode} from '../../core/api.ts'
export function useRead<T>(permission:string,path:AdminPath,decode:Decode<T>,needed:()=>boolean=()=>true){
  const {api,session,can}=useAdmin()
  const page=ref(1),data=shallowRef<T|null>(null),busy=ref(false),error=ref('')
  let operation=0,ac:AbortController|undefined
  async function load():Promise<void>{
    ac?.abort()
    const serial=++operation,epoch=session.value?.epoch
    data.value=null;error.value='';busy.value=false
    if(epoch===undefined||!can(permission)||!needed())return
    const controller=new AbortController()
    ac=controller
    busy.value=true
    try{
      const result=await api.get(path,{decode,query:{page:page.value},signal:controller.signal})
      if(serial===operation&&session.value?.epoch===epoch&&can(permission)&&needed())data.value=result
    }catch(e){if(serial===operation&&session.value?.epoch===epoch&&!controller.signal.aborted)error.value=readableError(e)}
    finally{if(serial===operation)busy.value=false}
  }
  function go(n:number):void{
    if(!Number.isInteger(n)||n<1||n>1000000||busy.value||page.value===n)return
    page.value=n
  }
  watch([page,()=>session.value?.epoch,()=>can(permission),needed],()=>{void load()},{immediate:true})
  onBeforeUnmount(()=>{operation++;ac?.abort();data.value=null})
  return {page,data,busy,error,go,load}
}
