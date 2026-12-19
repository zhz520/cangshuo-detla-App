import type {IncomingHttpHeaders} from 'node:http'
import {pathFor,type MerchantPath} from './api.ts'
const root='/merchant-api/v1'
const chat=root+'/ws/chat'

// Java owns staff/club authorization. Do not let a foreign API become an SPA
// success, or upgrade an arbitrary API request to a WebSocket in local preview.
const merchCookie=/^delta_merch_sid=[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/
const loginSetCookie=/^delta_merch_sid=[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+; Path=\/merchant-api\/v1; HttpOnly; SameSite=Strict; Max-Age=604800(?:; Secure)?$/
const clearSetCookie=/^delta_merch_sid=; Path=\/merchant-api\/v1; HttpOnly; SameSite=Strict; Max-Age=0(?:; Secure)?$/
export function merchantBrowserSetCookie(method:string|undefined,url:string|undefined,values:readonly string[]|undefined):string|undefined {
  if(!values)return
  const issue=(method==='POST'&&url===root+'/auth/password-login')||(method==='GET'&&url===root+'/auth/session')
  const clear=method==='POST'&&(url===root+'/auth/logout'||url===root+'/auth/change-password')
  const rule=issue?loginSetCookie:clear?clearSetCookie:undefined
  const own=values.filter(value=>value.startsWith('delta_merch_sid='))
  if(rule&&own.length===1&&rule.test(own[0]!))return own[0]
}
export function merchantRequestAllowed(method:string|undefined,url:string|undefined,h:IncomingHttpHeaders,port:number|undefined):boolean {
  if(!method||!url||url.length>2048||!port||!['127.0.0.1:'+port,'localhost:'+port].includes(h.host??''))return false
  if(h['sec-fetch-site']!==undefined&&!['same-origin','none'].includes(String(h['sec-fetch-site'])))return false
  if(h.origin!==undefined&&h.origin!=='http://'+h.host)return false
  if(Object.keys(h).some(k=>/^(x-operator-proof|x-real-ip|via|forwarded|x-forwarded-.*|x-http-method-override|transfer-encoding|content-encoding)$/i.test(k)))return false
  if(h.upgrade!==undefined||url===chat) {
    const protocol=h['sec-websocket-protocol']
    return method==='GET'&&url===chat&&h.upgrade?.toLowerCase()==='websocket'&&h.origin!==undefined&&
      h.authorization===undefined&&typeof protocol==='string'&&/^delta\.chat\.v1,\s*ticket\.[A-Za-z0-9_-]{43}$/.test(protocol)
  }
  if(/^\/media\/public\/[0-9a-f]{64}\.(?:jpg|png|wav|m4a)$/.test(url))
    return (method==='GET'||method==='HEAD')&&h.authorization===undefined&&h['x-club-id']===undefined
  if(!url.startsWith(root+'/')||h['x-client-type']!=='MERCHANT_WEB'||h['x-workspace-mode']!=='MERCHANT_MODE')return false
  const [path,query,...extra]=url.slice(root.length).split('?')
  if(!path||extra.length)return false
  const fields:Record<string,string>=Object.create(null)
  for(const [name,value] of new URLSearchParams(query??'')){
    if(Object.hasOwn(fields,name)||/password|token|ticket|secret|credential|phone|mobile|nickname|email/i.test(name))return false
    fields[name]=value
  }
  try {if(pathFor(path as MerchantPath,fields)!==url)return false}catch{return false}
  if(path.startsWith('/auth/')){
    if(query!==undefined||h['x-club-id']!==undefined)return false
    if(path==='/auth/session') { if(method!=='GET')return false }
    else if(method!=='POST')return false
    else if(path==='/auth/password-login'?h.authorization!==undefined:(path!=='/auth/logout'&&path!=='/auth/change-password'))return false
  }
  if(path.startsWith('/ws/')&&(path!=='/ws/ticket'||method!=='POST'||query!==undefined))return false
  const ownerDecision=path==='/web/closure-ticket/decision'
  if(path.startsWith('/web/closure-ticket')){
    if(query!==undefined||((method!=='GET'||path!=='/web/closure-ticket')&&(method!=='POST'||!ownerDecision)))return false
  }
  if(path==='/web/invoices'){
    if(method!=='GET'&&method!=='POST')return false
    if(query!==undefined&&(method!=='GET'||!/^page=[1-9][0-9]{0,5}$/.test(query)))return false
  }
  const hasSessionCookie=typeof h.cookie==='string'&&merchCookie.test(h.cookie.trim())
  if(path==='/reports/analytics' && (method!=='GET' || !hasSessionCookie || h.authorization!==undefined ||
    typeof h['x-club-id']!=='string' || !/^[1-9][0-9]{0,18}$/.test(h['x-club-id']) ||
    BigInt(h['x-club-id'])>9223372036854775807n))return false
  if(h.cookie!==undefined&&!hasSessionCookie)return false
  if(h.authorization!==undefined&&!/^Bearer [A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/.test(h.authorization))return false
  const length=h['content-length']??'0'
  if(!/^(?:0|[1-9][0-9]{0,6})$/.test(length))return false
  if(method==='GET')return length==='0'&&h['idempotency-key']===undefined
  if(!['POST','PUT','PATCH','DELETE'].includes(method)||h.origin===undefined||!h['idempotency-key'])return false
  if(path!=='/auth/password-login'&&!h.authorization&&!hasSessionCookie)return false
  if(ownerDecision)return Number(length)>0&&Number(length)<=2048&&
    /^application\/json(?:;\s*charset=utf-8)?$/i.test(h['content-type']??'')
  if(length==='0')return path!=='/auth/password-login'&&h['content-type']===undefined
  if(/^multipart\/form-data;\s*boundary=/i.test(h['content-type']??'')){
    if(method!=='POST')return false
    if(path==='/media')return Number(length)<=6*1024*1024
    return /^\/(?:license\/[0-9]+\/publish|withdraws\/[1-9][0-9]*\/evidence)$/.test(path)&&Number(length)<=3*1024*1024
  }
  return Number(length)<=(path==='/auth/password-login'?4096:128*1024)&&/^application\/json(?:;\s*charset=utf-8)?$/i.test(h['content-type']??'')
}
