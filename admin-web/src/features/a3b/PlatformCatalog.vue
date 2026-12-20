<script setup lang="ts">
import ArtAudio from '../../components/art/ArtAudio.vue'
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtField from '../../components/art/ArtField.vue'
import ArtFilePicker from '../../components/art/ArtFilePicker.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtSecureDialog from '../../components/art/ArtSecureDialog.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {computed,nextTick,onBeforeUnmount,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {AdminApiError,readableError,type Mutation} from '../../core/api'
import {blank,clientLabels,command,detailFor,endpoint,fields,newSku,pageFor,previewFor,resultFor,sections,uploadFile,
    type Page,type Row,type Section} from './catalog'
import CatalogPicker from './CatalogPicker.vue'

const {api,session,can}=useAdmin()
const writable=computed(()=>can('A3-B.write')&&session.value?.roles.includes('SUPER_ADMIN'))
const kind=ref<Section>('products'),club=ref(''),shops=ref<Page>(),shopPage=ref(1),page=ref(1),records=ref<Page>()
const shop=computed(()=>shops.value?.items.find(i=>i.id===club.value))
const busy=ref(false),saving=ref(false),error=ref(''),notice=ref(''),filter=ref(''),editorError=ref('')
const drawer=ref<InstanceType<typeof ArtSecureDialog>>(),opened=ref(false),form=ref(blank()),password=ref(''),redacted=ref(false)
const file=shallowRef<File>(),action=ref<'edit'|'remove'|'upload'|'publish'|'withdraw'|'peek'>('edit')
const visual=ref(''),audio=ref(false),retry=shallowRef<Mutation<string>>()
const blocked=computed(()=>busy.value||saving.value)
const visible=computed(()=>records.value?.items.filter(r=>
    [r.id,r.title,r.game,r.parentTitle,r.code].join(' ').toLowerCase().includes(filter.value.trim().toLowerCase()))??[])
const title=computed(()=>action.value==='edit'?(form.value.id?'编辑':'新增')+sections[kind.value]:
  ({remove:'删除记录',upload:'上传店铺素材',publish:'发布证照公示副本',withdraw:'撤销证照公示',peek:'素材预览'})[action.value])
const tabs=computed(()=>Object.keys(sections).filter(k=>(k!=='invites'||!shop.value?.official)&&(k!=='assets'||writable.value)) as Section[])
const root=computed(()=>endpoint(club.value,kind.value))
const sales=computed(()=>kind.value==='products'&&form.value.active)
let current:AbortController|undefined,previewRequest:AbortController|undefined
function release(){
  previewRequest?.abort()
  if(visual.value)URL.revokeObjectURL(visual.value)
  visual.value='';audio.value=false
}
function reset(){
  release();drawer.value?.close();opened.value=false;form.value=blank();password.value=''
  editorError.value='';retry.value=undefined;redacted.value=false;file.value=undefined
}
function begin(){
  current?.abort();current=new AbortController();error.value='';busy.value=true
  return current.signal
}
function end(signal:AbortSignal,e?:unknown){
  if(signal.aborted)return
  busy.value=false
  if(e)error.value=readableError(e)
}
async function tenantPage(n:number,preferred=''){
  reset();shops.value=undefined;records.value=undefined;club.value=''
  const signal=begin()
  try{
    const data=await api.get('/ops/catalog/clubs',{query:{page:n},decode:pageFor('0',n),signal})
    if(signal.aborted)return
    shops.value=data;shopPage.value=n
    const target=data.items.find(i=>i.id===preferred)??data.items[0]
    if(target){club.value=target.id;await load(kind.value,1)}
    else end(signal)
  }catch(e){end(signal,e)}
}
async function load(next:Section,n=1,keepNotice=false){
  reset();records.value=undefined;filter.value=''
  if(!keepNotice)notice.value=''
  kind.value=(next==='invites'&&shop.value?.official)||(next==='assets'&&!writable.value)?'products':next;page.value=n
  if(!club.value)return
  const signal=begin()
  try{
    if(kind.value==='storefront'){
      const saved=await api.get(root.value,{decode:detailFor(club.value,club.value,'storefront'),signal})
      if(!signal.aborted)form.value=saved
    }else{
      const data=await api.get(root.value,{query:{page:n},decode:pageFor(club.value,n),signal})
      if(!signal.aborted)records.value=data
    }
    end(signal)
  }catch(e){end(signal,e)}
}
async function preview(id:string){
  release();editorError.value=''
  if(!id||!club.value)return
  const ctrl=previewRequest=new AbortController()
  try{
    const raw=await api.get(endpoint(club.value,'assets',id),{decode:previewFor(club.value,id),signal:ctrl.signal})
    if(ctrl.signal.aborted||!opened.value)return
    audio.value=raw.mime==='audio/wav'
    visual.value=URL.createObjectURL(raw.content)
  }catch(e){if(!ctrl.signal.aborted)editorError.value=readableError(e)}
}
async function open(which:typeof action.value,row?:Row){
  if(blocked.value||opened.value||(!writable.value&&which!=='peek'))return
  action.value=which;notice.value='';error.value=''
  const signal=begin()
  try{
    if(kind.value!=='storefront'){
      form.value=row&&which!=='peek'?await api.get(endpoint(club.value,kind.value,row.id),
        {decode:detailFor(club.value,row.id,kind.value),signal}):blank()
      if(which==='peek'&&row){form.value.title=row.title;form.value.mediaId=row.id}
    }
    if(signal.aborted)return
    opened.value=true
    await nextTick()
    if(signal.aborted)return
    drawer.value?.showModal()
    if(which==='peek')void preview(form.value.mediaId)
    end(signal)
  }catch(e){end(signal,e)}
}
function close(){
  if(saving.value)return
  const reload=!!retry.value||kind.value==='storefront'
  reset()
  if(reload)void load(kind.value,page.value)
}
function chooseFile(e:Event){
  file.value=(e.currentTarget as HTMLInputElement).files?.[0]
  if(file.value&&action.value==='upload'&&!form.value.title)form.value.title=file.value.name.slice(0,64)
}
async function prepare(signal:AbortSignal){
  const target=club.value,f=form.value
  let body:unknown,path=root.value
  if(action.value==='publish'||action.value==='withdraw'){
    const withdraw=action.value==='withdraw'
    if(!withdraw&&(!file.value||!redacted.value))throw new Error('请上传已脱敏的公示副本并确认。')
    body={revision:f.revision,version:f.version,withdraw,redacted:redacted.value,
      ...(!withdraw&&file.value?await uploadFile(file.value,true):{})}
    path=endpoint(target,'disclosure')
  }else if(action.value==='upload'){
    if(!file.value||!f.title.trim())throw new Error('请先选择文件并填写素材名称。')
    body={label:f.title.trim(),...await uploadFile(file.value,false)}
  }else body=command(kind.value,f,action.value==='remove')
  if(signal.aborted)throw new Error('操作已取消。')
  return api.prepareWrite('POST',path,{body,decode:resultFor(target,f.id)})
}
async function submit(){
  if(!writable.value||!opened.value||saving.value||action.value==='peek'||!current)return
  const signal=current.signal,secret=password.value
  password.value='';saving.value=true;editorError.value=''
  let mutation:Mutation<string>|undefined
  try{
    mutation=retry.value??await prepare(signal)
    if(signal.aborted)return
    const id=await mutation.run(signal,secret)
    if(signal.aborted)return
    const done=title.value
    notice.value=done+'成功 · #'+id
    reset();saving.value=false
    if(kind.value==='storefront')await tenantPage(shopPage.value,club.value)
    else await load(kind.value,page.value,true)
  }catch(e){
    if(signal.aborted)return
    if(mutation&&e instanceof AdminApiError&&['transport','protocol'].includes(e.kind)){
      retry.value=mutation;editorError.value='结果尚未确认。请用相同请求重试，或关闭并刷新核对。'
    }else editorError.value=e instanceof Error?e.message:'操作失败。'
  }finally{if(!signal.aborted)saving.value=false}
}
watch(()=>form.value.mediaId,()=>{if(action.value!=='peek')release()})
watch(()=>[session.value?.epoch,session.value?.actorId,session.value?.permissions.join() ],()=>{
  current?.abort();reset();busy.value=false;saving.value=false;club.value='';records.value=undefined;shops.value=undefined
  if(can('A3-B.read'))void tenantPage(1)
},{immediate:true})
onBeforeUnmount(()=>{current?.abort();reset()})
</script>

<template>
  <section class="ui-page catalog">
    <header class="ui-page-head">
      <div><h1>店铺内容中心</h1><p>商品、展示与门店公示按店铺独立管理。</p></div>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="blocked||shopPage===1" @click="tenantPage(shopPage-1)">上一组</ArtButton>
        <ElSelect v-model="club" aria-label="目标店铺" class="art-choice" :disabled="blocked" @change="load(kind)" :teleported="false">
          <ElOption v-for="i in shops?.items" :key="i.id" :value="i.id" :label="(i.official?'官方 · ':'') + (i.title) + ' #' + (i.id)" />
        </ElSelect>
        <ArtButton class="ui-btn" :disabled="blocked||!shops?.more" @click="tenantPage(shopPage+1)">下一组</ArtButton>
      </div>
    </header>
    <nav class="ui-toolbar" aria-label="内容类型">
      <ArtButton v-for="k in tabs" :key="k" class="ui-btn" :class="kind===k?'ui-btn--primary':'ui-btn--quiet'"
        :aria-pressed="kind===k" :disabled="blocked||!club" @click="load(k)">{{ sections[k] }}</ArtButton>
    </nav>
    <div v-if="notice" role="status" class="ui-status">{{ notice }}</div>
    <div v-if="error" role="alert" class="ui-error">{{ error }} <ArtButton class="ui-btn" @click="tenantPage(shopPage,club)">重新读取</ArtButton></div>
    <ArtLoading v-else-if="busy" />
    <ElEmpty v-else-if="!shop" class="ui-empty" :image-size="82"><template #description>当前没有可管理的店铺。</template></ElEmpty>
    <template v-else-if="kind==='storefront'">
      <div class="ui-grid">
        <ArtCard as="article" class="ui-panel"><h2>{{ form.title }}</h2>
          <p>营业时间 · {{ form.hours||'未发布' }}</p><p>门店公告 · {{ form.notice||'未填写' }}</p>
          <p>一页价目图 · {{ form.mediaId?'#'+form.mediaId:'未发布' }}</p>
          <ArtButton type="primary" v-if="writable" class="ui-btn ui-btn--primary" @click="open('edit')">编辑门店</ArtButton>
        </ArtCard>
        <ArtCard as="article" class="ui-panel"><h2>主体证照</h2>
          <p>{{ form.subject }}</p><p>{{ form.published?'已公示':form.hasImage?'主体或负责人变更，需重新公示':'未公示' }} · 版本 {{ form.revision }}</p>
          <p v-if="!form.verificationReady" class="ui-error">证照查看验证暂未配置，不能发布。</p>
          <div v-if="writable" class="ui-toolbar">
            <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="!form.verificationReady" @click="open('publish')">上传公示副本</ArtButton>
            <ArtButton type="danger" plain v-if="form.hasImage" class="ui-btn ui-btn--danger" @click="open('withdraw')">撤销公示</ArtButton>
          </div>
        </ArtCard>
      </div>
    </template>
    <ArtCard as="article" v-else-if="records" class="ui-panel">
      <div class="ui-page-head">
        <h2>{{ sections[kind] }}</h2>
        <div class="ui-toolbar">
          <ElInput v-model="filter" class="art-field" placeholder="筛选本页名称、编号" aria-label="筛选本页" />
          <ArtButton class="ui-btn" @click="load(kind,page)">刷新</ArtButton>
          <ArtButton type="primary" v-if="writable" class="ui-btn ui-btn--primary" @click="open(kind==='assets'?'upload':'edit')">
            {{ kind==='assets'?'上传素材':'新增' }}
          </ArtButton>
        </div>
      </div>
      <div v-if="visible.length" class="ui-table-wrap">
        <ArtTable :data="visible" row-key="id">
          <ElTableColumn label="名称 / 编号" min-width="165">
            <template #default="{ row }"><strong>{{ row.title }}</strong><small>#{{ row.id }}</small></template>
          </ElTableColumn>
          <ElTableColumn label="详情" min-width="210">
            <template #default="{ row }">
              <template v-if="kind==='products'">{{ row.game }} · 排序 {{ row.sortOrder }} {{ row.hot?' · 爆火':'' }}</template>
              <template v-else-if="kind==='categories'">{{ row.parentTitle||'一级分类' }} · 排序 {{ row.sortOrder }}</template>
              <template v-else-if="kind==='assets'">{{ row.mime }} · {{ Math.ceil(row.byteCount/1024) }} KiB</template>
              <template v-else-if="kind==='invites'">{{ row.code }} · {{ row.joined }}/{{ row.maxUses||'不限' }}</template>
              <template v-else>排序 {{ row.sortOrder }} {{ row.pinned?' · 置顶':'' }}</template>
            </template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row }">
              <template v-if="kind==='assets'">{{ row.platformOwned?'平台上传':'店铺素材' }}</template>
              <template v-else-if="kind==='products'">{{ row.android?'Android 已发布':row.active?'上架中 · Android 未获准':'已下架' }}</template>
              <template v-else>{{ row.expired?'已过期':row.active?'已启用':'未启用' }}</template>
            </template>
          </ElTableColumn>
          <ElTableColumn label="操作" min-width="250">
            <template #default="{ row }">
              <ArtButton link v-if="kind==='assets'" class="ui-btn ui-btn--quiet" @click="open('peek',row)">预览</ArtButton>
              <template v-else-if="writable">
                <ArtButton link class="ui-btn ui-btn--quiet" @click="open('edit',row)">编辑</ArtButton>
                <ArtButton type="danger" plain v-if="kind!=='invites'" class="ui-btn ui-btn--danger" @click="open('remove',row)">删除</ArtButton>
              </template><span v-else>只读</span>
            </template>
          </ElTableColumn>
        </ArtTable>
      </div>
      <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>本页暂无匹配内容。</template></ElEmpty>
      <footer class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="page===1" @click="load(kind,page-1)">上一页</ArtButton>
        <span>第 {{ page }} 页</span>
        <ArtButton class="ui-btn" :disabled="!records.more" @click="load(kind,page+1)">下一页</ArtButton>
      </footer>
    </ArtCard>

    <ArtSecureDialog ref="drawer" aria-labelledby="edit-title" @cancel.prevent="close">
      <ArtForm v-if="opened" @submit.prevent="submit">
        <header class="ui-page-head">
          <div><h2 id="edit-title">{{ title }}</h2><small>{{ shop?.title }} #{{ club }}</small></div>
          <ArtButton native-type="button" class="ui-btn" :disabled="saving" @click="close">关闭</ArtButton>
        </header>
        <fieldset :disabled="saving||!!retry">
          <p v-if="action==='remove'" class="ui-status">确认删除「{{ form.title }}」？内容会从前台撤下，已有订单和账务记录保留。</p>
          <p v-else-if="action==='withdraw'" class="ui-status">确认撤销 {{ form.subject }} 的公示副本？原查看凭证将失效。</p>
          <template v-else-if="action==='publish'||action==='upload'">
            <p v-if="action==='publish'" class="ui-status">仅上传单独脱敏的公示图片，不使用原始私证。图片将添加公示水印。</p>
            <p v-else class="ui-status">仅限可展示的自有素材，禁止上传证件或投诉举证。图片 JPG / PNG，语音 WAV（单声道 16 位 PCM，最长 9 秒），单文件不超过 640 KiB。</p>
            <ArtFilePicker required :accept="action==='publish'?'image/jpeg,image/png':'image/jpeg,image/png,audio/wav,audio/x-wav'"
              aria-label="选择上传文件" @change="chooseFile" />
            <label v-if="action==='upload'">素材名称<ElInput v-model="form.title" required maxlength="64" class="art-field" /></label>
            <label v-else><ArtCheck><input v-model="redacted" type="checkbox" required /></ArtCheck> 已核对主体「{{ form.subject }}」，仅含公开字段</label>
          </template>
          <strong v-else-if="action==='peek'">{{ form.title }}</strong>
          <template v-else>
            <label>名称 / 标题<ElInput v-model="form.title" required :maxlength="kind==='banners'?80:['products','news'].includes(kind)?100:64" class="art-field" /></label>
            <div v-if="kind!=='storefront'" class="ui-toolbar">
              <label v-if="kind!=='invites'">排序（小数值优先）<ArtField><input v-model.number="form.sortOrder" type="number" required min="-2147483648" max="2147483647" /></ArtField></label>
              <label><ArtCheck><input v-model="form.active" type="checkbox" /></ArtCheck> {{ kind==='products'?'上架并审批所选客户端':'启用 / 发布' }}</label>
            </div>
            <template v-if="kind==='products'">
              <div class="ui-grid">
                <label>游戏<ElInput v-model="form.game" required maxlength="64" class="art-field" /></label>
                <label>平台<ElInput v-model="form.platform" required maxlength="24" class="art-field" /></label>
                <label>购买方式<ElSelect v-model="form.mode" :disabled="saving || !!retry" class="art-choice" :teleported="false">
                  <ElOption value="NORMAL" label="正常购买" /><ElOption value="CONSULT" label="咨询客服" /><ElOption value="PAUSED" label="暂停购买" />
                </ElSelect></label>
                <label><ArtCheck><input v-model="form.hot" type="checkbox" /></ArtCheck> 爆火推荐</label>
              </div>
              <label>商品描述<ElInput type="textarea" v-model="form.description" required maxlength="4000" class="art-field" /></label>
              <CatalogPicker v-model="form.categoryId" :club="club" label="游戏分类" kind="categories" :initial="form.categoryTitle"/>
              <ArtCard as="section" v-for="(s,i) in form.skus" :key="s.id||i" class="ui-panel sku">
                <div class="ui-page-head">
                  <strong>规格 {{ i+1 }}</strong>
                  <label><ArtCheck><input v-model="s.active" type="checkbox" /></ArtCheck> 启用</label>
                  <ArtButton v-if="!s.id&&form.skus.length>1" native-type="button" class="ui-btn" @click="form.skus.splice(i,1)">移除</ArtButton>
                </div>
                <div class="sku-grid">
                  <label>名称<ElInput v-model="s.name" class="art-field" required maxlength="80" /></label>
                  <label>价格（元）<ElInput v-model="s.price" class="art-field" required inputmode="decimal" maxlength="11" /></label>
                  <label>单位<ElInput v-model="s.unit" class="art-field" required maxlength="12" /></label>
                </div>
                <div v-if="sales&&s.active" class="ui-toolbar">
                  <span>审核放行</span>
                  <label v-for="(label,k) in clientLabels" :key="k"><ArtCheck><input v-model="s.clients" type="checkbox" :value="k" /></ArtCheck> {{ label }}</label>
                </div>
              </ArtCard>
              <ArtButton native-type="button" :disabled="form.skus.length>=100" class="ui-btn" @click="form.skus.push(newSku())">新增规格</ArtButton>
              <p v-if="form.addons.length">已关联增项：{{ form.addons.join('、') }}</p>
              <div v-if="form.photos.length" class="ui-toolbar">
                <span>附图</span><ArtButton v-for="(id,i) in form.photos" :key="id" native-type="button" class="ui-btn" @click="preview(id)">预览 {{ i+1 }}</ArtButton>
              </div>
            </template>
            <template v-if="kind==='categories'">
              <CatalogPicker v-model="form.parentId" optional roots :exclude="form.id" :club="club" label="上级分类（留空为一级）" kind="categories"/>
              <div class="ui-toolbar"><span>下单字段</span>
                <label v-for="(label,k) in fields" :key="k"><ArtCheck><input v-model="form.orderFields" type="checkbox" :value="k" /></ArtCheck> {{ label }}</label>
              </div>
              <p class="ui-status">调整名称、层级或下单字段需重新审批关联商品。停用父类会同时停用子类，恢复时请逐项启用。</p>
            </template>
            <CatalogPicker v-if="kind==='banners'" v-model="form.productId" optional :club="club" label="跳转商品（可选）" kind="products"/>
            <template v-if="kind==='news'">
              <label>摘要<ElInput v-model="form.summary" class="art-field" maxlength="256" /></label>
              <label>正文<ElInput type="textarea" v-model="form.body" class="art-field" required maxlength="5000" /></label>
              <label><ArtCheck><input v-model="form.pinned" type="checkbox" /></ArtCheck> 置顶</label>
            </template>
            <template v-if="kind==='storefront'">
              <label>营业时间<ElInput v-model="form.hours" class="art-field" required maxlength="100" /></label>
              <label>门店公告<ElInput type="textarea" v-model="form.notice" class="art-field" maxlength="500" /></label>
            </template>
            <template v-if="kind==='invites'">
              <label>柔性邀请码<ElInput v-model="form.code" class="art-field" required minlength="2" maxlength="16" :readonly="!!form.id" /></label>
              <label>使用上限（0 为不限）<ArtField><input v-model.number="form.maxUses" type="number" required min="0" max="1000000" /></ArtField></label>
              <p>邀请码仅供顾客加入当前私域。已发布的码不可改名，请停用后另外新建。</p>
            </template>
            <template v-if="['products','banners','news','storefront'].includes(kind)">
              <CatalogPicker v-model="form.mediaId" :optional="kind==='news'||kind==='storefront'" :club="club"
                :label="kind==='storefront'?'一页价目图':'封面图片'" kind="assets"/>
              <ArtButton v-if="form.mediaId" native-type="button" class="ui-btn" @click="preview(form.mediaId)">预览已选图片</ArtButton>
              <small>新图片请先在「店铺素材」上传。</small>
            </template>
            <label v-if="sales" class="ui-status">
              <ArtCheck><input v-model="form.serviceReviewed" type="checkbox" required /></ArtCheck>
              已核对图片、价格及各项规格，确认仅属真人服务且勾选端已逐项合规审核。保存将撤回未选端准入，不开启收款。
            </label>
          </template>
        </fieldset>
        <template v-if="visual">
          <ArtAudio v-if="audio" :key="visual" :src="visual" />
          <img v-else :src="visual" alt="当前店铺素材预览">
        </template>
        <p v-if="editorError" role="alert" class="ui-error">{{ editorError }}</p>
        <footer v-if="action!=='peek'" class="ui-toolbar">
          <label>当前管理员密码<ArtField secret><input v-model="password" type="password" autocomplete="current-password" required :disabled="saving" /></ArtField></label>
          <ArtButton :loading="saving" class="ui-btn" :class="['remove','withdraw'].includes(action)?'ui-btn--danger':'ui-btn--primary'" native-type="submit" :disabled="saving">
            {{ retry?'重试原操作':'确认'+title }}
          </ArtButton>
        </footer>
      </ArtForm>
    </ArtSecureDialog>
  </section>
