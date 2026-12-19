import type {IncomingHttpHeaders} from 'node:http'
import {pathFor,type AdminPath} from './api.ts'
import {isExactCrudPost} from '../modules/manage/allowlist.ts'
const prefix='/platform-api/v1/'
export function bridgeAllowed(method:string|undefined,url:string|undefined):boolean {
  if((method!=='GET'&&method!=='POST')||!url?.startsWith(prefix)||url.length>1024)return false
  try {
    const [path,query,...extra]=url.split('?')
    if(!path||extra.length)return false
    if(path===prefix+'auth/login')return method==='POST'&&query===undefined
    const utf8Search = path === prefix + 'ops/manage/clubs' || path === prefix + 'ops/manage/products' ||
      path === prefix + 'ops/manage/talents' || path === prefix + 'ops/manage/cs/staff'
    const q:Record<string,string>=Object.create(null)
    if(query!==undefined)for(const field of query.split('&')){
      // Manifest values are unreserved ASCII. Reject encoded ASCII spellings, empty
      // segments and repeated keys without requiring a particular key order.
      // UTF-8 multibyte percent-encoding (%80..%FF) is allowed only for search terms on manage list pages.
      const eq = field.indexOf('=')
      if (eq < 1) return false
      const key = field.slice(0, eq), rawVal = field.slice(eq + 1)
      if (!/^[A-Za-z][A-Za-z0-9_-]{0,39}$/.test(key) || Object.hasOwn(q, key)) return false
      if (utf8Search && (key === 'q' || key === 'platform')) {
        if (!/^(?:[A-Za-z0-9_.*+-]|%[0-9A-F]{2}){0,192}$/.test(rawVal)) return false
        q[key] = decodeURIComponent(rawVal.replace(/\+/g,' '))
        if(new URLSearchParams([[key,q[key]]]).toString()!==field)return false
      } else {
        if (!/^[A-Za-z0-9_.-]{0,64}$/.test(rawVal)) return false
        q[key] = rawVal
      }
    }
    pathFor(method,path.slice(prefix.length-1) as AdminPath,q)
    return true
  }catch{return false}
}

// All limits are for the *encoded JSON envelope*, not the original file. A larger
// allowance does not authorize the endpoint: bridgeAllowed must succeed first.
export function bodyLimit(url:string):number {
  if(url===prefix+'auth/login')return 4096
  if(url===prefix+'auth/logout')return 0
  if(/^\/platform-api\/v1\/ops\/catalog\/[1-9][0-9]{0,18}\/(?:assets|disclosure)$/.test(url))return 900000
  if(/^\/platform-api\/v1\/ops\/finance\/(?:invoices\/[1-9][0-9]{0,18}\/register|claims\/[1-9][0-9]{0,18}\/proof)$/.test(url))return 1536*1024
  return 128*1024
}

// Vite is a loopback-only mirror. Never synthesize browser identity or forward
// arbitrary cookies, override headers or an independent operator signature.
const sessionCookie=/^delta_plat_sid=paw_[A-Za-z0-9_-]{43}$/
const loginSetCookie=/^delta_plat_sid=paw_[A-Za-z0-9_-]{43}; Path=\/platform-api\/v1; HttpOnly; SameSite=Strict; Max-Age=604800(?:; Secure)?$/
const clearSetCookie=/^delta_plat_sid=; Path=\/platform-api\/v1; HttpOnly; SameSite=Strict; Max-Age=0(?:; Secure)?$/
export function adminBrowserSetCookie(method:string|undefined,url:string|undefined,values:readonly string[]|undefined):string|undefined {
  if(method!=='POST'||!values)return
  const rule=url===prefix+'auth/login'?loginSetCookie:
    [prefix+'auth/logout',prefix+'auth/change-password',prefix+'auth/finance-enrollment'].includes(url??'')?clearSetCookie:undefined
  const own=values.filter(value=>value.startsWith('delta_plat_sid='))
  if(rule&&own.length===1&&rule.test(own[0]!))return own[0]
}
export function bridgeRequestAllowed(method:string|undefined,url:string|undefined,h:IncomingHttpHeaders,port:number|undefined):boolean {
  if(!url||!bridgeAllowed(method,url)||!port)return false
  if(h.host!=='127.0.0.1:'+port&&h.host!=='localhost:'+port)return false
  if(h['x-client-type']!=='PLATFORM_WEB'||(h['sec-fetch-site']!==undefined&&h['sec-fetch-site']!=='same-origin'))return false
  if((method==='POST'||h.origin!==undefined)&&h.origin!=='http://'+h.host)return false
  if(Object.keys(h).some(k=>/^(upgrade|x-operator-proof|x-club-id|x-workspace-mode|x-real-ip|via|forwarded|x-forwarded-.*|x-http-method-override|transfer-encoding|content-encoding)$/i.test(k)))return false
  const hasSessionCookie=typeof h.cookie==='string'&&sessionCookie.test(h.cookie.trim())
  if(h.cookie!==undefined&&!hasSessionCookie)return false
  if(url===prefix+'auth/login') {
    if(h.authorization!==undefined)return false
  }else if(h.authorization!==undefined&&!/^Bearer paw_[A-Za-z0-9_-]{43}$/.test(h.authorization))return false
  const exactCrud=isExactCrudPost(url.slice(prefix.length-1))
  if(exactCrud&&h['x-promotion-proof']!==undefined)return false
  const length=h['content-length']??'0'
  if(!/^(?:0|[1-9][0-9]{0,6})$/.test(length))return false
  if(method==='GET')return length==='0'&&h['idempotency-key']===undefined
  const key=h['idempotency-key']
  if(typeof key!=='string'||!/^[A-Za-z0-9_.:-]{1,128}$/.test(key)||Number(length)>bodyLimit(url))return false
  if(url!==prefix+'auth/login'&&!h.authorization&&!hasSessionCookie)return false
  if(length==='0')return url!==prefix+'auth/login'&&!exactCrud&&h['content-type']===undefined
  return /^application\/json(?:;\s*charset=utf-8)?$/i.test(h['content-type']??'')
}
