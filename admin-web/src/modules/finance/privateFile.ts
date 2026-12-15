import {record,text} from '../../features/a4/contracts.ts'

export type ReceiptImage={file:string;mime:'image/png'|'image/jpeg'}
export type InvoiceAttachment=ReceiptImage|{file:string;mime:'application/pdf'}
function encode(bytes:Uint8Array):string {
  let input=''
  for(let i=0;i<bytes.length;i+=8192)input+=String.fromCharCode(...bytes.subarray(i,i+8192))
  return btoa(input)
}
export async function evidence(blob:File):Promise<ReceiptImage>{
  if(blob.size<100 || blob.size>1048576 || (blob.type!=='image/jpeg'&&blob.type!=='image/png'))throw new TypeError()
  const bytes=new Uint8Array(await blob.arrayBuffer())
  return {file:encode(bytes),mime:blob.type}
}
export async function invoiceEvidence(blob:File):Promise<InvoiceAttachment>{
  if(blob.type!=='application/pdf'&&!(!blob.type&&/\.pdf$/i.test(blob.name)))return evidence(blob)
  if(blob.size<100||blob.size>1048576)throw new TypeError()
  const bytes=new Uint8Array(await blob.arrayBuffer())
  if(!pdfHeader(bytes))throw new TypeError()
  return {file:encode(bytes),mime:'application/pdf'}
}
function pdfHeader(bytes:Uint8Array):boolean {
  return /^%PDF-(?:1\.[0-7]|2\.0)[\r\n]/.test(String.fromCharCode(...bytes.subarray(0,9)))
}
export async function privateCopy(value:unknown,allowPdf=false):Promise<Blob>{
  const v=record(value),digest=text(v.digest)
  const pdf=allowPdf&&v.mime==='application/pdf'&&v.filename==='invoice.pdf'
  if(typeof v.file!=='string'||v.file.length>1398104||!/^[0-9a-f]{64}$/.test(digest)
    ||(pdf?!v.file.startsWith('JVBERi0'):v.mime!=='image/jpeg'||!v.file.startsWith('/9j/')))throw new TypeError()
  const bytes=Uint8Array.from(atob(v.file),c=>c.charCodeAt(0))
  if(bytes.length<100||bytes.length>1048576||encode(bytes)!==v.file||pdf&&!pdfHeader(bytes))throw new TypeError()
  const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),v=>v.toString(16).padStart(2,'0')).join('')
  if(hash!==digest)throw new TypeError()
  // PDFs are attachments only. The caller never gives the browser's PDF
  // renderer an object URL, including PDFs that might contain active content.
  return new Blob([bytes],{type:pdf?'application/octet-stream':'image/jpeg'})
}
