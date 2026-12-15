const root='/ops/catalog/'
const resources='(?:products|categories|banners|news|assets|invites)'
const id='[1-9][0-9]{0,18}'
const base=root+id+'/'
const list=new RegExp('^'+base+resources+'$')
const detail=new RegExp('^'+base+resources+'/'+id+'$')
const store=new RegExp('^'+base+'storefront$')
const disclosure=new RegExp('^'+base+'disclosure$')
export function allowed(method:'GET'|'POST',path:string):readonly string[]|undefined {
  if(!path.startsWith(root)||!/^[A-Za-z0-9/-]+$/.test(path)||
    path.split('/').some(p=>/^\d{19}$/.test(p)&&p>'9223372036854775807'))return
  if(method==='GET'){
    if(path===root+'clubs'||list.test(path))return ['page']
    if(detail.test(path)||store.test(path))return []
  }else if(method==='POST'&&(list.test(path)||store.test(path)||disclosure.test(path)))return []
}
