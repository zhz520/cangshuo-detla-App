import {inject,type InjectionKey,type Ref} from 'vue'
import type { AdminApi } from './api.ts'
import type { AdminLocation, AdminRouteId, RouteOptions } from './routes.ts'
export interface AdminSessionView {
  readonly actorId:string
  readonly permissions:readonly string[]
  readonly roles:readonly string[]
  readonly expiresAt:string
  readonly epoch:number
  readonly independent?:boolean
  readonly passwordChangeRequired?:boolean
  readonly financeEnrollmentAllowed?:boolean
  readonly financiallyAccredited?:boolean
}
export interface AdminContext {
  readonly api:AdminApi
  readonly session:Readonly<Ref<AdminSessionView|null>>
  readonly route:Readonly<Ref<AdminLocation|null>>
  can(permission:string):boolean
  navigate(id:AdminRouteId,o?:RouteOptions):void
  refreshIdentity():Promise<void>
}
export const ADMIN_CONTEXT:InjectionKey<AdminContext>=Symbol('AdminContext')
export function useAdmin():AdminContext{
  const state=inject(ADMIN_CONTEXT)
  if(!state)throw new Error('Admin context unavailable')
  return state
}
