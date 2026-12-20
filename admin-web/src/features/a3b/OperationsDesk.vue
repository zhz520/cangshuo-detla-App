<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtField from '../../components/art/ArtField.vue'
import ArtRequiredSelect from '../../components/art/ArtRequiredSelect.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtSecureDialog from '../../components/art/ArtSecureDialog.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {computed,nextTick,onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {AdminApiError,readableError,type AdminPath,type Mutation} from '../../core/api'
import {pageFor,type Page} from './catalog'
import {modules,actions,statusText,route,decodePage,decodeOne,decisions,accepted,cardValue,defaultCard,reasons,
  type Entry,type Module,type Action} from './desk'
import CatalogPicker from './CatalogPicker.vue'

const {api,can,session}=useAdmin()
const props=defineProps<{initialMode?:Module}>()
const mode=ref<Module>(props.initialMode??'talents'),shopPage=ref(1),shops=ref<Page>(),club=ref(''),all=ref(true),page=ref(1)
const rows=ref<Entry[]>([]),more=ref(false),busy=ref(false),saving=ref(false),error=ref(''),notice=ref(''),fault=ref('')
const typing=ref(props.initialMode==='users'?'PHONE':'SHORT_ID'),term=ref(''),refCode=ref(''),lookupPage=ref(1),filtered=ref(false)
const selected=ref<Entry>(),action=ref<Action>(),password=ref(''),reason=ref(''),note=ref(''),card=ref(defaultCard())
const dialog=ref<InstanceType<typeof ArtSecureDialog>>(),opened=ref(false),lookup=ref(false),attempt=shallowRef<Mutation<string>>()
const shop=computed(()=>shops.value?.items.find(i=>i.id===club.value))
const target=computed(()=>mode.value==='users'||(mode.value==='orders'&&all.value)?'':club.value)
const demo=computed(()=>club.value==='1')
const writable=computed(()=>can('A3-B.write')&&session.value?.roles.includes('SUPER_ADMIN'))
const tabs=Object.keys(modules) as Module[]
const confirmTitle=computed(()=>lookup.value?'查询用户':action.value?actions[action.value]:modules[mode.value]+'详情')
const detail=computed(()=>mode.value==='users'||mode.value==='orders')
let ctrl:AbortController|undefined
function reset(){
  dialog.value?.close();opened.value=false;password.value='';action.value=undefined;selected.value=undefined
  lookup.value=false;reason.value='';note.value='';fault.value='';attempt.value=undefined;card.value=defaultCard()
}
function stop(){
  ctrl?.abort();busy.value=false;saving.value=false;reset()
  term.value='';refCode.value='';rows.value=[];shops.value=undefined;club.value='';notice.value='';error.value=''
}
function abort(){
  if(saving.value)return
  const refresh=!!attempt.value
  reset()
  if(refresh)void load()
}
function next(){
  ctrl?.abort();ctrl=new AbortController();busy.value=true;error.value=''
  return ctrl.signal
}
async function chooseShop(n:number){
  const signal=next()
  rows.value=[];club.value='';shops.value=undefined;shopPage.value=n
  try{
    const result=await api.get('/ops/catalog/clubs',{query:{page:n},decode:pageFor('0',n),signal})
    if(signal.aborted)return
    shops.value=result;club.value=result.items[0]?.id||''
    await load()
  }catch(e){if(!signal.aborted)error.value=readableError(e)}
  finally{if(!signal.aborted)busy.value=false}
}
async function load(n=1,keepNotice=false){
  reset();rows.value=[];page.value=n;more.value=false;filtered.value=false
  if(!keepNotice)notice.value=''
  const signal=next(),kind=mode.value,scope=target.value
  try{
    if(!writable.value||(!scope&&kind!=='users'&&kind!=='orders'))return
    const query:{page:number;ref?:string}={page:n}
    if(kind==='orders'&&refCode.value.trim()){
      if(!/^[A-Za-z0-9_-]{1,32}$/.test(refCode.value.trim())){error.value='请输入订单编号，不要输入姓名或手机号。';return}
      query.ref=refCode.value.trim()
    }
    const result=await api.get(route(kind,scope),{query,signal,decode:decodePage(kind,scope,n)})
    if(!signal.aborted){rows.value=result.rows;more.value=result.more}
  }catch(e){if(!signal.aborted)error.value=readableError(e)}
  finally{if(!signal.aborted)busy.value=false}
}
function section(k:Module){
  if(busy.value||saving.value)return
  term.value='';refCode.value='';mode.value=k;void load()
}
async function modal(){
  opened.value=true
  await nextTick()
  if(opened.value)dialog.value?.showModal()
}
async function inspect(r:Entry){
  if(!detail.value||busy.value)return
  const signal=next()
  try{
    const data=await api.get(route(mode.value,r.clubId,r.id),{signal,decode:decodeOne(mode.value,r.clubId,r.id)})
    if(signal.aborted)return
    selected.value=data;await modal()
  }catch(e){if(!signal.aborted)error.value=readableError(e)}
  finally{if(!signal.aborted)busy.value=false}
}
function begin(a:Action,r?:Entry){
  if(busy.value||saving.value||!writable.value)return
  selected.value=r;action.value=a;card.value=defaultCard(r);note.value=r?.note||'';fault.value='';reason.value=''
  if(!opened.value)void modal()
}
function search(n:number){
  if(!term.value.trim()){error.value='请填写需要检索的信息。';return}
  error.value='';lookup.value=true;lookupPage.value=n;void modal()
}
async function lookupUsers(signal:AbortSignal,secret:string){
  const n=lookupPage.value
  const hit=await api.prepareWrite('POST','/ops/catalog/users/search',{
    body:{type:typing.value,term:term.value.trim(),page:n},decode:decodePage('users','',n,true)}).run(signal,secret)
  const data:Entry[]=[]
  for(const item of hit.rows){
    if(signal.aborted)return
    const row=await api.get(route('users','',item.id),{signal,decode:decodeOne('users','',item.id)})
    // Do not retain detail-only phone masks or internal notes in result rows.
    data.push({...row,phone:'',note:'',hasNote:!!row.note,memberships:[]})
  }
  if(signal.aborted)return
  reset();rows.value=data;filtered.value=true;page.value=n;more.value=hit.more
}
function mutation(){
  const r=selected.value,a=action.value
  if(!a||!reason.value)throw new Error('请选择处理原因。')
  const base={id:r?.id??null,version:r?.version??null,reason:reason.value}
  let path:AdminPath,body:unknown
  if(mode.value==='talents'){
    path=route('talents',club.value)
    body={...base,value:cardValue(card.value,club.value,a,!r)}
  }else{
    if(!r||!decisions(mode.value,r).includes(a))throw new Error('此操作不适用于当前状态。')
    path=mode.value==='users'?'/ops/catalog/users/change':route(mode.value,club.value)
    body={...base,action:a,...(a==='NOTE'?{note:note.value.trim()}:{}),...(r.profileId?{profileId:r.profileId}:{})}
  }
  return api.prepareWrite('POST',path,{body,decode:accepted(target.value,r?.id)})
}
async function save(){
  if(saving.value||!ctrl||!writable.value)return
  const signal=ctrl.signal,pass=password.value
  password.value='';saving.value=true;fault.value=''
  let call:Mutation<string>|undefined
  try{
    if(lookup.value){await lookupUsers(signal,pass);return}
    call=attempt.value??mutation()
    const id=await call.run(signal,pass)
    if(signal.aborted)return
    notice.value=confirmTitle.value+'成功 · #'+id
    saving.value=false;term.value=''
    await load(filtered.value?1:page.value,true)
  }catch(e){
    if(signal.aborted)return
    if(call&&e instanceof AdminApiError&&['protocol','transport'].includes(e.kind)){
      attempt.value=call;fault.value='尚未确认结果。请重试原请求或关闭后刷新。'
    }else fault.value=e instanceof Error?e.message:'操作未完成。'
  }finally{if(!signal.aborted)saving.value=false}
}
function move(n:number){if(filtered.value)search(n);else void load(n)}
function addPhoto(){
  if(!card.value.photo||card.value.album.includes(card.value.photo)||card.value.album.length>=9)return
  card.value.album.push(card.value.photo);card.value.photo=''
}
watch(()=>[session.value?.epoch,session.value?.actorId,writable.value],()=>{stop();if(writable.value)void chooseShop(1)},{immediate:true})
onBeforeUnmount(stop)
</script>

<template>
  <div class="ui-page desk">
    <header class="ui-page-head">
      <div><h1>运营工作台</h1><p>{{ target?'仅处理所选店铺内的记录。':'全平台范围，用户身份与店铺员工身份分开管理。' }}</p></div>
      <div class="ui-toolbar">
        <label v-if="mode==='orders'"><ArtCheck><input v-model="all" type="checkbox" :disabled="busy" @change="load()" /></ArtCheck> 全平台</label>
        <template v-if="mode!=='users'&&!(mode==='orders'&&all)">
          <ArtButton class="ui-btn" :disabled="busy||shopPage===1" @click="chooseShop(shopPage-1)">上一组</ArtButton>
          <ElSelect v-model="club" aria-label="运营目标店铺" :disabled="busy" class="art-choice" @change="load()" :teleported="false">
            <ElOption v-for="s in shops?.items" :key="s.id" :value="s.id" :label="(s.title) + ' #' + (s.id)" />
          </ElSelect>
          <ArtButton class="ui-btn" :disabled="busy||!shops?.more" @click="chooseShop(shopPage+1)">下一组</ArtButton>
        </template>
      </div>
    </header>
    <div class="ui-toolbar">
      <ArtButton v-for="k in tabs" :key="k" class="ui-btn" :class="mode===k?'ui-btn--primary':'ui-btn--quiet'"
        :disabled="busy" :aria-pressed="mode===k" @click="section(k)">{{ modules[k] }}</ArtButton>
    </div>
    <ArtCard as="article" class="ui-panel">
      <div class="ui-page-head">
        <h2>{{ modules[mode] }}</h2>
        <ArtForm v-if="mode==='users'" class="ui-toolbar" autocomplete="off" @submit.prevent="search(1)">
          <ElSelect v-model="typing" aria-label="检索方式" class="art-choice" :teleported="false">
            <ElOption value="SHORT_ID" label="短 ID" /><ElOption value="NICKNAME" label="店内昵称" /><ElOption value="PHONE" label="手机号精确匹配" />
          </ElSelect>
          <ArtField :secret="typing === 'PHONE'"><input v-model="term" :type="typing==='PHONE'?'password':'text'" autocomplete="off" maxlength="64" required aria-label="检索用户" /></ArtField>
          <ArtButton type="primary" native-type="submit" class="ui-btn ui-btn--primary" :disabled="busy">检索</ArtButton>
          <ArtButton native-type="button" class="ui-btn" :disabled="busy" @click="term='';load()">全部用户</ArtButton>
        </ArtForm>
        <ArtForm v-else-if="mode==='orders'" class="ui-toolbar" @submit.prevent="load()">
          <ElInput v-model="refCode" maxlength="32" placeholder="订单号或订单 ID" class="art-field" aria-label="订单号" />
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy">查询</ArtButton>
        </ArtForm>
        <ArtButton type="primary" v-else-if="mode==='talents'&&demo" class="ui-btn ui-btn--primary" :disabled="busy" @click="begin('SAVE')">新增展示卡</ArtButton>
        <ArtButton v-else class="ui-btn" :disabled="busy" @click="load()">刷新</ArtButton>
      </div>
      <p v-if="mode==='talents'" class="scope">{{ demo?'官方展示卡只用于模拟选单，不创建登录账号或真实履约关系。':'真实达人只从本人提交的申请入驻。冻结、归档前会检查未完成的履约与待清款项。' }}</p>
      <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
      <p v-if="notice" role="status" class="ui-status">{{ notice }}</p>
      <ArtLoading v-if="busy" />
      <div v-else-if="rows.length" class="ui-table-wrap">
        <ArtTable :data="rows" :row-key="(r: any) => r.clubId+':'+r.id+':'+r.profileId">
          <ElTableColumn label="对象" min-width="165">
            <template #default="{ row: r }">
              <template v-if="mode==='talents'"><strong>{{ r.name }}</strong><small>{{ r.game }} · #{{ r.id }}</small></template>
              <template v-else-if="mode==='users'">短 ID {{ r.shortId }}</template>
              <template v-else-if="mode==='orders'">{{ r.shop }}<small>{{ r.demo?'模拟单':'真实订单' }} · {{ r.ref }}</small></template>
              <template v-else>订单 #{{ r.id }}<small v-if="r.profileId">达人 #{{ r.profileId }}</small></template>
            </template>
          </ElTableColumn>
          <ElTableColumn label="详情" min-width="210">
            <template #default="{ row: r }">
              <template v-if="mode==='talents'">{{ demo?r.groupName:'等级 '+r.level+' · ¥'+r.price }}<small>{{ r.specialty }} · 相册 {{ r.albumCount }} 张</small></template>
              <template v-else-if="mode==='users'">{{ statusText(r.age) }} · {{ r.clubs }} 个店铺{{ r.hasNote?' · 有备注':'' }}</template>
              <template v-else-if="mode==='orders'">¥{{ r.amount }}<small>{{ r.createdAt }}</small></template>
              <template v-else><strong v-if="r.stars">{{ r.stars }} 星 · </strong>{{ r.text }}<small v-if="r.hasEvidence">已提交私有举证</small></template>
            </template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row: r }">{{ r.claimed?'平台处理中':statusText(r.status) }}</template>
          </ElTableColumn>
          <ElTableColumn label="操作" min-width="250">
            <template #default="{ row: r }">
              <div class="ui-toolbar">
                <ArtButton v-if="detail" class="ui-btn" @click="inspect(r)">查看详情</ArtButton>
                <template v-else>
                  <ArtButton v-for="a in decisions(mode,r)" :key="a" class="ui-btn" :class="['ARCHIVE','HIDE','FREEZE'].includes(a)?'ui-btn--danger':'ui-btn--quiet'"
                    @click="begin(a,r)">{{ actions[a] }}</ArtButton>
                  <span v-if="!decisions(mode,r).length">只读</span>
                </template>
              </div>
            </template>
          </ElTableColumn>
        </ArtTable>
      </div>
      <ElEmpty v-else-if="!error" class="ui-empty" :image-size="82"><template #description>没有匹配记录。</template></ElEmpty>
      <div class="ui-toolbar pager">
        <ArtButton class="ui-btn" :disabled="busy||page===1" @click="move(page-1)">上一页</ArtButton>
        第 {{ page }} 页
        <ArtButton class="ui-btn" :disabled="busy||!more" @click="move(page+1)">下一页</ArtButton>
      </div>
    </ArtCard>
    <ArtSecureDialog ref="dialog" @cancel.prevent="abort" aria-labelledby="desk-heading">
      <ArtForm v-if="opened" autocomplete="off" @submit.prevent="save">
        <header class="ui-page-head">
          <div><h2 id="desk-heading">{{ confirmTitle }}</h2><small>{{ target?shop?.title+' #'+target:'全平台' }}</small></div>
          <ArtButton class="ui-btn" native-type="button" :disabled="saving" @click="abort">关闭</ArtButton>
        </header>
        <fieldset :disabled="saving||!!attempt">
          <div v-if="lookup" class="ui-status">仅查询运营所需用户，详情页只返回脱敏手机号。</div>
          <template v-else-if="mode==='users'&&selected">
            <p>短 ID {{ selected.shortId }} · {{ selected.phone||'未绑定' }} · {{ statusText(selected.status) }}</p>
            <p>实名状态：{{ statusText(selected.age) }} · 运营备注：{{ selected.note||'无' }}</p>
            <ul><li v-for="m in selected.memberships" :key="m.clubId">{{ m.club }} · {{ m.nickname }}</li></ul>
            <div v-if="!action" class="ui-toolbar">
              <ArtButton v-for="a in decisions('users',selected)" :key="a" class="ui-btn" native-type="button" @click="begin(a,selected)">{{ actions[a] }}</ArtButton>
            </div>
            <label v-if="action==='NOTE'">备注（请勿记录隐私、密钥或联系方式）<ElInput type="textarea" v-model="note" class="art-field" maxlength="160" /></label>
            <p v-else-if="action" class="ui-status">状态变更将撤销现有登录会话，不会授予实名或员工权限。</p>
          </template>
          <template v-else-if="mode==='orders'&&selected">
            <p>{{ selected.shop }} · {{ selected.demo?'模拟单':'订单' }} {{ selected.ref }} · {{ statusText(selected.status) }}</p>
            <p>金额 ¥{{ selected.amount }} · 已退 ¥{{ selected.returned }} · 退款占额 ¥{{ selected.pending }}</p>
            <p>下单 {{ selected.createdAt }} · 支付 {{ selected.paidAt||'尚未支付' }}</p>
            <p>投诉：{{ statusText(selected.complaint)||'无' }}</p>
            <ol><li v-for="(ev,i) in selected.progress" :key="i">{{ ev.time }} · {{ ev.type }}</li></ol>
          </template>
          <template v-else-if="mode==='talents'&&action==='SAVE'">
            <div class="ui-grid">
              <label>展示名<ElInput v-model="card.name" class="art-field" :maxlength="demo?100:64" required /></label>
              <label>游戏<ElInput v-model="card.game" class="art-field" :maxlength="demo?128:64" required /></label>
              <label v-if="demo">所属分组<ElInput v-model="card.groupName" class="art-field" maxlength="64" required /></label>
              <template v-else>
                <label>等级<ArtField><input v-model.number="card.level" type="number" required min="0" max="1000000" /></ArtField></label>
                <label>标价（元）<ElInput v-model="card.price" class="art-field" inputmode="decimal" required /></label>
              </template>
              <label>称号<ElInput v-model="card.title" class="art-field" :maxlength="demo?256:32" /></label>
              <label>标签 / 特长<ElInput v-model="card.specialty" class="art-field" :maxlength="demo?512:32" /></label>
            </div>
            <label>个人介绍<ElInput type="textarea" v-model="card.bio" class="art-field" :maxlength="demo?1000:128" /></label>
            <label v-if="demo&&selected?.status==='PUBLISHED'"><ArtCheck><input v-model="card.available" type="checkbox" /></ArtCheck> 可模拟指定</label>
            <p class="ui-status">仅可选本站「店铺素材」内由平台上传的文件。留空保留原素材；新展示卡先保存为未上架。</p>
            <CatalogPicker v-model="card.avatarId" kind="assets" :club="club" label="头像" platform-only optional/>
            <CatalogPicker v-if="demo" v-model="card.coverId" kind="assets" :club="club" label="封面" platform-only optional/>
            <CatalogPicker v-if="!card.clearVoice" v-model="card.voiceId" kind="assets" :club="club" label="语音" platform-only voice optional/>
            <label v-if="selected?.hasVoice"><ArtCheck><input v-model="card.clearVoice" type="checkbox" @change="card.voiceId=''" /></ArtCheck> 移除原语音</label>
            <label><ArtCheck><input v-model="card.replaceAlbum" type="checkbox" /></ArtCheck> 替换相册（不加图片即清空）</label>
            <template v-if="card.replaceAlbum">
              <CatalogPicker v-model="card.photo" :key="card.album.length" kind="assets" :club="club" label="相册图片" platform-only optional/>
              <div class="ui-toolbar">
                <ArtButton native-type="button" class="ui-btn" :disabled="!card.photo||card.album.includes(card.photo)||card.album.length>=9" @click="addPhoto">加入相册</ArtButton>
                <ArtButton v-for="(id,i) in card.album" :key="id" class="ui-btn" native-type="button" @click="card.album.splice(i,1)">移除第 {{ i+1 }} 张</ArtButton>
              </div>
            </template>
          </template>
          <template v-else-if="selected">
            <p>{{ selected.name||selected.text }} · #{{ selected.id }}</p>
            <label v-if="mode==='talents'&&demo&&action==='PUBLISH'"><ArtCheck><input v-model="card.available" type="checkbox" /></ArtCheck> 支持模拟指定</label>
            <p v-if="action==='CLOSE'" class="ui-status">仅关闭此项投诉，不创建或审批退款，不调整资金余额。如需退款请先转回商家。</p>
            <p v-if="action==='ARCHIVE'" class="ui-status">停止展示并归档，既有履约和资金记录保留。</p>
          </template>
          <div v-if="action">处理原因
            <ArtRequiredSelect v-model="reason" :options="reasons" label="处理原因" :disabled="saving || !!attempt" />
          </div>
        </fieldset>
        <p v-if="fault" class="ui-error" role="alert">{{ fault }}</p>
        <footer v-if="action||lookup" class="ui-toolbar">
          <label>当前管理员密码<ArtField secret><input v-model="password" type="password" required autocomplete="current-password" :disabled="saving" /></ArtField></label>
          <ArtButton type="primary" :loading="saving" class="ui-btn ui-btn--primary" :disabled="saving" native-type="submit">{{ attempt?'重试原请求':'确认'+confirmTitle }}</ArtButton>
        </footer>
      </ArtForm>
    </ArtSecureDialog>
  </div>
</template>
<style scoped>
.desk{overflow-wrap:anywhere}
small,.scope{display:block;font-size:12px;color:var(--ui-muted);margin-top:4px}
.scope,.ui-status,.ui-error{margin-bottom:12px}
.ui-table .text{max-width:380px;white-space:pre-wrap}
.pager,footer{justify-content:flex-end;margin-top:16px;align-items:flex-end}
dialog{color:var(--ui-text);background:var(--ui-bg);border:1px solid var(--ui-line);border-radius:var(--ui-radius);box-shadow:var(--ui-shadow-md);padding:var(--ui-space);width:min(700px,94vw);max-height:92dvh}
dialog::backdrop{background:rgb(15 23 42 / 30%)}
dialog form,fieldset{display:grid;gap:14px;min-width:0}
fieldset{margin:0;padding:0;border:0}
label{font-size:13px;color:var(--ui-text-secondary);min-width:0}
label>.art-control{display:block;min-width:0;width:100%;margin-top:4px}
</style>
