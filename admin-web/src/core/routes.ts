import type { Component } from 'vue'
import { cursor } from './decimal.ts'
export type Page='a1'|'a2'|'a3'|'a3b'|'a4'|'a5'|'a6'|'a7'|'a8'|'a9'|'a10'|'a11'|'a12'|'a13'|'a14'|'a15'
export type AdminRouteId=`${Page}.${string}`
export interface RouteAccess { allOf?:readonly string[];anyOf?:readonly string[] }
export interface AdminRoute {id:AdminRouteId;path:string;title:string;navLabel?:string;access:RouteAccess;load:()=>Promise<{default:Component}>}
export interface AdminLocation {id:AdminRouteId;params:Readonly<Record<string,string>>;query:Readonly<Record<string,string>>}
export interface RouteOptions {params?:Readonly<Record<string,string>>;query?:Readonly<Record<string,string>>;replace?:boolean}
export const groups:readonly { title:string;icon:number;pages:readonly Page[] }[]=[
  {title:'平台大盘',icon:1,pages:['a1']},{title:'俱乐部与直营',icon:2,pages:['a2','a3','a3b']},
  {title:'收佣与账务',icon:3,pages:['a4','a5','a6']},{title:'招商推广',icon:4,pages:['a13','a14','a15']},
  {title:'合规与风控',icon:5,pages:['a7','a8','a9']},{title:'客户端与协议',icon:6,pages:['a10','a11']},
  {title:'系统管理',icon:7,pages:['a12']},
]
export function allowed(access:RouteAccess,grants:readonly string[]):boolean{
  return (access.allOf?.every(p=>grants.includes(p))??true)&&(access.anyOf?.some(p=>grants.includes(p))??true)
}
const name=/^[A-Za-z][A-Za-z0-9_]{0,39}$/
const literal=/^[a-z0-9-]+$/
const secret=/password|authorization|bearer|token|ticket|secret|credential|proof/i
function segments(v:string){return v.slice(1).split('/')}
export function validateRoutes(routes:readonly AdminRoute[]){
  const ids=new Set<string>(),paths=new Set<string>()
  for(const route of routes) {
    const parts=segments(route.path),prefix=route.id.split('.')[0]
    const normalized=parts.map(s=>s.startsWith(':')?':':s).join('/')
    if(!route.path.startsWith('/')||parts[0]!==prefix||ids.has(route.id)||paths.has(normalized)||
      !/^a(?:[1-9]|1[0-5]|3b)\.[a-z][a-z0-9-]+$/.test(route.id)||
      parts.some(p=>p.startsWith(':')?!name.test(p.slice(1)):!literal.test(p)))throw new TypeError('平台路由定义无效')
    ids.add(route.id);paths.add(normalized)
  }
}
function queryOf(value:string):Record<string,string>{
  const out:Record<string,string>=Object.create(null)
  if(value.length>480)throw new TypeError()
  for(const [k,v] of new URLSearchParams(value)){
    if(!name.test(k)||secret.test(k)||k in out||!/^[-.A-Za-z0-9_]{0,48}$/.test(v))throw new TypeError()
    out[k]=v
  }
  return out
}
export function toHash(route:AdminRoute,o:RouteOptions={}):string{
  const parts=segments(route.path).map(p=>{
    if(!p.startsWith(':'))return p
    const v=o.params?.[p.slice(1)]
    cursor(v)
    if(v==='0')throw new TypeError()
    return v as string
  })
  const q=new URLSearchParams(o.query).toString()
  queryOf(q)
  return '#/'+parts.join('/')+(q?'?'+q:'')
}
export function locate(hash:string,routes:readonly AdminRoute[]):AdminLocation|null{
  try{
    if(!hash.startsWith('#/')||hash.length>640)return null
    const [path,q,...extra]=hash.slice(1).split('?')
    if(!path||extra.length)return null
    const parts=segments(path),query=queryOf(q??'')
    for(const route of routes){
      const pattern=segments(route.path)
      if(parts.length!==pattern.length)continue
      const params:Record<string,string>=Object.create(null)
      if(pattern.every((value,n)=>{
        const p=parts[n]
        if(!value.startsWith(':'))return p===value
        if(!p||p==='0'||!/^[1-9][0-9]{0,18}$/.test(p))return false
        cursor(p)
        params[value.slice(1)]=p
        return true
      }))return {id:route.id,params,query}
    }
  }catch{/* fail closed */}
  return null
}
