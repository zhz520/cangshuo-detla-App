<script setup lang="ts">
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtFilePicker from '../../ui/art/ArtFilePicker.vue'
import ArtAudio from '../../ui/art/ArtAudio.vue'
import ArtDetails from '../../ui/art/ArtDetails.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox, ElCheckboxGroup } from 'element-plus/es/components/checkbox/index'
import { ElTag } from 'element-plus/es/components/tag/index'
import { ElTabs, ElTabPane } from 'element-plus/es/components/tabs/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import WorkDialog from '../../ui/WorkDialog.vue'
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
const allowedTabs=computed(()=>tabs.filter(p=>p.allowed()))
const activeTab=computed({
    get:()=>allowedTabs.value.some(p=>p.id===view.value)?view.value:(allowedTabs.value[0]?.id??'m4.catalog'),
    set:(val:string)=>{if(!submitting.value&&!pending.value&&val!==view.value)navigate(val as MerchantRouteId)},
})
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const catalog=shallowRef<Catalog>()
const assets=shallowRef<ReturnType<typeof media>>()
const roster=shallowRef<ReturnType<typeof players>>([])
const cards=shallowRef<ProfileReview[]>([])
const rules=shallowRef<ReturnType<typeof playerTerms>>()
const depositsList=shallowRef<ReturnType<typeof deposits>>([])
const selected=ref<string[]>([])
const filter=ref(''), categoryFilter=ref(''), saleFilter=ref(''), skuFilter=ref('')
const productPage=ref(1), pageSize=12
function byProduct<T extends {productId:string}>(items:T[]){
    const groups=new Map<string,T[]>()
    for(const item of items){
        const rows=groups.get(item.productId)
        if(rows)rows.push(item)
        else groups.set(item.productId,[item])
    }
    return groups
}
const products=computed(()=>{
    const data=catalog.value
    if(!data)return []
    const skus=byProduct(data.skus), extras=byProduct(data.addons)
    const categories=new Map(data.categories.map(c=>[c.categoryId,c.name]))
    return data.products.map(p=>({...p,category:categories.get(p.categoryId),skus:skus.get(p.productId)??[],extras:extras.get(p.productId)??[]}))
})
const shown=computed(()=>products.value.filter(p=>{
    if(categoryFilter.value && p.categoryId!==categoryFilter.value)return false
    if(saleFilter.value && p.onSale!==(saleFilter.value==='on'))return false
    if(skuFilter.value==='missing' && p.skus.length)return false
    if(skuFilter.value==='pending' && !p.skus.some(s=>s.onSale&&!s.approved))return false
    if(skuFilter.value==='live' && !p.skus.some(s=>s.onSale&&s.approved))return false
    const q=filter.value.trim().toLowerCase()
    return !q || [p.title,p.productId,p.game,p.platform].some(v=>v.toLowerCase().includes(q)) ||
        p.skus.some(s=>s.skuId===q||s.name.toLowerCase().includes(q)) || p.extras.some(a=>a.name.toLowerCase().includes(q))
}))
const pageCount=computed(()=>Math.max(1,Math.ceil(shown.value.length/pageSize)))
const visibleProducts=computed(()=>shown.value.slice((productPage.value-1)*pageSize,productPage.value*pageSize))
const chosenProducts=computed(()=>products.value.filter(p=>selected.value.includes(p.productId)))
const onPage=computed(()=>visibleProducts.value.every(p=>selected.value.includes(p.productId)))
watch([filter,categoryFilter,saleFilter,skuFilter],()=>{productPage.value=1})
function togglePage(){
    const ids=visibleProducts.value.map(p=>p.productId)
    if(onPage.value)selected.value=selected.value.filter(id=>!ids.includes(id))
    else {
        const next=[...new Set([...selected.value,...ids])]
        if(next.length>50){warning.value='一次最多可选 50 个商品。';return}
        selected.value=next
    }
}
const dutyFilter=ref(''),playerState=ref(''),playerSearch=ref(''),grabsFirst=ref(false)
const playerLabels:Record<string,string>={PENDING:'待审',APPROVED:'已通过',REJECTED:'未通过',FROZEN:'已冻结',ON_DUTY:'在岗',OFF_DUTY:'休息'}
const playerLabel=(key:string)=>Object.hasOwn(playerLabels,key)?playerLabels[key]:key
const matchPlayer=(p:{playerId:string;name:string;game?:string})=>
    [p.playerId,p.name,p.game].some(v=>v?.toLowerCase().includes(playerSearch.value.trim().toLowerCase()))
