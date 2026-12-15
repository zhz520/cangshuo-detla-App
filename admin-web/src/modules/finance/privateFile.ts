import {record,text} from '../../features/a4/contracts.ts'

export type ReceiptImage={file:string;mime:'image/png'|'image/jpeg'}
export async function evidence(blob:File):Promise<ReceiptImage>{
  if(blob.size<100 || blob.size>1048576 || (blob.type!=='image/jpeg'&&blob.type!=='image/png'))throw new TypeError()
  const bytes=new Uint8Array(await blob.arrayBuffer())
  let input=''
  for(let i=0;i<bytes.length;i+=8192)input+=String.fromCharCode(...bytes.subarray(i,i+8192))
  return {file:btoa(input),mime:blob.type}
}
export async function privateCopy(value:unknown):Promise<Blob>{
  const v=record(value),digest=text(v.digest)
  if(v.mime!=='image/jpeg'||typeof v.file!=='string'||v.file.length>1398104||!v.file.startsWith('/9j/')
    ||!/^[0-9a-f]{64}$/.test(digest))throw new TypeError()
  const bytes=Uint8Array.from(atob(v.file),c=>c.charCodeAt(0))
  if(bytes.length<100||bytes.length>1048576)throw new TypeError()
  const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),v=>v.toString(16).padStart(2,'0')).join('')
  if(hash!==digest)throw new TypeError()
  return new Blob([bytes],{type:'image/jpeg'})
}
