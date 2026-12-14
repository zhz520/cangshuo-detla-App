<script setup lang="ts">
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import {useMerchant} from '../../core/context'
import {formatCents} from '../../core/decimal'
import {confirmationScope,mayDispatch,type Confirmation} from '../../core/confirmation'
import type {MerchantPath,MutationMethod} from '../../core/api'
import type {MerchantRouteId} from '../../core/routes'
import {
    actionNames,allowedPlayerActions,archiveBody,assetReceipt,batchBody,batchNames,batchOps,batchResult,
    depositNo,depositResult,deposits,fieldNames,fieldSet,fields,images,key,MAX_IMAGE,media,modeNames,mutationValue,
    players,playerTerms,price,profileReviews,readCatalog,replaceBody,
    type Asset,type BatchOp,type Catalog,type Field,type Player,type PlayerAction,type ProfileReview
} from './contracts'

const {api,session,route,can,navigate,leaseBlob,releaseBlob}=useMerchant()
const view=computed(()=>route.value?.id??'m4.catalog')
const tabs:readonly {id:MerchantRouteId;name:string;allowed:()=>boolean}[]=[
    {id:'m4.catalog',name:'商品与分类',allowed:()=>can('catalog.read')},
    {id:'m4.media',name:'素材库',allowed:()=>can('catalog.read')},
    {id:'m4.players',name:'达人入驻复审',allowed:()=>can('players.manage')},
    {id:'m4.profiles',name:'名片内容复审',allowed:()=>!!session.value?.owner&&can('players.manage')},
    {id:'m4.terms',name:'等级、押金与抢单',allowed:()=>can('players.manage')&&can('finance.read')},
    {id:'m4.deposits',name:'退押审核',allowed:()=>can('withdraw.approve')}
]
const catalog=shallowRef<Catalog>()
const assets=shallowRef<ReturnType<typeof media>>()
const roster=shallowRef<ReturnType<typeof players>>([])
const cards=shallowRef<ProfileReview[]>([])
const rules=shallowRef<ReturnType<typeof playerTerms>>()
const depositsList=shallowRef<ReturnType<typeof deposits>>([])
const selected=ref<string[]>([])
const filter=ref('')
const shown=computed(()=>catalog.value?.products.filter(p=>!filter.value.trim()||
    p.title.includes(filter.value.trim())||p.productId===filter.value.trim())??[])
const operation=ref<BatchOp>('OFF'),newCategory=ref(''),newPrice=ref('')
const busy=ref(false),submitting=ref(false),notice=ref(''),warning=ref(''),readError=ref('')
const mediaOffset=ref(0),termsPage=ref(1)
const coverList=computed(()=>assets.value?.items??[])
const editing=ref<'product'|'sku'|'addon'|'category'|'asset'|'player'|'profile'|null>(null)
const product=reactive({productId:'',categoryId:'',title:'',description:'',game:'',platform:'',mediaId:'',onSale:false})
const sku=reactive({skuId:'',productId:'',name:'',unit:'',priceCents:'',onSale:false})
const addon=reactive({addonId:'',productId:'',name:'',priceCents:'',active:false})
const category=reactive({categoryId:'',name:'',orderFields:[] as Field[]})
const assetEdit=shallowRef<Asset>()
const assetLabel=ref(''),pinned=ref(false)
const replacement=shallowRef<Asset>()
const teamAction=shallowRef<{player:Player;action:PlayerAction}>()
const reason=ref('')
const preview=ref<string>()
const previewVoice=ref(false)
const profileAction=shallowRef<{row:ProfileReview;action:'APPROVE'|'REJECT'}>()
const upload=shallowRef<File>()
const pending=shallowRef<{title:string;details:readonly string[];confirmation:Confirmation;
    firstCheck:()=>boolean;run:(signal:AbortSignal)=>Promise<unknown>;done:(result:unknown)=>string}>()
