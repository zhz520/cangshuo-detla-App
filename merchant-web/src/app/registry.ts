
import {validateRoutes,type MerchantRoute,type ModuleKey} from '../core/routes.ts'
export const modules: readonly {key:ModuleKey;name:string;icon:'home'|'orders'|'chat'|'catalog'|'finance'}[] = [
  {key:'m1',name:'工作台',icon:'home'},
  {key:'m2',name:'订单与售后',icon:'orders'},
  {key:'m3',name:'客服与业绩',icon:'chat'},
  {key:'m4',name:'商品与达人',icon:'catalog'},
  {key:'m5',name:'财务与我的',icon:'finance'},
]
const exportsByFile=import.meta.glob<Record<string,readonly MerchantRoute[]>>('../features/m[1-5]/routes.ts',{eager:true})
export const routes=modules.flatMap(({key})=>exportsByFile['../features/'+key+'/routes.ts']?.[key+'Routes']??[])
validateRoutes(routes)
