
import type {Component} from 'vue'
import {merchantId} from './decimal.ts'
export type ModuleKey = 'm1'|'m2'|'m3'|'m4'|'m5'
export type MerchantRouteId = `${ModuleKey}.${string}`
export interface RouteActor {owner:boolean;official?:boolean;permissions:readonly string[]}
export interface RouteAccess {
  allOf?:readonly string[]
  anyOf?:readonly string[]
  ownerOnly?:boolean
  when?:(actor:RouteActor)=>boolean
}
export interface MerchantRoute {
  id:MerchantRouteId
  path:string
  title:string
  navLabel?:string
  access:RouteAccess
  load:()=>Promise<{default:Component}>
}
export interface MerchantLocation {
  id:MerchantRouteId
  params:Readonly<Record<string,string>>
  query:Readonly<Record<string,string>>
}
export interface RouteOptions {
  params?:Readonly<Record<string,string>>
  query?:Readonly<Record<string,string>>
  replace?:boolean
}
const literal=/^[a-z0-9-]+$/
const name=/^[A-Za-z][A-Za-z0-9_-]{0,39}$/
const secret=/password|authorization|bearer|token|ticket|secret|credential/i
export function allowed(access:RouteAccess, actor:RouteActor | null):boolean {
  if(!actor || (access.ownerOnly&&!actor.owner)) return false
  return (access.allOf?.every(p=>actor.permissions.includes(p))??true) &&
    (access.anyOf===undefined || access.anyOf.some(p=>actor.permissions.includes(p))) &&
    (access.when===undefined || access.when(actor))
}
export function validateRoutes(routes:readonly MerchantRoute[]):void {
  const seen=new Set<string>(), paths=new Set<string>()
  for(const r of routes) {
    const parts=r.path.slice(1).split('/')
    const fingerprint=parts.map(p=>p.startsWith(':')?':':p).join('/')
    if(seen.has(r.id)||paths.has(fingerprint)||!r.path.startsWith('/')||r.id.split('.')[0]!==parts[0]||
       !parts.every(p=>literal.test(p)||(p.startsWith(':')&&name.test(p.slice(1))))||
       new Set(parts.filter(p=>p.startsWith(':'))).size!==parts.filter(p=>p.startsWith(':')).length) throw new TypeError('路由配置无效')
    seen.add(r.id);paths.add(fingerprint)
  }
}
export function matchRoute(hash:string,routes:readonly MerchantRoute[]):MerchantLocation|null {
  if (!hash.startsWith('#/') || hash.length>4096) return null
  const rest=hash.slice(1)
  const q=rest.indexOf('?')
  const path=q<0?rest:rest.slice(0,q)
  const parts=path.slice(1).split('/')
  const query:Record<string,string>=Object.create(null)
  if(q>=0) for(const [k,v] of new URLSearchParams(rest.slice(q+1))) {
    if(!name.test(k)||secret.test(k)||v.length>256||Object.hasOwn(query,k)) return null
    query[k]=v
  }
  // Exact static routes win before parametric matches.
  const sorted=[...routes].sort((a,b)=>Number(a.path.includes(':'))-Number(b.path.includes(':')))
  for(const r of sorted) {
    const segments=r.path.slice(1).split('/')
    if(segments.length!==parts.length) continue
    const params:Record<string,string>=Object.create(null)
    const ok=segments.every((segment,i)=>{
      if(!segment.startsWith(':')) return segment===parts[i]
      try {params[segment.slice(1)]=merchantId(parts[i]);return true}catch{return false}
    })
    if(ok) return {id:r.id,params:Object.freeze(params),query:Object.freeze(query)}
  }
  return null
}
export function routeHash(route:MerchantRoute, o:RouteOptions={}):string {
  const used=new Set<string>()
  const path=route.path.split('/').map(p=>{
    if(!p.startsWith(':')) return p
    const k=p.slice(1);used.add(k)
    return merchantId(o.params?.[k])
  }).join('/')
  if(Object.keys(o.params??{}).some(p=>!used.has(p))) throw new TypeError('路由参数无效')
  const query=new URLSearchParams()
  for(const [k,v] of Object.entries(o.query??{})) {
    if(!name.test(k)||secret.test(k)||v.length>256) throw new TypeError('路由参数无效')
    query.set(k,v)
  }
  return '#'+path+(query.size?'?'+query.toString():'')
}