const filteredPlayers=computed(()=>roster.value.filter(p=>matchPlayer(p)&&(!dutyFilter.value||p.duty===dutyFilter.value)
    &&(!playerState.value||p.status===playerState.value)))
const termsRows=computed(()=>{
    const page=rules.value?.items.filter(matchPlayer)??[]
    return grabsFirst.value?page.sort((a,b)=>b.grabsLastHour-a.grabsLastHour):page
})
const pricePreview=(v:string)=>{try{return '¥'+formatCents(price(v))}catch{return ''}}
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
            if(keep()){
                catalog.value=a;assets.value=b
                selected.value=selected.value.filter(id=>a.products.some(p=>p.productId===id))
                productPage.value=Math.min(productPage.value,pageCount.value)
            }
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
    categoryFilter.value='';saleFilter.value='';skuFilter.value='';playerSearch.value='';dutyFilter.value='';playerState.value=''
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
            warning.value='结果未确认，请在此重试，勿重复提交。'
        }else{
            pending.value=undefined
            if(err.code===40907)warning.value='记录或引用已变更，请先重试再操作。'
            else if(err.code===40203)warning.value='退押通道未开通，押金未退回。'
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
function editSku(pid:string,p?:Catalog['skus'][number],copy=false){
    cancel();editing.value='sku'
    Object.assign(sku,p??{skuId:'',productId:pid,name:'',unit:'',priceCents:'',onSale:false})
    if(copy){sku.skuId='';sku.name='';sku.onSale=false}
}
const skuProduct=computed(()=>products.value.find(p=>p.productId===sku.productId))
const originalSku=computed(()=>skuProduct.value?.skus.find(s=>s.skuId===sku.skuId))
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
        const note='商品或价格变更后须重新确认 Android 准入。'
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
            },sku.skuId?'更新 SKU':'新建 SKU',[skuProduct.value?.title+' · '+sku.name,
                (originalSku.value?money(originalSku.value.priceCents)+' → ':'')+money(sku.priceCents)+' / '+sku.unit,
                sku.onSale?'在售':'停售',note],mutationValue,()=> '规格已保存。')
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
                mutationValue,result=>result.state==='PUBLISHED'?'新名片已发布。':'名片版本已驳回，保留线上旧版。',
                ()=>session.value?.owner===true&&cards.value.some(x=>x.playerId===a.row.playerId&&x.revision===a.row.revision))
        }else if(editing.value==='player'&&teamAction.value){
            const item=teamAction.value
            const current=roster.value.find(p=>p.playerId===item.player.playerId)
            if(current?.canManage!==true||!allowedPlayerActions(current).includes(item.action))
                throw new Error('当前账号或达人状态不允许该操作。')
            write('POST',`/players/${item.player.playerId}/review`,'players.manage',{action:item.action,reason:asText(reason.value,255)},
                actionNames[item.action],[current.name,reason.value],mutationValue,result=>'审核状态：'+String(result.status),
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
        operation.value==='ON'?'上架不代表已通过任何渠道准入。':'以门店最新状态为准。'
    const detail=operation.value==='PRICE'?'新价格 '+money(newPrice.value):operation.value==='CATEGORY'?'新分类 '+(catalog.value.categories.find(x=>x.categoryId===newCategory.value)?.name??''):''
    write('POST','/products/batch','catalog.write',body,'确认'+batchNames[operation.value],
        ['选中 '+selected.value.length+' 个商品',...(detail?[detail]:[]),info,
            ...chosenProducts.value.map(p=>p.title+' · '+p.productId)],batchResult,result=>{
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
        [row.depositNo+' · '+money(row.amountCents),approve?'押金仅可原路退回，通道未开通时无法退押。':'驳回不发起退款。'],
        depositResult,out=>out.status==='REFUNDED'?'押金已原路退回。':out.status==='PAID'?'审核已驳回，保持原缴存状态。':'当前状态：'+out.status,
        ()=>depositsList.value.some(d=>d.depositNo===no&&d.canReview===true))
})}
</script>

