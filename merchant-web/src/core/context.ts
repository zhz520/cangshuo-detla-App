
import {inject,type InjectionKey,type Ref} from 'vue'
import type {MerchantApi} from './api.ts'
import type {MerchantId} from './decimal.ts'
import type {MerchantLocation,MerchantRouteId,RouteOptions} from './routes.ts'
export interface MerchantSessionView {
  readonly clubId:MerchantId
  readonly staffId:MerchantId
  readonly clubName:string
  readonly name:string
  readonly status:string
  readonly owner:boolean
  readonly official:boolean
  readonly permissions:readonly string[]
  readonly epoch:number
}
export interface MerchantContext {
  readonly api:MerchantApi
  readonly session:Readonly<Ref<MerchantSessionView|null>>
  readonly route:Readonly<Ref<MerchantLocation|null>>
  can(permission:string):boolean
  navigate(id:MerchantRouteId,o?:RouteOptions):void
  refreshIdentity():Promise<void>
  openChat(conversationId?:MerchantId,signal?:AbortSignal):Promise<WebSocket>
  leaseBlob(blob:Blob):string
  releaseBlob(url:string):void
}
export const MERCHANT_CONTEXT:InjectionKey<MerchantContext>=Symbol('MerchantContext')
export function useMerchant():MerchantContext {
  const ctx=inject(MERCHANT_CONTEXT)
  if(!ctx) throw new Error('MerchantContext unavailable')
  return ctx
}