const scope=()=>confirmationScope(session.value,route.value)
let fetcher:AbortController|undefined,writes:AbortController|undefined,picture:AbortController|undefined
let sequence=0
const displayError=(x:unknown)=>x instanceof Error?x.message:'当前操作未完成。'
const money=(x:string)=>'¥'+formatCents(x)
function wipePreview(){picture?.abort();if(preview.value)releaseBlob(preview.value);preview.value=undefined}
function cancel(){
    if(submitting.value)return
    editing.value=null;pending.value=undefined;warning.value='';teamAction.value=undefined
    assetEdit.value=undefined;upload.value=undefined;reason.value='';profileAction.value=undefined
}
async function read(){
    fetcher?.abort();wipePreview()
    const work=new AbortController();fetcher=work
    const ticket=++sequence
    const keep=()=>!work.signal.aborted&&ticket===sequence
    busy.value=true;readError.value=''
    const signal=work.signal
    try{
        if(!session.value||session.value.official)return
        if(view.value==='m4.catalog'&&can('catalog.read')){
            catalog.value=undefined;assets.value=undefined
            const [a,b]=await Promise.all([
                api.get('/catalog',{decode:readCatalog,signal}),
                api.get('/media/library',{decode:media,signal,query:{limit:50}})
            ])
            if(keep()){catalog.value=a;assets.value=b;selected.value=selected.value.filter(id=>a.products.some(p=>p.productId===id))}
        }else if(view.value==='m4.media'){
            assets.value=undefined
            const a=await api.get('/media/library',{decode:media,signal,query:{offset:mediaOffset.value,limit:30}})
            if(keep())assets.value=a
        }else if(view.value==='m4.players'){
            roster.value=[]
            const list=await api.get('/players',{decode:players,signal});if(keep())roster.value=list
        }else if(view.value==='m4.profiles'&&session.value.owner&&can('players.manage')){
            cards.value=[]
            const list=await api.get('/profile-reviews',{decode:profileReviews,signal});if(keep())cards.value=list
        }else if(view.value==='m4.terms'){
            rules.value=undefined
            const list=await api.get('/players/terms',{decode:playerTerms,signal,query:{page:termsPage.value,size:30}})
            if(keep())rules.value=list
        }else if(view.value==='m4.deposits'){
            depositsList.value=[]
            const list=await api.get('/deposits',{decode:deposits,signal});if(keep())depositsList.value=list
        }
    }catch(e){if(keep())readError.value=displayError(e)}finally{if(keep())busy.value=false}
}
watch(scope,()=>{
    writes?.abort();submitting.value=false;cancel();replacement.value=undefined;selected.value=[];notice.value='';filter.value=''
    product.mediaId='';mediaOffset.value=0;termsPage.value=1;void read()
},{immediate:true})
onBeforeUnmount(()=>{fetcher?.abort();writes?.abort();wipePreview();sequence++})
const blocked=computed(()=>busy.value||!!pending.value||submitting.value)
function go(dir:number){if(blocked.value)return;if(view.value==='m4.media')mediaOffset.value=Math.max(0,mediaOffset.value+30*dir);else termsPage.value=Math.max(1,termsPage.value+dir);void read()}
async function image(path:MerchantPath,voice=false){
    wipePreview();warning.value=''
    const ctl=new AbortController();picture=ctl
    const ep=session.value?.epoch,ticket=sequence
    try{
        const blob=await api.download(path,{signal:ctl.signal,contentTypes:voice?['audio/wav']:images,maxBytes:voice?1_024_000:MAX_IMAGE})
        if(!ctl.signal.aborted&&ep===session.value?.epoch&&ticket===sequence){previewVoice.value=voice;preview.value=leaseBlob(blob)}
    }catch(e){if(!ctl.signal.aborted&&ep===session.value?.epoch&&ticket===sequence)warning.value=displayError(e)}
}
function write<T>(method:MutationMethod,path:MerchantPath,gate:string,body:unknown,title:string,details:readonly string[],
                   decode:(value:unknown)=>T,done:(result:T)=>string,authoritativeCheck=()=>true){
    if(!can(gate)||pending.value||busy.value||submitting.value)throw new Error('当前没有相应操作权限，或另一个请求正在处理。')
    warning.value=''
    const m=api.prepareWrite(method,path,{body,decode})
    pending.value={title,details,confirmation:{scope:scope(),version:sequence,retryUnknown:false},
        firstCheck:()=>!busy.value&&can(gate)&&authoritativeCheck(),run:signal=>m.run(signal),done:value=>done(value as T)}
}
async function commit(){
    if(!pending.value||submitting.value)return
    const m=pending.value,currentScope=scope()
    if(!mayDispatch(m.confirmation,currentScope,sequence,m.firstCheck)){
        cancel();warning.value='会话或待审核记录已经刷新，请按最新权限重新核对。';return
    }
    const ctl=new AbortController();writes=ctl
    const keep=()=>!ctl.signal.aborted&&currentScope===scope()
    submitting.value=true;warning.value=''
    try{
        const result=await m.run(ctl.signal)
        if(!keep())return
        notice.value=m.done(result)
        submitting.value=false;cancel();replacement.value=undefined;await read()
    }catch(e){
        if(!keep())return
        const err=e as {kind?:string;code?:number}
        if(err.kind==='transport'||err.kind==='protocol'){
            m.confirmation.retryUnknown=true
            warning.value='未确认执行结果。可用原幂等键重试，不要另发一笔相同操作。'
        }else{
            pending.value=undefined
            if(err.code===40907)warning.value='记录或引用已变更，请先重新读取再操作。'
            else if(err.code===40203)warning.value='当前环境未开放该资金通道，没有执行退押。'
            else warning.value=displayError(e)
        }
    }finally{if(keep())submitting.value=false}
}
const asText=(s:string,limit:number)=>{const t=s.trim();if(!t||t.length>limit)throw new Error('请填写完整、长度有效的内容。');return t}
const submit=(fn:()=>void)=>{try{fn()}catch(e){warning.value=displayError(e)}}
function editProduct(p?:Catalog['products'][number]){
    cancel();editing.value='product'
    Object.assign(product,p?{...p,mediaId:p.mediaId??''}:{productId:'',categoryId:'',title:'',description:'',game:'',platform:'',mediaId:'',onSale:false})
}
function editSku(pid:string,p?:Catalog['skus'][number]){
    cancel();editing.value='sku'
    Object.assign(sku,p??{skuId:'',productId:pid,name:'',unit:'',priceCents:'',onSale:false})
}
function editAddon(pid:string,p?:Catalog['addons'][number]){
    cancel();editing.value='addon'
    Object.assign(addon,p??{addonId:'',productId:pid,name:'',priceCents:'',active:false})
}
function editCategory(p?:Catalog['categories'][number]){
    cancel();editing.value='category'
    Object.assign(category,p?{...p,orderFields:[...p.orderFields]}:{categoryId:'',name:'',orderFields:[]})
}
function save(){
    submit(()=>{
        const note='商品内容或计价变更后，以服务端 Android 准入状态为准。'
        if(editing.value==='product'){
            const old=catalog.value?.products.find(x=>x.productId===product.productId)
            if(!coverList.value.some(x=>x.mediaId===product.mediaId)&&old?.mediaId!==product.mediaId)
                throw new Error('请选择当前门店已登记的素材。')
            write('PUT','/products','catalog.write',{
                ...(product.productId?{productId:key(product.productId)}:{}),categoryId:key(product.categoryId),
                title:asText(product.title,100),description:asText(product.description,4000),game:asText(product.game,64),
                platform:asText(product.platform,24),mediaId:key(product.mediaId),onSale:product.onSale
            },'保存商品',[product.title,note],mutationValue,()=> '商品已保存。')
        }else if(editing.value==='sku'){
            write('PUT','/skus','catalog.write',{...(sku.skuId?{skuId:key(sku.skuId)}:{}),
                productId:key(sku.productId),name:asText(sku.name,80),unit:asText(sku.unit,12),priceCents:price(sku.priceCents),onSale:sku.onSale
            },'保存 SKU',[sku.name+' · '+money(sku.priceCents),note],mutationValue,()=> '规格已保存。')
        }else if(editing.value==='addon'){
            write('PUT','/addons','catalog.write',{...(addon.addonId?{addonId:key(addon.addonId)}:{}),
                productId:key(addon.productId),name:asText(addon.name,64),priceCents:price(addon.priceCents),active:addon.active
            },'保存加购项',[addon.name+' · '+money(addon.priceCents),'将撤回该商品原有 SKU 准入，不等于重新批准。'],
            mutationValue,()=> '加购项已保存。')
        }else if(editing.value==='category'){
            write('PUT','/categories','catalog.write',{...(category.categoryId?{categoryId:key(category.categoryId)}:{}),
                name:asText(category.name,64),orderFields:fieldSet(category.orderFields)
            },'保存分类与下单字段',[category.name,'字段：'+(category.orderFields.map(k=>fieldNames[k]).join('、')||'不要求字段')],
            mutationValue,()=> '分类已保存。')
        }else if(editing.value==='asset'&&assetEdit.value){
            const a=assetEdit.value
            if(a.truncated)throw new Error('该素材引用超出支持上限。')
            write('PUT',`/media/library/${a.mediaId}`,'catalog.write',{label:asText(assetLabel.value,64),pinned:pinned.value,revision:a.revision},
                '保存素材资料',[a.mediaId,assetLabel.value],assetReceipt,()=> '素材标签已保存。')
        }else if(editing.value==='profile'&&profileAction.value){
            const a=profileAction.value
            if(!session.value?.owner||!cards.value.some(x=>x.playerId===a.row.playerId&&x.revision===a.row.revision))
                throw new Error('独立店主复审仅适用于当前待审版本。')
            write('POST',`/profile-reviews/${a.row.playerId}/${a.row.revision}`,'players.manage',{action:a.action,reason:asText(reason.value,160)},
                a.action==='APPROVE'?'批准发布当前名片版本':'驳回当前名片版本',[a.row.oldName+' → '+a.row.name,reason.value],
                mutationValue,result=>result.state==='PUBLISHED'?'服务端已发布新名片版本。':'名片版本已驳回，保留线上旧版。',
                ()=>session.value?.owner===true&&cards.value.some(x=>x.playerId===a.row.playerId&&x.revision===a.row.revision))
        }else if(editing.value==='player'&&teamAction.value){
            const item=teamAction.value
            const current=roster.value.find(p=>p.playerId===item.player.playerId)
            if(current?.canManage!==true||!allowedPlayerActions(current).includes(item.action))
                throw new Error('当前账号或达人状态不允许该操作。')
            write('POST',`/players/${item.player.playerId}/review`,'players.manage',{action:item.action,reason:asText(reason.value,255)},
                actionNames[item.action],[current.name,reason.value],mutationValue,result=>'服务端审核状态：'+String(result.status),
                ()=>roster.value.some(p=>p.playerId===item.player.playerId&&allowedPlayerActions(p).includes(item.action)))
        }
    })
}
function bulk(){submit(()=>{
    if(!catalog.value||selected.value.some(id=>!catalog.value?.products.some(p=>p.productId===id)))
        throw new Error('请重新确认当前店内商品。')
    const extra=operation.value==='CATEGORY'?newCategory.value:operation.value==='PRICE'?newPrice.value:undefined
    const body=batchBody(operation.value,selected.value,extra)
    const info=operation.value==='DELETE'?'只归档商品、保留历史订单。':operation.value==='COPY'?'副本是下架草稿，不继承 Android 准入。':
        operation.value==='ON'?'上架不代表已通过任何渠道准入。':'以服务端最新门店状态为准。'
    const detail=operation.value==='PRICE'?'新价格 '+money(newPrice.value):operation.value==='CATEGORY'?'新分类 '+(catalog.value.categories.find(x=>x.categoryId===newCategory.value)?.name??''):''
    write('POST','/products/batch','catalog.write',body,'确认'+batchNames[operation.value],
        ['选中 '+selected.value.length+' 个商品',...(detail?[detail]:[]),info],batchResult,result=>{
            selected.value=[];return '处理 '+result.count+' 个商品。'+(result.copies.length?' 下架副本：'+result.copies.join('、'):'')
        })
})}
function filePick(e:Event){upload.value=(e.currentTarget as HTMLInputElement).files?.[0]}
function uploadImage(){submit(()=>{
    const f=upload.value
    if(!f||!images.some(v=>v===f.type)||f.size<1||f.size>MAX_IMAGE)throw new Error('请选择不超过 5 MiB 的 PNG 或 JPEG。')
    const data=new FormData();data.append('file',f)
    write('POST','/media','catalog.write',data,'上传门店素材',[f.name,'仅加入本店素材库，未修改商品引用。'],assetReceipt,
        result=>'素材已加入本店素材库，编号 '+result+'。')
})}
function editAsset(a:Asset){cancel();editing.value='asset';assetEdit.value=a;assetLabel.value=a.label;pinned.value=a.pinned}
function archive(a:Asset){submit(()=>write('POST','/media/library/archive','catalog.write',archiveBody(a),
    '归档素材',[a.label,'不存在可变引用。归档不会物理删除历史图片。'],mutationValue,()=> '素材已从本店素材库归档。'))}
