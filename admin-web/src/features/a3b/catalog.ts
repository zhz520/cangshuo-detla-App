import {adminId,formatCents} from '../../core/decimal.ts'
import type {AdminPath} from '../../core/api.ts'

export const sections={
  products:'商品与规格',categories:'游戏分类',banners:'轮播海报',news:'公告',
  assets:'店铺素材',storefront:'门店与证照',invites:'邀请码',
} as const
export type Section=keyof typeof sections
export type ListKind=Exclude<Section,'storefront'>|'clubs'
export const clientLabels={APP_ANDROID:'Android',APP_IOS:'iOS',APP_HARMONY:'鸿蒙',H5_WECHAT:'微信网页',H5_BROWSER:'浏览器'}
export const fields={REGION:'游戏区服',GAME_ID:'游戏 ID',TIER:'段位',NOTE:'备注'}
export interface Sku{id:string;name:string;unit:string;price:string;active:boolean;clients:string[]}
export function newSku():Sku{return {id:'',name:'',unit:'单',price:'',active:true,clients:[]}}
export const endpoint=(club:string,kind:Section|'disclosure',id=''):AdminPath=>
  `/ops/catalog/${adminId(club)}/${kind}${id?'/'+adminId(id):''}`
function check(value:unknown,msg='响应与当前店铺不一致。'):asserts value{
  if(!value)throw new Error(msg)
}
function record(v:unknown):Record<string,unknown>{check(v&&typeof v==='object'&&!Array.isArray(v));return v as Record<string,unknown>}
function list(v:unknown):unknown[]{check(Array.isArray(v));return v}
function str(v:unknown):string{check(typeof v==='string');return v}
function opt(v:unknown):string{return v==null?'':str(v)}
function refId(v:unknown):string{return v==null?'':adminId(v)}
function bool(v:unknown):boolean {
  if(v===true||v===1||v==='1')return true
  check(v===false||v===0||v==='0'||v==null);return false
}
function integer(v:unknown,defaultValue=0):number{
  if(v==null)return defaultValue
  check(typeof v==='number'||(typeof v==='string'&&/^-?\d+$/.test(v)))
  const n=Number(v);check(Number.isSafeInteger(n));return n
}
export function amount(raw:string):string {
  check(/^(?:0|[1-9]\d{0,7})(?:[.]\d{1,2})?$/.test(raw),'价格请填写正数，最多两位小数。')
  const [yuan='0',fen='']=raw.split('.')
  const n=BigInt(yuan)*100n+BigInt(fen.padEnd(2,'0'))
  check(n>0n&&n<=2147483647n,'价格须在 0.01 到 21474836.47 元之间。')
  return n.toString()
}
function memberList(raw:unknown,allowed:object){
  const values=list(raw).map(str)
  check(new Set(values).size===values.length&&values.every(k=>Object.hasOwn(allowed,k)))
  return values
}
export function pageFor(club:string,page:number){
  return (value:unknown)=>{
    const root=record(value)
    check(root.clubId===club&&root.page===page&&typeof root.more==='boolean')
    const items=list(root.items).map(item=>{
      const r=record(item)
      return {id:adminId(r.id),title:str(r.title),active:bool(r.active),official:bool(r.official),
        parentId:refId(r.parentId),parentTitle:opt(r.parentTitle),android:bool(r.android),hot:bool(r.hot),
        game:opt(r.game),sortOrder:integer(r.sortOrder),mime:opt(r.mime),byteCount:integer(r.byteCount),
        platformOwned:bool(r.platformOwned),pinned:bool(r.pinned),code:opt(r.code),expired:bool(r.expired),
        joined:integer(r.joined),maxUses:integer(r.maxUses)}
    })
    check(items.length<=30&&new Set(items.map(i=>i.id)).size===items.length)
    return {items,more:root.more}
  }
}
export type Page=ReturnType<ReturnType<typeof pageFor>>
export type Row=Page['items'][number]
export function blank(){
  return {id:'',version:'',title:'',description:'',game:'',platform:'全平台',mediaId:'',categoryId:'',sortOrder:0,
    hot:false,active:false,mode:'NORMAL',serviceReviewed:false,skus:[newSku()],addons:[] as string[],photos:[] as string[],
    categoryTitle:'',parentId:'',orderFields:[] as string[],productId:'',summary:'',body:'',pinned:false,
    notice:'',hours:'',subject:'',hasImage:false,published:false,revision:'0',verificationReady:false,
    code:'',joined:0,maxUses:0,expired:false}
}
export type Editor=ReturnType<typeof blank>
export function detailFor(club:string,id:string,kind:Section){
  return (value:unknown):Editor=>{
    const r=record(value)
    check(r.clubId===club&&adminId(r.id)===id&&/^[0-9a-f]{64}$/.test(str(r.version)))
    const form={...blank(),id,version:str(r.version),title:str(r.title),sortOrder:integer(r.sortOrder),
      active:bool(r.active),mediaId:refId(r.mediaId)}
    switch(kind) {
      case 'products':
        form.description=str(r.description);form.game=str(r.game);form.platform=str(r.platform)
        form.categoryId=adminId(r.categoryId);form.categoryTitle=str(record(r.category).name)
        form.mode=str(r.mode);check(['NORMAL','CONSULT','PAUSED'].includes(form.mode))
        form.hot=bool(r.hot)
        form.skus=list(r.skus).map(raw=>{
          const s=record(raw)
          return {id:adminId(s.id),name:str(s.name),unit:str(s.unit),price:formatCents(str(s.priceCents)),
            active:bool(s.active),clients:memberList(s.clients,clientLabels)}
        })
        if(!form.skus.length)form.skus.push(newSku())
        form.addons=list(r.addons).map(item=>{
          const a=record(item);return str(a.name)+' · ¥'+formatCents(str(a.priceCents))
        })
        form.photos=list(r.photos).map(item=>adminId(record(item).id))
        break
      case 'categories':
        form.parentId=refId(r.parentId)
        form.orderFields=memberList(typeof r.orderFields==='string'?JSON.parse(r.orderFields):r.orderFields??[],fields)
        break
      case 'banners': form.productId=refId(r.productId);break
      case 'news': form.summary=str(r.summary);form.body=str(r.body);form.pinned=bool(r.pinned);break
      case 'storefront':
        form.notice=str(r.notice);form.hours=str(r.hours);form.subject=str(r.subject);form.hasImage=bool(r.hasImage)
        form.published=bool(r.published);form.verificationReady=bool(r.verificationReady)
        form.revision=String(r.revision);check(/^(?:0|[1-9]\d{0,18})$/.test(form.revision));break
      case 'invites':form.code=str(r.code);form.maxUses=integer(r.maxUses);form.joined=integer(r.joined);form.expired=bool(r.expired);break
      default: throw new Error()
    }
    return form
  }
}
function payload(kind:Section,f:Editor){
  const title=f.title.trim()
  check(title,'请填写标题或名称。')
  const base={title,sortOrder:integer(f.sortOrder),active:f.active}
  switch(kind){
    case 'products':{
      check(f.mediaId&&f.categoryId,'请先选择分类和商品封面。')
      check(f.skus.length>0&&f.skus.length<=100,'请输入 1 至 100 项规格。')
      check(!f.active||(f.serviceReviewed&&f.skus.some(s=>s.active)),'上架需至少一项启用规格，并确认服务内容已审核。')
      const skus=f.skus.map(s=>{
        const clients=s.active&&f.active?memberList(s.clients,clientLabels):[]
        check(!s.active||!f.active||clients.length>0,'请为每项启用规格勾选已审核的客户端。')
        return {id:s.id?adminId(s.id):null,name:s.name.trim(),unit:s.unit.trim(),priceCents:amount(s.price),active:s.active,clients}
      })
      return {...base,categoryId:adminId(f.categoryId),game:f.game.trim(),platform:f.platform.trim(),
        mediaId:adminId(f.mediaId),hot:f.hot,description:f.description.trim(),mode:f.mode,serviceReviewed:f.active&&f.serviceReviewed,skus}
    }
    case 'categories':return {...base,parentId:f.parentId?adminId(f.parentId):null,orderFields:memberList(f.orderFields,fields)}
    case 'banners':
      check(f.mediaId,'请选择海报图片。')
      return {...base,mediaId:adminId(f.mediaId),productId:f.productId?adminId(f.productId):null}
    case 'news':return {...base,mediaId:f.mediaId?adminId(f.mediaId):null,summary:f.summary.trim(),body:f.body.trim(),pinned:f.pinned}
    case 'storefront':return {title,notice:f.notice.trim(),hours:f.hours.trim(),mediaId:f.mediaId?adminId(f.mediaId):null}
    case 'invites':return {title,active:f.active,code:f.code.trim(),maxUses:integer(f.maxUses)}
    default:throw new Error()
  }
}
export function command(kind:Section,form:Editor,remove=false){
  check(!remove||form.id,'不能删除尚未保存的记录。')
  return {id:form.id?adminId(form.id):null,version:form.version||null,remove,value:remove?null:payload(kind,form)}
}
export function resultFor(club:string,id='') {
  return (value:unknown)=>{
    const r=record(value);check(r.clubId===club&&(!id||r.id===id));return adminId(r.id)
  }
}
export function previewFor(club:string,id:string){
  return (value:unknown)=>{
    const r=record(value)
    resultFor(club,id)(value)
    const mime=str(r.mime),encoded=str(r.base64)
    check(['image/jpeg','audio/wav'].includes(mime)&&encoded.length>0&&encoded.length<=1400000)
    const bytes=Uint8Array.from(atob(encoded),c=>c.charCodeAt(0))
    return {mime,content:new Blob([bytes],{type:mime})}
  }
}
export async function uploadFile(file:File,license:boolean){
  check(file.size>0&&file.size<=655360,'文件应不超过 640 KiB。')
  const mime=file.type==='audio/x-wav'?'audio/wav':file.type
  check(['image/jpeg','image/png'].includes(mime)||(!license&&mime==='audio/wav'),'请上传 JPG、PNG 或支持的 WAV 语音。')
  const bytes=new Uint8Array(await file.arrayBuffer())
  let raw=''
  for(let i=0;i<bytes.length;i+=8192)raw+=String.fromCharCode(...bytes.subarray(i,i+8192))
  return {mime,base64:btoa(raw)}
}