</template>
<style scoped>
.catalog,.catalog p {overflow-wrap:anywhere}
small {display:block;font-size:12px;color:var(--ui-muted);margin-top:4px}
.catalog>.ui-page-head select {max-width:min(340px,68vw)}
.ui-panel p {margin-bottom:12px;color:var(--ui-text-secondary)}
.ui-panel .ui-error {color:var(--ui-danger)}
footer {margin-top:14px;justify-content:flex-end}
dialog {border:1px solid var(--ui-line);border-radius:var(--ui-radius);background:var(--ui-bg);color:var(--ui-text);box-shadow:var(--ui-shadow-md);width:min(740px,96vw);max-height:92dvh;padding:var(--ui-space)}
dialog::backdrop {background:rgb(15 23 42 / 30%)}
form,fieldset {display:grid;gap:16px;min-width:0}
fieldset {margin:0;padding:0;border:0}
label {font-size:13px;color:var(--ui-text-secondary)}
label>.art-control {display:block;min-width:0;width:100%;margin-top:5px}
.sku {display:grid;gap:12px;padding:14px}
.sku-grid {display:grid;gap:12px;grid-template-columns:2fr 1fr 1fr}
.sku-grid label,.ui-grid label {min-width:0}
dialog img {max-width:100%;max-height:48vh;margin:auto;object-fit:contain}
dialog footer {border-top:1px solid var(--ui-line);padding-top:14px;align-items:flex-end}
@media(max-width:600px){.sku-grid{grid-template-columns:1fr}.ui-table td{min-width:108px}}
</style>
