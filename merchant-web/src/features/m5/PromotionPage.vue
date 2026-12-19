<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { ack, fileAck, label, positive, promotion } from './contracts'
import { centsText, useAction, usePanel } from './useM5'
import PanelFeedback from './PanelFeedback.vue'
import ActionFeedback from './ActionFeedback.vue'

const merchant=useMerchant()
const owner=computed(()=>!!merchant.session.value?.owner&&!merchant.session.value.official&&merchant.can('promo.manage'))
const dashboard=usePanel(signal=>merchant.api.get('/promoter/dashboard',{decode:promotion,signal}))
const action=useAction()
const codeInput=ref(''), codeMode=ref<'apply'|'bind'>('apply')
const source=ref(''), value=ref(''), kind=ref<'rebate'|'invoice'>('rebate'), acknowledged=ref(false)
const invoiceMediaId=ref<string|null>(null), doc=ref<File|null>(null)
const eligible=computed(()=>dashboard.data.value?.clubs.filter(c=>positive(c.payableCents))??[])
const selectedClub=computed(()=>eligible.value.find(item=>item.sourceClubId===source.value))
const period=ref('')
const statements=computed(()=>dashboard.data.value?.statements.filter(s=>!period.value||s.settleMonth===period.value)??[])
watch([source,value,kind,invoiceMediaId],()=>{acknowledged.value=false})
watch(source,()=>{invoiceMediaId.value=null;doc.value=null;value.value=''})
const todayRequest=ref<string|null>(null)
const canUpload=computed(()=>owner.value&&merchant.can('orders.read'))
async function refresh(){todayRequest.value=null;acknowledged.value=false;await dashboard.load();if(dashboard.data.value)codeMode.value='bind'}
onMounted(refresh)
function enterCode(){
  if(!action.beforeSubmit(owner.value))return
  const code=codeInput.value.normalize('NFKC').trim().replace(/^\/s\//,'')
  if(!/^[\p{Script=Han}A-Za-z0-9]{2,16}$/u.test(code))return action.reject('推广码须为 2–16 个汉字、字母或数字。')
  const apply=codeMode.value==='apply'
  action.submit('POST',apply?'/promoter/apply':'/promoter/bind',{decode:ack,body:{code}},()=>{
    codeInput.value='';refresh()
  },apply?'推广申请已提交，等待平台认证。':'已绑定推广归属。')
}
function chooseFile(e:Event){
  const input=e.target as HTMLInputElement, value=input.files?.item(0)??null
  invoiceMediaId.value=null;doc.value=null
  if(!value)return
  if(!['image/png','image/jpeg'].includes(value.type)||value.size<1||value.size>2*1024*1024){
    input.value='';return action.reject('请选不超过 2 MiB 的 PNG 或 JPEG 凭证。')
  }
  doc.value=value
}
function upload(){
  if(!doc.value||!action.beforeSubmit(canUpload.value))return
  const body=new FormData();body.append('file',doc.value)
  action.submit('POST','/media',{query:{scope:'EVIDENCE'},decode:fileAck,body},
    receipt=>{invoiceMediaId.value=receipt.mediaId;doc.value=null},'私有凭证已附加，尚未提交申请。')
}
function requestFunds(){
  if(!action.beforeSubmit(owner.value)||!acknowledged.value)return
  const club=eligible.value.find(row=>row.sourceClubId===source.value)
  const amountCents=positive(value.value)
  if(!club||!amountCents||BigInt(amountCents)>BigInt(club.payableCents))return action.reject('申请金额不得超过可申请余额。')
  const rebate=kind.value==='rebate'
  if(!rebate&&(!invoiceMediaId.value||!canUpload.value))return action.reject('请先附加本店私有发票凭证。')
  const body={sourceClubId:club.sourceClubId,amountCents,acknowledged:true,invoiceMediaId:rebate?null:invoiceMediaId.value}
  action.submit('POST',rebate?'/promoter/convert-to-rebate':'/promoter/surplus-cashout',{decode:ack,body},()=>{
    acknowledged.value=false;source.value='';value.value='';invoiceMediaId.value=null;doc.value=null;refresh()
  },'申请已提交，待平台处理。')
}
function postRebate(){
  if(!action.beforeSubmit(owner.value))return
  const row=dashboard.data.value?.requests.find(r=>r.requestId===todayRequest.value)
  if(!row||row.kind!=='REBATE'||row.state!=='REVIEWED')return
  action.submit('POST',`/promoter/requests/${row.requestId}/post-rebate`,{decode:ack},()=>{
    todayRequest.value=null;refresh()
  },'已按平台复核结果记入商业折扣抵扣金。')
}
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>门店推广</h1><button class="ui-btn" type="button" @click="refresh">刷新</button></header>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <p v-if="dashboard.code.value===40400" class="ui-empty">此账号暂无可见的已激活推广档案。已提交的申请由平台认证。</p>
    <PanelFeedback v-else :state="dashboard.state.value" :error="dashboard.error.value" @reload="refresh"/>
    <form v-if="owner" class="ui-panel ui-toolbar" @submit.prevent="enterCode">
      <label>推广方式 <select v-model="codeMode" class="ui-input">
        <option v-if="!dashboard.data.value" value="apply">申请本店推广码</option><option value="bind">绑定推广归属</option>
      </select></label>
      <label>推广码 <input v-model.trim="codeInput" class="ui-input" maxlength="32" required></label>
      <button class="ui-btn" :disabled="!action.beforeSubmit(owner)||(codeMode==='apply'&&!!dashboard.data.value)">提交</button>
    </form>
    <template v-if="dashboard.data.value">
      <article class="ui-panel">
        <h2>{{dashboard.data.value.levelName}}</h2>
        <p>推广码 <strong>{{dashboard.data.value.code}}</strong> · {{dashboard.data.value.shareBps}} bps · {{dashboard.data.value.lifetime?'终身归属':'按绑定期限'}}</p>
      </article>
      <article class="ui-panel">
        <h2>一级推广归属</h2>
        <div v-if="dashboard.data.value.clubs.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>归属门店</th><th>有效期</th><th>累计净额</th><th>本月</th><th>待审</th><th>已结</th><th>冻结</th><th>追偿</th><th>可申请</th></tr></thead>
          <tbody><tr v-for="c in dashboard.data.value.clubs" :key="c.sourceClubId">
            <td>{{c.name}}</td><td>{{c.lifetime?'终身':c.expiresAt??'—'}}</td><td>{{centsText(c.earnedCents)}}</td>
            <td>{{centsText(c.monthCents)}}</td><td>{{centsText(c.heldCents)}}</td><td>{{centsText(c.settledCents)}}</td>
            <td>{{centsText(c.frozenCents)}}</td><td>{{centsText(c.recoveryCents)}}</td><td>{{centsText(c.payableCents)}}</td>
          </tr></tbody>
        </table></div><p v-else class="ui-empty">暂无已归属门店</p>
      </article>
      <article class="ui-panel">
        <div class="ui-toolbar"><h2>推广月结</h2>
          <select v-model="period" class="ui-input" aria-label="推广账期"><option value="">全部账期</option>
            <option v-for="p in new Set(dashboard.data.value.statements.map(s=>s.settleMonth))" :key="p" :value="p">{{p}}</option>
          </select>
        </div>
        <div v-if="statements.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>账期</th><th>门店</th><th>佣金</th><th>退单扣减</th><th>违规扣罚</th><th>释放</th><th>净额</th></tr></thead>
          <tbody><tr v-for="s in statements" :key="s.sourceClubId+s.settleMonth">
            <td>{{s.settleMonth}}</td><td>{{s.name}}</td><td>{{centsText(s.earnedCents)}}</td><td>{{centsText(s.refundCents)}}</td>
            <td>{{centsText(s.penaltyCents)}}</td><td>{{centsText(s.releaseCents)}}</td><td>{{centsText(s.netCents)}}</td>
          </tr></tbody>
        </table></div><p v-else class="ui-empty">暂无已封存账期</p>
      </article>
      <form v-if="owner&&eligible.length" class="ui-panel" @submit.prevent="requestFunds">
        <h2>提交推广结算申请</h2>
        <div class="ui-toolbar">
          <label>来源门店 <select v-model="source" class="ui-input" required :disabled="action.busy.value||action.canRetry.value"><option value="" disabled>请选择</option>
            <option v-for="c in eligible" :key="c.sourceClubId" :value="c.sourceClubId">{{c.name}} · {{centsText(c.payableCents)}}</option>
          </select></label>
          <label>申请金额（分） <input v-model.trim="value" class="ui-input" inputmode="numeric" maxlength="19" required></label>
          <button type="button" v-if="selectedClub" class="ui-btn ui-btn--link" @click="value=selectedClub.payableCents">填入全部可申请金额</button>
          <label>用途 <select v-model="kind" class="ui-input"><option value="rebate">转商业折扣抵扣金</option><option v-if="canUpload" value="invoice">企业凭票申请</option></select></label>
        </div>
        <p v-if="selectedClub && positive(value)" class="ui-caption">
          {{ selectedClub.name }} · 申请 {{ centsText(value) }} / 可申请 {{ centsText(selectedClub.payableCents) }}
        </p>
        <div v-if="kind==='invoice'" :key="source" class="ui-toolbar">
          <label>私有发票凭证 <input type="file" accept="image/png,image/jpeg" class="ui-input" @change="chooseFile"></label>
          <button type="button" class="ui-btn" :disabled="!doc||!action.beforeSubmit(canUpload)" @click="upload">附加凭证</button>
          <span v-if="invoiceMediaId" class="ui-status">已附加凭证</span>
        </div>
        <label><input v-model="acknowledged" type="checkbox"> 已核对来源与申请金额，由平台审核</label>
        <button class="ui-btn" :disabled="!acknowledged||!action.beforeSubmit(owner)">提交审核</button>
      </form>
      <article class="ui-panel">
        <h2>申请记录</h2>
        <div v-if="dashboard.data.value.requests.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>申请</th><th>账期</th><th>方式</th><th>金额</th><th>税额</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="r in dashboard.data.value.requests" :key="r.requestId">
            <td>{{r.requestId}}</td><td>{{r.settleMonth??'—'}}</td><td>{{label(r.kind)}}</td>
            <td>{{centsText(r.amountCents)}}</td><td>{{centsText(r.taxCents)}}</td><td>{{label(r.state)}}</td>
            <td>
              <template v-if="owner&&r.kind==='REBATE'&&r.state==='REVIEWED'">
                <button v-if="todayRequest!==r.requestId" class="ui-btn" type="button" @click="todayRequest=r.requestId">转入抵扣金</button>
                <button v-else type="button" class="ui-btn" :disabled="!action.beforeSubmit(owner)" @click="postRebate">确认转入 {{centsText(r.amountCents)}}</button>
              </template><span v-else>—</span>
            </td>
          </tr></tbody>
        </table></div><p v-else class="ui-empty">暂无结算申请</p>
      </article>
    </template>
  </section>
</template>