function useReplacement(next:Asset){submit(()=>{
    const current=replacement.value
    if(!current)throw new Error('请先选择要替换的源素材。')
    write('POST',`/media/${current.mediaId}/replace`,'catalog.write',replaceBody(current,next),'替换可变引用',
        [current.label+' → '+next.label,'旧图和历史快照保留，受影响商品需重新核验准入。'],mutationValue,
        result=>'已迁移 '+String(result.count)+' 项门店引用。')
})}
function editPlayer(p:Player,a:PlayerAction){
    if(p.canManage!==true||!allowedPlayerActions(p).includes(a)||!can('players.manage'))return
    cancel();editing.value='player';teamAction.value={player:p,action:a}
}
function reviewProfile(r:ProfileReview,a:'APPROVE'|'REJECT'){cancel();editing.value='profile';profileAction.value={row:r,action:a}}
function reviewDeposit(no:string,approve:boolean){submit(()=>{
    const row=depositsList.value.find(d=>d.depositNo===no)
    if(row?.canReview!==true)throw new Error('当前账号不能审核此退押单，请由独立员工核对。')
    write('POST',`/deposits/${depositNo(no)}/review`,'withdraw.approve',{approve},approve?'终审退押申请':'驳回退押申请',
        [row.depositNo+' · '+money(row.amountCents),approve?'只允许按原缴押单退回，通道不开放时服务端拒绝。':'驳回不发起退款。'],
        depositResult,out=>out.status==='REFUNDED'?'服务端确认已原路退押。':out.status==='PAID'?'审核已驳回，保持原缴存状态。':'当前状态：'+out.status,
        ()=>depositsList.value.some(d=>d.depositNo===no&&d.canReview===true))
})}
</script>