<template>
<section class="ui-page m4">
    <header class="art-card-header ui-page-head"><div><h1>{{ tabs.find(p=>p.id===view)?.name??'商品与达人' }}</h1>
        <p v-if="session">{{ session.clubName }}</p></div>
        <ArtButton v-if="session && !session.official" class="ui-btn" :disabled="blocked" @click="read">刷新</ArtButton>
    </header>
    <ArtEmpty v-if="!session||session.official">切换至私域门店后可用</ArtEmpty>
    <template v-else>
        <ElTabs v-model="activeTab" :before-leave="() => !(submitting || !!pending)">
            <ElTabPane v-for="tab in allowedTabs" :key="tab.id" :name="tab.id" :label="tab.name" />
        </ElTabs>
        <ArtLoading v-if="busy"/>
        <ElAlert v-if="readError" class="ui-error" type="error" :closable="false"><template #title>{{ readError }}</template></ElAlert>
        <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
        <ElAlert v-if="warning && !editing && !pending" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert>
        <ArtButton v-if="(readError||warning)&&!pending" class="ui-btn" :disabled="busy" @click="read()">重试最新记录</ArtButton>

        <ArtEmpty v-if="view==='m4.catalog'&&!can('catalog.read')">无权查看商品</ArtEmpty>
        <template v-if="view==='m4.catalog'&&catalog&&can('catalog.read')">
            <div class="ui-filter-bar">
                <div class="ui-toolbar">
                    <ElInput v-model="filter" class="art-input" type="search" clearable autocomplete="off" placeholder="商品 / SKU / 加购 / 游戏" aria-label="搜索商品或规格"/>
                    <ElSelect class="art-select" v-model="categoryFilter" aria-label="分类筛选" :empty-values="[null,undefined]"><ElOption value="" label="全部分类"/>
                        <ElOption v-for="c in catalog.categories" :key="c.categoryId" :value="c.categoryId" :label="c.name"/></ElSelect>
                    <ElSelect class="art-select" v-model="saleFilter" aria-label="上架状态" :empty-values="[null,undefined]"><ElOption value="" label="全部商品"/><ElOption value="on" label="已上架"/><ElOption value="off" label="已下架"/></ElSelect>
                    <ElSelect class="art-select" v-model="skuFilter" aria-label="规格筛选" :empty-values="[null,undefined]"><ElOption value="" label="全部规格"/><ElOption value="missing" label="缺少 SKU"/>
                        <ElOption value="pending" label="有在售未准入 SKU"/><ElOption value="live" label="有在售已准入 SKU"/></ElSelect>
                    <ArtButton text class="ui-btn ui-btn--quiet" @click="filter='';categoryFilter='';saleFilter='';skuFilter=''">重置</ArtButton>
                </div>
                <div class="ui-toolbar">
                <ArtButton type="primary" v-if="can('catalog.write')" class="ui-btn ui-btn--primary" :disabled="blocked" @click="editProduct()">新建商品</ArtButton>
                <ArtButton v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editCategory()">新建分类</ArtButton>
                </div>
            </div>
            <ArtDetails class="art-card ui-panel"><template #title>分类与下单字段 · {{ catalog.categories.length }}</template>
                <p v-if="!catalog.categories.length">暂无分类。</p>
                <ul><li v-for="c in catalog.categories" :key="c.categoryId">
                    {{ c.name }} · {{ c.usesDefault?'店铺默认字段（选填）':c.orderFields.map(v=>fieldNames[v]).join('、')||'不要求字段' }}
                    <ArtButton v-if="can('catalog.write')" class="ui-btn" :disabled="blocked" @click="editCategory(c)">编辑分类</ArtButton>
                </li></ul>
            </ArtDetails>
            <ArtForm v-if="can('catalog.write')" class="art-card ui-toolbar ui-panel" @submit.prevent="bulk">
                <ArtButton class="ui-btn" :disabled="!visibleProducts.length" @click="togglePage">{{ onPage && visibleProducts.length?'取消本页':'全选本页' }}</ArtButton>
                <ArtButton type="primary" link v-if="selected.length" class="ui-btn ui-btn--link" @click="selected=[]">清空跨页选择</ArtButton>
                <label>批量操作<ElSelect v-model="operation" class="art-select" :empty-values="[null,undefined]"><ElOption v-for="o in batchOps" :value="o" :key="o" :label="batchNames[o]"/></ElSelect></label>
                <ArtRequiredSelect v-if="operation==='CATEGORY'" v-model="newCategory" label="目标分类" placeholder="请选择"
                  :options="catalog.categories.map(c=>({value:c.categoryId,label:c.name}))"/>
                <label v-if="operation==='PRICE'">新价格（分）<ElInput v-model.trim="newPrice" class="art-input" inputmode="numeric" maxlength="10" required/>{{ pricePreview(newPrice) }}</label>
                <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="blocked||selected.length<1||selected.length>50">
                    核对 {{ selected.length }} 个选中商品</ArtButton>
            </ArtForm>
            <ArtEmpty v-if="!shown.length">没有符合当前筛选的商品。</ArtEmpty>
            <div v-else class="ui-pager">
                <span>匹配 {{ shown.length }} / {{ products.length }} 个商品</span>
                <div class="ui-toolbar">
                    <ArtButton class="ui-btn" :disabled="productPage===1" @click="productPage--">上一页</ArtButton>
                    {{ productPage }} / {{ pageCount }}
                    <ArtButton class="ui-btn" :disabled="productPage===pageCount" @click="productPage++">下一页</ArtButton>
                </div>
            </div>
            <article v-for="p in visibleProducts" :key="p.productId" class="art-card ui-panel product-card">
                <header class="art-card-header ui-page-head">
                <h2><ElCheckbox v-if="can('catalog.write')" :model-value="selected.includes(p.productId)"
                  :aria-label="'选择 '+p.title" :disabled="selected.length>=50&&!selected.includes(p.productId)"
                  @change="checked=>selected=checked?[...selected,p.productId]:selected.filter(id=>id!==p.productId)">
                  {{ p.title }}
                </ElCheckbox><span v-else>{{ p.title }}</span></h2>
                <ElTag disable-transitions class="ui-badge" :class="p.onSale?'ui-badge--ok':'ui-badge--orange'">{{ p.onSale?'已上架':'已下架' }}</ElTag>
                </header>
                <p>{{ p.productId }} · {{ p.category }} · {{ modeNames[p.purchaseMode] }} · {{ p.game }} / {{ p.platform }}</p>
                <ArtDetails><template #title>商品说明</template>{{ p.description }}</ArtDetails>
                <div v-if="can('catalog.write')" class="ui-toolbar">
                    <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="blocked" @click="editSku(p.productId)">新增 SKU</ArtButton>
                    <ArtButton class="ui-btn" :disabled="blocked" @click="editAddon(p.productId)">新增加购</ArtButton>
                    <ArtButton class="ui-btn" :disabled="blocked" @click="editProduct(p)">编辑商品和封面</ArtButton>
                </div>
                <div v-if="p.skus.length" class="ui-table-wrap">
                  <ArtTable :data="p.skus" row-key="skuId" :columns="[
                    { prop:'name', label:'SKU / 编号', minWidth:164 },
                    { prop:'priceCents', label:'单价', minWidth:96, align:'right' },
                    { prop:'onSale', label:'销售状态', minWidth:96 },
                    { prop:'approved', label:'Android 准入', minWidth:168 },
                    ...(can('catalog.write') ? [{ prop:'actions', label:'操作', minWidth:204 }] : []),
                  ]">
                    <template #name="{ row:s }">{{ s.name }}<br><small>{{ s.skuId }}</small></template>
                    <template #priceCents="{ row:s }"><strong>{{ money(s.priceCents) }}</strong> / {{ s.unit }}</template>
                    <template #onSale="{ row:s }">{{ s.onSale?'在售':'停售' }}</template>
                    <template #approved="{ row:s }"><ElTag disable-transitions class="ui-badge" :class="s.approved?'ui-badge--ok':'ui-badge--orange'">{{ s.approved?'已准入':'未准入' }}</ElTag></template>
                    <template #actions="{ row:s }">
                      <div class="ui-toolbar">
                      <ArtButton type="primary" link class="ui-btn ui-btn--link" :disabled="blocked" @click="editSku(p.productId,s)">编辑规格</ArtButton>
                      <ArtButton type="primary" link class="ui-btn ui-btn--link" :disabled="blocked" @click="editSku(p.productId,s,true)">复制为停售规格</ArtButton>
                      </div>
                    </template>
                  </ArtTable>
                </div>
                <p v-else class="ui-caption">尚未设置 SKU</p>
                <div v-for="a in p.extras" :key="a.addonId" class="ui-toolbar">
                    加购 {{ a.name }} · {{ money(a.priceCents) }} · {{ a.active?'启用':'停用' }}
                    <ArtButton type="primary" link v-if="can('catalog.write')" class="ui-btn ui-btn--link" :disabled="blocked" @click="editAddon(p.productId,a)">编辑加购</ArtButton>
                </div>
            </article>
        </template>
        <template v-if="view==='m4.media'&&assets">
            <ArtForm v-if="can('catalog.write')" class="art-card ui-panel ui-toolbar" @submit.prevent="uploadImage">
                <ArtFilePicker label="选择素材（PNG / JPEG）" :file="upload" @change="filePick"/>
                <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="blocked||!upload">核对上传</ArtButton>
            </ArtForm>
            <p v-if="replacement" class="ui-status">替换源：{{ replacement.label }}（{{ replacement.mediaId }}）。可翻页选择目标。
                <ArtButton class="ui-btn" :disabled="blocked" @click="replacement=undefined">取消选择</ArtButton></p>
            <ArtEmpty v-if="!assets.items.length">暂无本店已登记素材。</ArtEmpty>
            <article v-for="a in assets.items" :key="a.mediaId" class="art-card ui-panel">
                <h2>{{ a.label||'未命名图片' }}</h2><p>{{ a.mediaId }} · {{ a.mime }} · {{ a.bytes }} 字节 <span v-if="a.pinned">· 已置顶</span></p>
                <p v-if="a.truncated">引用超过可安全替换范围，当前不支持编辑、替换或归档。</p>
                <ul v-if="a.references.length"><li v-for="(r,n) in a.references" :key="n">{{ r.kind }} · {{ r.refId }}</li></ul>
                <p v-else>暂无可变引用。</p>
                <div class="ui-toolbar">
                    <ArtButton class="ui-btn" @click="image(`/media/library/${a.mediaId}/content`)">预览素材</ArtButton>
                    <template v-if="can('catalog.write')">
                        <ArtButton class="ui-btn" :disabled="blocked||a.truncated" @click="editAsset(a)">编辑标签与置顶</ArtButton>
                        <ArtButton v-if="!replacement&&a.references.length" class="ui-btn" :disabled="blocked||a.truncated" @click="replacement=a">选择为源素材</ArtButton>
                        <ArtButton type="primary" v-if="replacement&&replacement.mediaId!==a.mediaId" class="ui-btn ui-btn--primary" :disabled="blocked" @click="useReplacement(a)">替换成此图</ArtButton>
                        <ArtButton type="danger" plain v-if="!a.references.length" class="ui-btn ui-btn--danger" :disabled="blocked||a.truncated" @click="archive(a)">归档</ArtButton>
                    </template>
                </div>
            </article>
            <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="blocked||mediaOffset===0" @click="go(-1)">上一页</ArtButton>
                <ArtButton class="ui-btn" :disabled="blocked||!assets.hasMore" @click="go(1)">下一页</ArtButton></div>
        </template>
        <template v-if="view==='m4.players'&&!busy&&!readError">
            <ArtEmpty v-if="!roster.length">当前没有可查看的达人档案。</ArtEmpty>
            <div v-else class="ui-filter-bar">
                <div class="ui-toolbar">
                    <ElInput v-model="playerSearch" class="art-input" type="search" clearable placeholder="达人 / 编号 / 游戏" aria-label="搜索达人" autocomplete="off"/>
                    <ElSelect v-model="playerState" class="art-select" aria-label="审核状态" :empty-values="[null,undefined]"><ElOption value="" label="所有审核状态"/>
                        <ElOption v-for="s in new Set(roster.map(p=>p.status))" :key="s" :value="s" :label="playerLabel(s)"/></ElSelect>
                    <ElSelect v-model="dutyFilter" class="art-select" aria-label="在岗状态" :empty-values="[null,undefined]"><ElOption value="" label="所有在岗状态"/>
                        <ElOption v-for="s in new Set(roster.map(p=>p.duty))" :key="s" :value="s" :label="playerLabel(s)"/></ElSelect>
                </div>
                <span>当前列表 · 在岗 {{ roster.filter(p=>p.duty==='ON_DUTY').length }} · 待审 {{ roster.filter(p=>p.status==='PENDING').length }} · 匹配 {{ filteredPlayers.length }}</span>
            </div>
            <article v-for="p in filteredPlayers" :key="p.playerId" class="art-card ui-panel">
                <h2>{{ p.name }}</h2><p>{{ p.playerId }} · {{ p.game }} · {{ playerLabel(p.status) }} · <ElTag disable-transitions class="ui-badge" :class="p.duty==='ON_DUTY'?'ui-badge--ok':''">{{ playerLabel(p.duty) }}</ElTag> · 等级 {{ p.levelId==='0'?'未设置':p.levelId }}</p>
                <p v-if="p.rankLabel">申请段位：{{ p.rankLabel }}</p>
                <div class="ui-toolbar"><ArtButton v-if="p.hasProof" class="ui-btn" @click="image(`/players/${p.playerId}/proof`)">查看本店申请证明</ArtButton>
                    <ArtButton type="danger" plain v-for="a in allowedPlayerActions(p)" :key="a" class="ui-btn" :class="a==='TERMINATE'?'ui-btn--danger':undefined"
                    :disabled="blocked" @click="editPlayer(p,a)">{{ actionNames[a] }}</ArtButton></div>
            </article>
        </template>
        <template v-if="view==='m4.profiles'&&session.owner&&!busy&&!readError">
            <p class="ui-status">仅店主可终审。无有效审核凭证的名片不得发布。</p>
            <ArtEmpty v-if="!cards.length">暂无待审名片</ArtEmpty>
            <article v-for="p in cards" :key="p.playerId+':'+p.revision" class="art-card ui-panel">
                <h2>{{ p.oldName }} → {{ p.name }}</h2><p>待审核版本 {{ p.revision }} · {{ p.specialty }} · {{ p.bio }}</p>
                <div class="ui-toolbar">
                    <ArtButton v-if="p.voiceSec" class="ui-btn" @click="image(`/profile-reviews/${p.playerId}/${p.revision}/voice`,true)">试听 {{ p.voiceSec }} 秒申请音频</ArtButton>
                    <ArtButton class="ui-btn" :disabled="blocked" @click="reviewProfile(p,'REJECT')">驳回版本</ArtButton>
                    <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="blocked" @click="reviewProfile(p,'APPROVE')">核对发布</ArtButton>
                </div>
            </article>
        </template>
        <template v-if="view==='m4.terms'&&rules">
            <div class="ui-filter-bar">
                <div class="ui-toolbar">
                    <ElInput v-model="playerSearch" class="art-input" type="search" clearable placeholder="本页达人 / 编号" aria-label="搜索本页达人" autocomplete="off"/>
                    <ArtButton class="ui-btn" :aria-pressed="grabsFirst" @click="grabsFirst=!grabsFirst">本页抢单量优先</ArtButton>
                </div>
                <span>第 {{ termsPage }} 页 · {{ termsRows.length }} 人</span>
            </div>
            <ArtEmpty v-if="!rules.items.length">暂无达人账务投影。</ArtEmpty>
            <ArtEmpty v-else-if="!termsRows.length">本页没有符合条件的达人。</ArtEmpty>
            <div v-else class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
                <ArtTableHeader
                    v-model:table-size="tableSize"
                    v-model:stripe="tableStripe"
                    v-model:border="tableBorder"
                    v-model:fullscreen="tableFullscreen"
                    title="等级、押金与抢单"
                    :loading="busy"
                    @refresh="read"
                />
                <ArtTable :data="termsRows" row-key="playerId" :loading="busy" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
                { prop:'name', label:'达人', minWidth:164 },
                { prop:'levelId', label:'等级', minWidth:96 },
                { prop:'shareBps', label:'分成', minWidth:96, align:'right' },
                { prop:'paidDepositCents', label:'押金（已缴／应缴）', minWidth:154, align:'right' },
                { prop:'grabsLastHour', label:'近一小时成功抢单', minWidth:140 },
              ]">
                <template #name="{ row:r }">{{ r.name }}<br><small>{{ r.playerId }}</small></template>
                <template #levelId="{ row:r }">{{ r.levelId==='0'?'未设置':r.levelId }}</template>
                <template #shareBps="{ row:r }">{{ formatCents(String(r.shareBps)) }}%</template>
                <template #paidDepositCents="{ row:r }">
                  {{ money(r.paidDepositCents) }} / {{ money(r.requiredDepositCents) }}<br />
                  门店默认 {{ money(r.defaultDepositCents) }}<span v-if="r.overrideDepositCents!==null"> · 单人覆盖 {{ money(r.overrideDepositCents) }}</span>
                </template>
                <template #grabsLastHour="{ row:r }">{{ r.grabsLastHour }}</template>
              </ArtTable></div>
            <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="blocked||termsPage===1" @click="go(-1)">上一页</ArtButton>
                <ArtButton class="ui-btn" :disabled="blocked||!rules.hasMore" @click="go(1)">下一页</ArtButton></div>
        </template>
        <template v-if="view==='m4.deposits'&&!busy&&!readError">
            <p class="ui-status">退押须无欠款及在途业务，押金仅可原路退回。</p>
            <ArtEmpty v-if="!depositsList.length">暂无待审核的退押申请。</ArtEmpty>
            <article v-for="d in depositsList" :key="d.depositNo" class="art-card ui-panel"><h2>缴押单 {{ d.depositNo }}</h2>
                <p>达人 {{ d.playerId }} · {{ money(d.amountCents) }}</p>
                <div v-if="d.canReview===true && can('withdraw.approve')" class="ui-toolbar">
                    <ArtButton class="ui-btn" :disabled="blocked" @click="reviewDeposit(d.depositNo,false)">驳回</ArtButton>
                    <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="blocked" @click="reviewDeposit(d.depositNo,true)">核对原路退押</ArtButton>
                </div><p v-else>当前账号不能审核此笔，需由有权的独立员工处理。</p></article>
        </template>
        <WorkDialog v-if="editing&&!pending" label="编辑与审核" @cancel="cancel">
        <ArtForm class="m4-form" @submit.prevent="save">
            <template v-if="editing==='product'">
                <h2>商品资料</h2><label>商品名<ElInput v-model="product.title" class="art-input" required maxlength="100"/></label>
                <label>说明<ElInput type="textarea" v-model="product.description" class="art-input" required maxlength="4000"/></label>
                <label>游戏<ElInput v-model="product.game" class="art-input" required maxlength="64"/></label>
                <label>游戏端<ElInput v-model="product.platform" class="art-input" required maxlength="24"/></label>
                <ArtRequiredSelect v-model="product.categoryId" label="分类" placeholder="请选择"
                  :options="(catalog?.categories??[]).map(c=>({value:c.categoryId,label:c.name}))"/>
                <ArtRequiredSelect v-model="product.mediaId" label="商品封面" placeholder="请选择本店素材"
                  :options="[
                      ...(product.mediaId && !coverList.some(x=>x.mediaId===product.mediaId) ? [{value:product.mediaId,label:'现用封面 '+product.mediaId}] : []),
                      ...coverList.map(a=>({value:a.mediaId,label:a.label+'（'+a.mediaId+'）'}))
                    ]"/>
                <p v-if="!coverList.length&&!product.mediaId">新商品需要先到素材库上传封面。</p>
                <ElCheckbox v-model="product.onSale">上架（不替代 Android 准入）</ElCheckbox>
            </template>
            <template v-else-if="editing==='sku'">
                <h2>{{ sku.skuId?'编辑规格':'新建规格' }} · {{ skuProduct?.title }}</h2><label>名称<ElInput v-model="sku.name" class="art-input" maxlength="80" required/></label>
                <label>单位<ElInput v-model="sku.unit" class="art-input" maxlength="12" required/></label>
                <label>价格（分）<ElInput v-model.trim="sku.priceCents" class="art-input" inputmode="numeric" pattern="[1-9][0-9]*" maxlength="10" required/>
                    <strong>{{ pricePreview(sku.priceCents) }}</strong></label>
                <ElCheckbox v-model="sku.onSale">在售</ElCheckbox>
            </template>
            <template v-else-if="editing==='addon'">
                <h2>加购</h2><label>名称<ElInput v-model="addon.name" class="art-input" maxlength="64" required/></label>
                <label>价格（分）<ElInput v-model.trim="addon.priceCents" class="art-input" inputmode="numeric" pattern="[1-9][0-9]*" maxlength="10" required/>{{ pricePreview(addon.priceCents) }}</label>
                <ElCheckbox v-model="addon.active">启用</ElCheckbox>
            </template>
            <template v-else-if="editing==='category'">
                <h2>分类</h2><label>分类名<ElInput v-model="category.name" class="art-input" maxlength="64" required/></label>
                <fieldset><legend>启用的下单字段（备注为选填）</legend>
                    <ElCheckboxGroup v-model="category.orderFields">
                        <ElCheckbox v-for="f in fields" :key="f" :value="f">{{ fieldNames[f] }}</ElCheckbox>
                    </ElCheckboxGroup>
                </fieldset>
            </template>
            <template v-else-if="editing==='asset'">
                <h2>素材资料</h2><label>标签<ElInput v-model="assetLabel" class="art-input" maxlength="64" required/></label>
                <ElCheckbox v-model="pinned">置顶</ElCheckbox>
            </template>
            <template v-else-if="profileAction">
                <h2>店主名片复审 · {{ profileAction.row.name }}</h2>
                <label>审核理由<ElInput type="textarea" v-model="reason" class="art-input" maxlength="160" required/></label>
            </template>
            <template v-else-if="teamAction">
                <h2>{{ actionNames[teamAction.action] }} · {{ teamAction.player.name }}</h2>
                <label>审核说明<ElInput type="textarea" v-model="reason" class="art-input" maxlength="255" required/></label>
                <p>有未结款项、投诉或履约时不可通过；不能审核本人申请。</p>
            </template>
            <ElAlert v-if="warning" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert>
            <div class="ui-toolbar"><ArtButton class="ui-btn" @click="cancel">取消</ArtButton>
                <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="blocked">检查后继续</ArtButton></div>
        </ArtForm>
        </WorkDialog>
        <WorkDialog v-if="pending" :label="pending.title" :busy="submitting" @cancel="cancel">
            <ElAlert v-if="warning" class="ui-error" type="error" :closable="false"><template #title>{{ warning }}</template></ElAlert><ul><li v-for="(s,n) in pending.details" :key="n">{{ s }}</li></ul>
            <div class="ui-toolbar"><ArtButton class="ui-btn" :disabled="submitting" @click="cancel">取消</ArtButton>
                <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="submitting" @click="commit" :loading="submitting">确认提交</ArtButton></div>
        </WorkDialog>
        <WorkDialog v-if="preview" label="受限媒体预览" @cancel="wipePreview">
            <ArtAudio v-if="previewVoice" :key="preview" :src="preview" label="申请人提交的待审语音"/>
            <img v-else class="m4-photo" :src="preview" alt="当前授权的门店图片" />
        </WorkDialog>
    </template>
</section>
</template>
<style scoped>
.product-card h2 { margin:0; }
.product-card .art-details { font-size:13px; margin-block:8px 14px; color:var(--ui-text-secondary); }
.product-card .ui-table-wrap { margin-block:12px; }
.product-card td strong { white-space:nowrap; }
.m4 small { color:var(--ui-muted); }
.m4 label { display: inline-flex; align-items:center; flex-wrap:wrap; gap:.4rem .65rem; }
.m4-form { display:grid; gap:.8rem; }
.m4-form fieldset { display:flex; flex-wrap:wrap; gap:1rem; }
.m4-photo { display:block; max-inline-size:100%; max-block-size:70vh; object-fit:contain; margin-block-start:.75rem; }
</style>
