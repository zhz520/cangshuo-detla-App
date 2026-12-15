<script setup lang="ts">
import {ref,watch,onBeforeUnmount} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId} from '../../core/decimal.ts'
import {obj} from './contracts.ts'
import {useDesk} from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

const {session}=useAdmin()
const {write,error,notice,busy,confirm,prepare,load,read,commit}=useDesk('A7')
const club=ref(''),kind=ref<'STORE'|'CARD'>('STORE'),after=ref('0')
const stages:Record<string,string>={WAIT_SCAN:'待安全扫描',WAIT_OWNER:'待店主审核',PUBLISHED:'已发布',UPLOAD:'已上传',DISPLAY:'商业展示中'}
function contentType(x:unknown){
  if(x!=='audio/wav'&&x!=='image/png'&&x!=='image/jpeg')throw new TypeError()
  return x
}
function list(v:unknown){
  const r=obj(v)
  if((r.kind!=='CARD'&&r.kind!=='STORE')||!Array.isArray(r.items)||r.items.length>51||typeof r.more!=='boolean')throw new TypeError()
  return {clubId:adminId(r.clubId),kind:r.kind,more:r.more,items:r.items.map(x=>{
    const e=obj(x)
    if(typeof e.stage!=='string'||!Object.hasOwn(stages,e.stage)||typeof e.passed!=='boolean')throw new TypeError()
    return {id:adminId(e.itemId),revision:adminId(e.revision),mime:contentType(e.mime),stage:e.stage,passed:e.passed}
  })}
}
const limit=1024*1024
function part(v:unknown){
  const p=obj(v)
  if(typeof p.data!=='string'||p.data.length>1398104||typeof p.chunk!=='number'||typeof p.bytes!=='number'||!Number.isInteger(p.bytes)||
     p.bytes<1||p.bytes>5*limit||typeof p.snapshot!=='string'||!/^[a-f0-9]{64}$/.test(p.snapshot)||
     typeof p.digest!=='string'||!/^[a-f0-9]{64}$/.test(p.digest))throw new TypeError()
  return {mime:contentType(p.mime),bytes:p.bytes,chunk:p.chunk,digest:p.digest,snapshot:p.snapshot,data:p.data}
}
type Item=ReturnType<typeof list>['items'][number]
const inventory=ref<ReturnType<typeof list>>(),preview=ref<{url:string;item:Item;snapshot:string}>(),audio=ref<HTMLAudioElement>()
function release(){
  if(audio.value){audio.value.pause();audio.value.removeAttribute('src');audio.value.load()}
  if(preview.value)URL.revokeObjectURL(preview.value.url)
  preview.value=undefined;confirm.value=null
}
function reset(){release();inventory.value=undefined;notice.value='';after.value='0'}
watch(()=>session.value?.epoch,reset)
onBeforeUnmount(release)
async function refresh(cursor=after.value){
  release();inventory.value=undefined
  const id=club.value
  try{adminId(id)}catch{error.value='请输入有效的俱乐部编号。';return}
  await load(()=>read('/ops/publishing/media',list,{clubId:id,kind:kind.value,after:cursor}),v=>{
    if(v.clubId!==id||v.kind!==kind.value)throw new TypeError()
    inventory.value=v;after.value=cursor
  })
}
async function open(item:Item){
  const d=inventory.value;if(!d||!write.value)return
  release();notice.value=''
  const query={clubId:d.clubId,kind:d.kind,itemId:item.id,revision:item.revision,purpose:'MODERATION'}
  await load(async()=>{
    const getChunk=(chunk:number)=>read('/ops/publishing/preview',part,{...query,chunk})
    const first=await getChunk(0)
    if(first.mime!==item.mime)throw new TypeError()
    const bytes=new Uint8Array(first.bytes)
    for(let i=0;i*limit<first.bytes;i++){
      const p=i===0?first:await getChunk(i)
      if(p.chunk!==i||p.snapshot!==first.snapshot||p.digest!==first.digest||p.mime!==first.mime||p.bytes!==first.bytes)throw new TypeError()
      const raw=atob(p.data)
      if(raw.length!==Math.min(limit,first.bytes-i*limit))throw new TypeError()
      for(let k=0;k<raw.length;k++)bytes[i*limit+k]=raw.charCodeAt(k)
    }
    const digest=new Uint8Array(await crypto.subtle.digest('SHA-256',bytes))
    if(Array.from(digest,b=>b.toString(16).padStart(2,'0')).join('')!==first.digest)throw new TypeError()
    return {asset:new Blob([bytes],{type:item.mime}),snapshot:first.snapshot}
  },v=>{preview.value={url:URL.createObjectURL(v.asset),item,snapshot:v.snapshot}})
}
function review(allow:boolean){
  const d=inventory.value,p=preview.value
  if(!d||!p)return
  prepare('/ops/publishing/media',{clubId:d.clubId,kind:d.kind,itemId:p.item.id,revision:p.item.revision,snapshot:p.snapshot,allow},
    '俱乐部 '+d.clubId+' · 素材 '+p.item.id+' · '+(allow?'通过平台内容复核，不替代安全扫描和商家发布。':
      d.kind==='CARD'?'驳回并撤下该语音。':'驳回下架。关联商品将停售，海报、公告和价目图将撤下。'))
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head"><div><h1>音视图复核</h1><p>仅用于核验经营素材和达人语音，不展示私聊附件、证照或财务凭证。</p></div></header>
    <form class="ui-panel ui-toolbar" @submit.prevent="refresh('0')">
      <input v-model.trim="club" class="ui-input" required maxlength="19" placeholder="俱乐部编号" aria-label="俱乐部编号" :disabled="busy" @input="reset">
      <select v-model="kind" class="ui-input" aria-label="素材类型" :disabled="busy" @change="reset">
        <option value="STORE">经营素材</option><option value="CARD">达人语音</option>
      </select>
      <button class="ui-btn ui-btn--primary" :disabled="busy">查询</button>
    </form>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <section v-if="preview" class="ui-panel">
      <h2>内容复核 · {{preview.item.id}}</h2>
      <audio v-if="preview.item.mime==='audio/wav'" :src="preview.url" ref="audio" controls controlslist="nodownload"></audio>
      <img v-else :src="preview.url" alt="待复核经营素材" referrerpolicy="no-referrer">
      <div class="ui-toolbar">
        <button class="ui-btn" @click="release">关闭预览</button>
        <button v-if="!preview.item.passed" class="ui-btn ui-btn--primary" :disabled="busy||preview.item.stage==='WAIT_SCAN'" @click="review(true)">复核通过</button>
        <button class="ui-btn ui-btn--danger" :disabled="busy" @click="review(false)">驳回下架</button>
      </div>
    </section>
    <section v-if="inventory" class="ui-panel">
      <h2>俱乐部 {{inventory.clubId}}</h2>
      <p class="ui-empty" v-if="!inventory.items.length">本页没有可复核的素材</p>
      <div v-else class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>素材编号</th><th>版本</th><th>类型</th><th>状态</th><th v-if="write">操作</th></tr></thead>
        <tbody><tr v-for="e in inventory.items" :key="e.id+':'+e.revision">
          <td>{{e.id}}</td><td>{{e.revision}}</td><td>{{e.mime==='audio/wav'?'语音':'图片'}}</td>
          <td>{{stages[e.stage]}}{{e.passed?' · 已通过复核':''}}</td>
          <td v-if="write"><button class="ui-btn ui-btn--quiet" :disabled="busy" @click="open(e)">预览复核</button></td>
        </tr></tbody>
      </table></div>
      <div class="ui-toolbar">
        <button v-if="after!=='0'" class="ui-btn" :disabled="busy" @click="refresh('0')">首页</button>
        <button v-if="inventory.more" class="ui-btn" :disabled="busy" @click="refresh(inventory.items.at(-1)?.id)">下一页</button>
      </div>
    </section>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
img,audio{display:block;max-width:100%;max-height:360px;margin:16px 0}
.ui-table-wrap+.ui-toolbar{margin-top:14px}
</style>
