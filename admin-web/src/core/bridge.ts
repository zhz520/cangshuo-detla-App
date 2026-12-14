import {pathFor,type AdminPath} from './api.ts'
const prefix='/platform-api/v1/'
export function bridgeAllowed(method:string|undefined,url:string|undefined):boolean {
  if((method!=='GET'&&method!=='POST')||!url?.startsWith(prefix)||url.length>1024)return false
  try {
    const [path,query,...extra]=url.split('?')
    if(!path||extra.length)return false
    if(path===prefix+'auth/login')return method==='POST'&&query===undefined
    const q:Record<string,string>=Object.create(null)
    for(const [name,value] of new URLSearchParams(query??'')) {
      if(Object.hasOwn(q,name))return false
      q[name]=value
    }
    pathFor(method,path.slice(prefix.length-1) as AdminPath,q)
    return true
  }catch{return false}
}
