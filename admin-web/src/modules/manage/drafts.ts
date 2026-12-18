export const releaseCanActivate=(client:string,mode:string)=>client==='APP_ANDROID'&&mode==='OPTIONAL'
export const patchCanActivate=(client:string,kind:string)=>client==='APP_ANDROID'&&kind==='CONFIG'

const invalidConfig='仅支持 homeAnnouncement（最多 140 字）和 showPromoBanner（布尔值）。'

export const defaultL1Config=JSON.stringify({homeAnnouncement:''},null,2)
export function patchDraftData(form:{
  patchKind:'CONFIG'|'NATIVE_PATCH';baseVersionCode:number;downloadUrl:string;patchSha256:string
  patchSignature:string;patchBytes:number;configText:string
}){
  if(form.patchKind==='NATIVE_PATCH')return {baseVersionCode:form.baseVersionCode,
    downloadUrl:form.downloadUrl,patchSha256:form.patchSha256,patchSignature:form.patchSignature,
    patchBytes:form.patchBytes,configJson:{}}
  const data:unknown=JSON.parse(form.configText||'{}')
  if(!data||typeof data!=='object'||Array.isArray(data))throw new SyntaxError(invalidConfig)
  const configJson:Record<string,boolean|string>={}
  for(const [key,value] of Object.entries(data)){
    if(key==='showPromoBanner'&&typeof value==='boolean')configJson[key]=value
    else if(key==='homeAnnouncement'&&typeof value==='string'&&value.length<=140&&!/[\x00-\x1f<>]/.test(value))configJson[key]=value
    else throw new SyntaxError(invalidConfig)
  }
  return {baseVersionCode:0,downloadUrl:'',patchSha256:'',patchSignature:'',patchBytes:0,configJson}
}

export function channelCredentialDraft(channel:string,fields:Record<string,string>):Record<string,string>|undefined{
  const entries=Object.entries(fields).filter(([,value])=>value.trim().length>0)
  if(!entries.length)return undefined
  if(channel==='SMS_ALIYUN'&&(entries.length!==2||!fields.accessKeyId?.trim()||!fields.accessKeySecret?.trim()))
    throw new TypeError('短信凭据须成对填写；两项均留空可保留原配置。')
  return Object.fromEntries(entries)
}