<template>
<section class="ui-page m4">
    <header class="ui-page-head"><div><h1>{{ tabs.find(p=>p.id===view)?.name??'商品与达人' }}</h1>
        <p v-if="session">当前门店：{{ session.clubName }}</p></div></header>
    <p v-if="!session||session.official" class="ui-empty">请进入已授权的私域门店处理商品与达人业务。</p>
    <template v-else>
        <nav class="ui-toolbar" aria-label="商品与达人">
            <button v-for="tab in tabs.filter(p=>p.allowed())" :key="tab.id" class="ui-btn" :aria-current="view===tab.id?'page':undefined"
                :disabled="submitting||!!pending" @click="navigate(tab.id)">{{ tab.name }}</button>
        </nav>
        <p v-if="busy" class="ui-skeleton" role="status">正在读取本店数据…</p>
        <p v-if="readError" class="ui-error" role="alert">{{ readError }}</p>
        <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
        <p v-if="warning" class="ui-error" role="alert">{{ warning }}</p>
        <button v-if="(readError||warning)&&!pending" class="ui-btn" :disabled="busy" @click="read()">重新读取最新记录</button>

        <p v-if="view==='m4.catalog'&&!can('catalog.read')" class="ui-empty">你没有商品读权限，可切换至已获授权的达人或退押模块。</p>
        <template v-if="view==='m4.catalog'&&catalog&&can('catalog.read')">
            <div class="ui-toolbar">
                <label>筛选商品<input v-model="filter" class="ui-input" placeholder="商品名或完整编号" /></label>
                <button v-if="can('catalog.write')" class="ui-btn ui-btn--primary" :disabled="blocked" @click="editProduct()">新建商品</button>
                <button v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editCategory()">新建分类</button>
            </div>
            <section class="ui-panel"><h2>分类与下单字段</h2>
                <p v-if="!catalog.categories.length">暂无分类。</p>
                <ul><li v-for="c in catalog.categories" :key="c.categoryId">
                    {{ c.name }} · {{ c.usesDefault?'店铺默认字段（选填）':c.orderFields.map(v=>fieldNames[v]).join('、')||'不要求字段' }}
                    <button v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editCategory(c)">编辑分类</button>
                </li></ul>
            </section>
            <form v-if="can('catalog.write')" class="ui-toolbar ui-panel" @submit.prevent="bulk">
                <label>批量操作<select v-model="operation" class="ui-input"><option v-for="o in batchOps" :value="o" :key="o">{{ batchNames[o] }}</option></select></label>
                <label v-if="operation==='CATEGORY'">目标分类<select v-model="newCategory" class="ui-input" required>
                    <option value="">请选择</option><option v-for="c in catalog.categories" :key="c.categoryId" :value="c.categoryId">{{ c.name }}</option></select></label>
                <label v-if="operation==='PRICE'">新价格（分）<input v-model.trim="newPrice" class="ui-input" inputmode="numeric" maxlength="10" required /></label>
                <button class="ui-btn ui-btn--primary" :disabled="blocked||selected.length<1||selected.length>50">
                    核对 {{ selected.length }} 个选中商品</button>
            </form>
            <p v-if="!shown.length" class="ui-empty">没有符合当前筛选的商品。</p>
            <article v-for="p in shown" :key="p.productId" class="ui-panel">
                <h2><label v-if="can('catalog.write')"><input v-model="selected" :value="p.productId" :aria-label="'选择 '+p.title" type="checkbox" />{{ p.title }}</label><span v-else>{{ p.title }}</span></h2>
                <p>{{ p.productId }} · {{ p.onSale?'上架':'下架' }} · {{ modeNames[p.purchaseMode] }} · {{ p.game }} / {{ p.platform }}</p>
                <p>{{ p.description }}</p>
                <div v-if="can('catalog.write')" class="ui-toolbar">
                    <button class="ui-btn" :disabled="blocked" @click="editProduct(p)">编辑商品和封面</button>
                    <button class="ui-btn" :disabled="blocked" @click="editSku(p.productId)">新增 SKU</button>
                    <button class="ui-btn" :disabled="blocked" @click="editAddon(p.productId)">新增加购</button>
                </div>
                <ul>
                    <li v-for="s in catalog.skus.filter(x=>x.productId===p.productId)" :key="s.skuId">
                        {{ s.name }} · {{ money(s.priceCents) }} / {{ s.unit }} · {{ s.onSale?'在售':'停售' }} · {{ s.approved?'Android 已准入':'Android 未准入' }}
                        <button v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editSku(p.productId,s)">编辑规格</button>
                    </li>
                    <li v-for="a in catalog.addons.filter(x=>x.productId===p.productId)" :key="a.addonId">
                        加购 {{ a.name }} · {{ money(a.priceCents) }} · {{ a.active?'启用':'停用' }}
                        <button v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editAddon(p.productId,a)">编辑加购</button>
                    </li>
                </ul>
            </article>
        </template>
        <template v-if="view==='m4.media'&&assets">
            <form v-if="can('catalog.write')" class="ui-panel ui-toolbar" @submit.prevent="uploadImage">
                <label>PNG 或 JPEG<input class="ui-input" type="file" accept="image/png,image/jpeg" @change="filePick" /></label>
                <button class="ui-btn ui-btn--primary" :disabled="blocked||!upload">核对上传</button>
            </form>
            <p v-if="replacement" class="ui-status">替换源：{{ replacement.label }}（{{ replacement.mediaId }}）。可翻页选择目标。
                <button class="ui-btn" :disabled="blocked" @click="replacement=undefined">取消选择</button></p>
            <p v-if="!assets.items.length" class="ui-empty">暂无本店已登记素材。</p>
            <article v-for="a in assets.items" :key="a.mediaId" class="ui-panel">
                <h2>{{ a.label||'未命名图片' }}</h2><p>{{ a.mediaId }} · {{ a.mime }} · {{ a.bytes }} 字节 <span v-if="a.pinned">· 已置顶</span></p>
                <p v-if="a.truncated">引用超过可安全替换范围，当前不支持编辑、替换或归档。</p>
                <ul v-if="a.references.length"><li v-for="(r,n) in a.references" :key="n">{{ r.kind }} · {{ r.refId }}</li></ul>
                <p v-else>暂无可变引用。</p>
                <div class="ui-toolbar">
                    <button class="ui-btn" @click="image(`/media/library/${a.mediaId}/content`)">预览素材</button>
                    <template v-if="can('catalog.write')">
                        <button class="ui-btn" :disabled="blocked||a.truncated" @click="editAsset(a)">编辑标签与置顶</button>
                        <button v-if="!replacement&&a.references.length" class="ui-btn" :disabled="blocked||a.truncated" @click="replacement=a">选择为源素材</button>
                        <button v-if="replacement&&replacement.mediaId!==a.mediaId" class="ui-btn ui-btn--primary" :disabled="blocked" @click="useReplacement(a)">替换成此图</button>
                        <button v-if="!a.references.length" class="ui-btn ui-btn--danger" :disabled="blocked||a.truncated" @click="archive(a)">归档</button>
                    </template>
                </div>
            </article>
            <div class="ui-toolbar"><button class="ui-btn" :disabled="blocked||mediaOffset===0" @click="go(-1)">上一页</button>
                <button class="ui-btn" :disabled="blocked||!assets.hasMore" @click="go(1)">下一页</button></div>
        </template>
        <template v-if="view==='m4.players'&&!busy&&!readError">
            <p v-if="!roster.length" class="ui-empty">当前没有可查看的达人档案。</p>
            <article v-for="p in roster" :key="p.playerId" class="ui-panel">
                <h2>{{ p.name }}</h2><p>{{ p.playerId }} · {{ p.game }} · {{ p.status }} · {{ p.duty }} · 等级 {{ p.levelId==='0'?'未设置':p.levelId }}</p>
                <p v-if="p.rankLabel">申请段位：{{ p.rankLabel }}</p>
                <div class="ui-toolbar"><button v-if="p.hasProof" class="ui-btn" @click="image(`/players/${p.playerId}/proof`)">查看本店申请证明</button>
                    <button v-for="a in allowedPlayerActions(p)" :key="a" class="ui-btn" :class="a==='TERMINATE'?'ui-btn--danger':undefined"
                    :disabled="blocked" @click="editPlayer(p,a)">{{ actionNames[a] }}</button></div>
            </article>
        </template>
        <template v-if="view==='m4.profiles'&&session.owner&&!busy&&!readError">
            <p class="ui-status">仅店主审核服务端正在等待终审的独立名片版本。缺机器签名或证明过期的版本不得发布。</p>
            <p v-if="!cards.length" class="ui-empty">服务端未返回待店主复审的名片。</p>
            <article v-for="p in cards" :key="p.playerId+':'+p.revision" class="ui-panel">
                <h2>{{ p.oldName }} → {{ p.name }}</h2><p>待审核版本 {{ p.revision }} · {{ p.specialty }} · {{ p.bio }}</p>
                <div class="ui-toolbar">
                    <button v-if="p.voiceSec" class="ui-btn" @click="image(`/profile-reviews/${p.playerId}/${p.revision}/voice`,true)">试听 {{ p.voiceSec }} 秒申请音频</button>
                    <button class="ui-btn" :disabled="blocked" @click="reviewProfile(p,'REJECT')">驳回版本</button>
                    <button class="ui-btn ui-btn--primary" :disabled="blocked" @click="reviewProfile(p,'APPROVE')">核对发布</button>
                </div>
            </article>
        </template>
        <template v-if="view==='m4.terms'&&rules">
            <p class="ui-status">这些是当前真实账务和成功抢单记录，不是限额、违规判断或白名单。</p>
            <p v-if="!rules.items.length" class="ui-empty">暂无达人账务投影。</p>
            <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
                <th>达人</th><th>等级</th><th>分成</th><th>押金（已缴／应缴）</th><th>近一小时成功抢单</th>
            </tr></thead><tbody><tr v-for="r in rules.items" :key="r.playerId">
                <td>{{ r.name }}</td><td>{{ r.levelId==='0'?'未设置':r.levelId }}</td><td>{{ r.shareBps }} bps</td>
                <td>{{ money(r.paidDepositCents) }} / {{ money(r.requiredDepositCents) }}<br />
                    门店默认 {{ money(r.defaultDepositCents) }}<span v-if="r.overrideDepositCents!==null"> · 单人覆盖 {{ money(r.overrideDepositCents) }}</span></td>
                <td>{{ r.grabsLastHour }}</td>
            </tr></tbody></table></div>
            <div class="ui-toolbar"><button class="ui-btn" :disabled="blocked||termsPage===1" @click="go(-1)">上一页</button>
                <button class="ui-btn" :disabled="blocked||!rules.hasMore" @click="go(1)">下一页</button></div>
        </template>
        <template v-if="view==='m4.deposits'&&!busy&&!readError">
            <p class="ui-status">本队列只处理待审核退押。服务端重新核验原缴押单、无欠款和在途业务；不提供线下退款。</p>
            <p v-if="!depositsList.length" class="ui-empty">暂无待审核的退押申请。</p>
            <article v-for="d in depositsList" :key="d.depositNo" class="ui-panel"><h2>缴押单 {{ d.depositNo }}</h2>
                <p>达人 {{ d.playerId }} · {{ money(d.amountCents) }}</p>
                <div v-if="d.canReview===true && can('withdraw.approve')" class="ui-toolbar">
                    <button class="ui-btn" :disabled="blocked" @click="reviewDeposit(d.depositNo,false)">驳回</button>
                    <button class="ui-btn ui-btn--primary" :disabled="blocked" @click="reviewDeposit(d.depositNo,true)">核对原路退押</button>
                </div><p v-else>当前账号不能审核此笔，需由有权的独立员工处理。</p></article>
        </template>
        <form v-if="editing&&!pending" class="ui-panel m4-form" @submit.prevent="save">
            <template v-if="editing==='product'">
                <h2>商品资料</h2><label>商品名<input v-model="product.title" class="ui-input" required maxlength="100" /></label>
                <label>说明<textarea v-model="product.description" class="ui-input" required maxlength="4000" /></label>
                <label>游戏<input v-model="product.game" class="ui-input" required maxlength="64" /></label>
                <label>游戏端<input v-model="product.platform" class="ui-input" required maxlength="24" /></label>
                <label>分类<select v-model="product.categoryId" class="ui-input" required><option value="">请选择</option>
                    <option v-for="c in catalog?.categories??[]" :key="c.categoryId" :value="c.categoryId">{{ c.name }}</option></select></label>
                <label>商品封面<select v-model="product.mediaId" class="ui-input" required>
                    <option value="">请选择本店素材</option>
                    <option v-if="product.mediaId&&!coverList.some(x=>x.mediaId===product.mediaId)" :value="product.mediaId">现用封面 {{ product.mediaId }}</option>
                    <option v-for="a in coverList" :key="a.mediaId" :value="a.mediaId">{{ a.label }}（{{ a.mediaId }}）</option>
                </select></label>
                <p v-if="!coverList.length&&!product.mediaId">新商品需要先到素材库上传封面。</p>
                <label><input v-model="product.onSale" type="checkbox" />上架（不替代 Android 准入）</label>
            </template>
            <template v-else-if="editing==='sku'">
                <h2>规格</h2><label>名称<input v-model="sku.name" class="ui-input" maxlength="80" required /></label>
                <label>单位<input v-model="sku.unit" class="ui-input" maxlength="12" required /></label>
                <label>价格（分）<input v-model.trim="sku.priceCents" class="ui-input" inputmode="numeric" maxlength="10" required /></label>
                <label><input v-model="sku.onSale" type="checkbox" />在售</label>
            </template>
            <template v-else-if="editing==='addon'">
                <h2>加购</h2><label>名称<input v-model="addon.name" class="ui-input" maxlength="64" required /></label>
                <label>价格（分）<input v-model.trim="addon.priceCents" class="ui-input" inputmode="numeric" maxlength="10" required /></label>
                <label><input v-model="addon.active" type="checkbox" />启用</label>
            </template>
            <template v-else-if="editing==='category'">
                <h2>分类</h2><label>分类名<input v-model="category.name" class="ui-input" maxlength="64" required /></label>
                <fieldset><legend>启用的下单字段（备注为选填）</legend>
                    <label v-for="f in fields" :key="f"><input v-model="category.orderFields" type="checkbox" :value="f" />{{ fieldNames[f] }}</label>
                </fieldset>
            </template>
            <template v-else-if="editing==='asset'">
                <h2>素材资料</h2><label>标签<input v-model="assetLabel" class="ui-input" maxlength="64" required /></label>
                <label><input v-model="pinned" type="checkbox" />置顶</label>
            </template>
            <template v-else-if="profileAction">
                <h2>店主名片复审 · {{ profileAction.row.name }}</h2>
                <label>审核理由<textarea v-model="reason" class="ui-input" maxlength="160" required /></label>
            </template>
            <template v-else-if="teamAction">
                <h2>{{ actionNames[teamAction.action] }} · {{ teamAction.player.name }}</h2>
                <label>审核说明<textarea v-model="reason" class="ui-input" maxlength="255" required /></label>
                <p>待结清款项、未决投诉、现有履约或本人申请会受到对应的服务端拦截。</p>
            </template>
            <div class="ui-toolbar"><button class="ui-btn" type="button" @click="cancel">取消</button>
                <button class="ui-btn ui-btn--primary" :disabled="blocked" type="submit">检查后继续</button></div>
        </form>
        <section v-if="pending" class="ui-panel" aria-label="确认操作">
            <h2>{{ pending.title }}</h2><ul><li v-for="(s,n) in pending.details" :key="n">{{ s }}</li></ul>
            <div class="ui-toolbar"><button class="ui-btn" :disabled="submitting" @click="cancel">取消</button>
                <button class="ui-btn ui-btn--primary" :disabled="submitting" @click="commit">{{ submitting?'提交中…':'确认提交' }}</button></div>
        </section>
        <section v-if="preview" class="ui-panel" aria-label="受限图片预览">
            <button class="ui-btn" @click="wipePreview">关闭预览</button>
            <audio v-if="previewVoice" :src="preview" controls preload="none" aria-label="申请人提交的待审语音"></audio>
            <img v-else class="m4-photo" :src="preview" alt="当前授权的门店图片" />
        </section>
    </template>
</section>
</template>
<style scoped>
.m4 .ui-toolbar { flex-wrap: wrap; }
.m4 label { display: inline-flex; align-items:center; flex-wrap:wrap; gap:.4rem .65rem; }
.m4-form { display:grid; gap:.8rem; }
.m4-form fieldset { display:flex; flex-wrap:wrap; gap:1rem; }
.m4-photo { display:block; max-inline-size:100%; max-block-size:70vh; object-fit:contain; margin-block-start:.75rem; }
</style>
