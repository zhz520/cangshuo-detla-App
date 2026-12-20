<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {computed,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId,cents,formatCents} from '../../core/decimal.ts'
import {object,pageOf,readClaim,recorded,settlement,stateName,text} from '../a13/partner.ts'
import {useRead} from '../a13/useRead.ts'
import {claimControls,periodExecutor,readMarker} from './period-capability.ts'
import PageControls from '../a4/PageControls.vue'
import EvidenceInput from '../../modules/finance/EvidenceInput.vue'
import FinanceAction from '../../modules/finance/FinanceAction.vue'
import FileCopy from '../../modules/finance/FileCopy.vue'
import type {ReceiptImage} from '../../modules/finance/privateFile.ts'
const {can,session}=useAdmin()
function openPeriod(value:unknown){
  const r=object(value),period=text(r.period)
  if(!/^20\d{2}-(?:0[1-9]|1[0-2])$/.test(period))throw new TypeError()
  const terms={period,entries:adminId(r.entries),earnedCents:cents(r.earnedCents),refundCents:cents(r.refundCents),
    penaltyCents:cents(r.penaltyCents),releaseCents:cents(r.releaseCents),netCents:cents(r.netCents)}
  if(BigInt(terms.earnedCents)-BigInt(terms.refundCents)-BigInt(terms.penaltyCents)+BigInt(terms.releaseCents)!==BigInt(terms.netCents))throw new TypeError()
  return {club:adminId(r.clubId),pid:adminId(r.promoterId),terms}
}
function recordOf(value:unknown){
  const v=object(value)
  return {...readClaim(value),bank:readMarker(v.bankAttached)===true,tax:readMarker(v.taxAttached)===true,
    offline:readMarker(v.offlinePaid)===true,periodRecorded:readMarker(v.periodRecorded)===true,
    distinctApplicant:readMarker(v.distinctApplicant)===true,liveReview:readMarker(v.liveWebReview)===true,
    ownReview:readMarker(v.ownWebReview)}
}
const pending=useRead('A15.read','/ops/finance/periods',x=>({
  ...pageOf(x,openPeriod),periodExecutor:periodExecutor(object(x).periodExecutor)
}))
const {page,data,busy,error,go,load}=useRead('A15.read','/ops/settlements',x=>({
  months:settlement(x).months,claims:pageOf(object(x).claims,recordOf),periodExecutor:periodExecutor(object(x).periodExecutor)
}))
const current=shallowRef<ReturnType<typeof recordOf>>()
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const checked=ref(false),tax=ref('0'),reason=ref(''),transfer=ref(''),taxRef=ref('')
const image=shallowRef<ReceiptImage|null>(null)
function select(r?:ReturnType<typeof recordOf>){
  current.value=r;checked.value=false;tax.value=r?.taxCents??'0'
  reason.value='';transfer.value='';taxRef.value='';image.value=null
}
watch(data,()=>select(),{flush:'sync'})
function refresh(){select();void load();void pending.load()}
const controls=computed(()=>current.value?claimControls(data.value?.periodExecutor??'UNAVAILABLE',current.value):null)
const net=computed(()=>current.value?(BigInt(current.value.amountCents)-BigInt(current.value.taxCents)).toString():'0')
const upload=computed(()=>!current.value?.bank?'TRANSFER':!current.value.tax&&current.value.taxCents!=='0'?'TAX':null)
const permitted=(value:string)=>/^[A-Z0-9]{8,48}$/.test(value)
const kind=(k:string)=>({BANK_INVOICE:'对公发票',WITHHOLD:'自然人代扣',REBATE:'转抵扣金'}[k]??k)
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head">
      <div><h1>推广月结与付款凭证</h1><p>按来源门店逐月核算。只登记线下已发生的付款，不发起银行转账。</p></div>
      <ArtButton class="ui-btn" native-type="button" @click="refresh">刷新</ArtButton>
    </header>
    <p v-if="!session?.financiallyAccredited&&(can('A15.write')||can('A15.approve'))" role="status">
      封账、审核通过与凭证登记需先完成「资金资格」验证。线下结清须另一名独立管理员核对，不能互相代建或重置账号。
    </p>
    <ArtCard as="section" class="ui-panel">
      <h2>待封账月份</h2>
      <ArtLoading v-if="pending.busy.value" />
      <p v-else-if="pending.error.value" class="ui-error">{{pending.error.value}}</p>
      <template v-else-if="pending.data.value">
        <p v-if="pending.data.value.periodExecutor==='UNAVAILABLE'" role="status">当前环境仅查看待核算月份，不支持封账。</p>
        <p v-else role="status">隔离测试可核验封账，仍须通过账证与权限校验。</p>
        <ElEmpty v-if="!pending.data.value.items.length" class="ui-empty" :image-size="82"><template #description>无可核算的历史月份。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="pending.data.value.items" :row-key="(r: any) => r.club+':'+r.pid">
            <ElTableColumn label="账期" min-width="165">
              <template #default="{ row: r }">{{r.terms.period}}</template>
            </ElTableColumn>
            <ElTableColumn label="门店 / 推广员" min-width="165">
              <template #default="{ row: r }">{{r.club}} / {{r.pid}}</template>
            </ElTableColumn>
            <ElTableColumn label="应计（元）" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.terms.earnedCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="退款 / 扣罚 / 释放" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.terms.refundCents)}} / {{formatCents(r.terms.penaltyCents)}} / {{formatCents(r.terms.releaseCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="净额（元）" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.terms.netCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="操作" min-width="250">
              <template #default="{ row: r }">
                <FinanceAction v-if="pending.data.value.periodExecutor==='ISOLATED_FIXTURE'" permission="A15.write" :path="`/ops/finance/periods/${r.club}/${r.pid}`" :body="{terms:r.terms}"
                  title="核算封账" :disabled="!session?.financiallyAccredited" :detail="r.terms.period+' · 门店 #'+r.club+' · 推广员 #'+r.pid+'，核算 '+r.terms.entries+' 笔，净额 ¥'+formatCents(r.terms.netCents)+'。缺少可信账证时拒绝封账。'" @done="refresh"/>
                <span v-else>仅查看</span>
              </template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <PageControls :page="pending.page.value" :has-more="pending.data.value.hasMore" :loading="pending.busy.value" @change="pending.go"/>
      </template>
    </ArtCard>
    <ArtCard as="section" v-if="current" :key="current.requestId" class="ui-panel">
      <div class="ui-toolbar"><h2>工单 #{{current.requestId}} · {{kind(current.kind)}} · ¥{{formatCents(current.amountCents)}}</h2>
        <ArtButton class="ui-btn" native-type="button" @click="select()">关闭</ArtButton>
      </div>
      <p>门店 #{{current.clubId}} · 推广员 #{{current.promoterId}} · {{current.period}}</p>
      <div class="ui-toolbar">
        <FileCopy v-if="current.invoiceAttached" :path="`/ops/finance/claims/${current.requestId}/invoice`" label="查看发票"/>
        <FileCopy v-if="current.bank" :path="`/ops/finance/claims/${current.requestId}/files/TRANSFER`" label="查看付款回单"/>
        <FileCopy v-if="current.tax" :path="`/ops/finance/claims/${current.requestId}/files/TAX`" label="查看完税证明"/>
      </div>
      <p v-if="data?.periodExecutor==='UNAVAILABLE'" role="status">当前环境不支持审核通过、登记新凭证或结清；历史凭证仍可查看。</p>
      <div v-if="controls?.deny&&can('A15.write')" class="ui-toolbar">
        <label v-if="controls.approve">代扣税额（分） <ElInput v-model.trim="tax" class="art-field" maxlength="19" inputmode="numeric" /></label>
        <label>审核说明 <ElInput v-model.trim="reason" class="art-field" maxlength="240" /></label>
        <label v-if="controls.approve"><ArtCheck><input v-model="checked" type="checkbox" /></ArtCheck> 已核原始申请、代扣依据及金额</label>
        <FinanceAction v-if="controls.approve" permission="A15.write"
          :path="`/ops/finance/claims/${current.requestId}/review`"
          :body="{terms:{approve:true,amountCents:current.amountCents,taxCents:tax,reason,checked}}"
          title="确认审核" :disabled="reason.length<2||!session?.financiallyAccredited||!checked||!/^(0|[1-9][0-9]{0,18})$/.test(tax)"
          :detail="reason+'。审核后尚未付款。'" @done="refresh"/>
        <FinanceAction permission="A15.write" :path="`/ops/finance/claims/${current.requestId}/review`"
          :body="{terms:{approve:false,amountCents:current.amountCents,taxCents:'0',reason,checked:false}}"
          title="驳回申请" :danger="true" :disabled="reason.length<2"
          :detail="reason+'。释放本次申请占额，不会付款。'" @done="refresh"/>
      </div>
      <template v-if="current.state==='REVIEWED'&&current.kind!=='REBATE'">
        <p>应核净额 ¥{{formatCents(net)}} · 代扣 ¥{{formatCents(current.taxCents)}}</p>
        <div v-if="controls?.proof&&upload&&can('A15.write')" class="ui-toolbar">
          <EvidenceInput @change="image=$event"/>
          <label>{{upload==='TAX'?'完税凭证号':'银行回单号'}} <ElInput v-model.trim="transfer" autocomplete="off" class="art-field" maxlength="48" /></label>
          <label><ArtCheck><input v-model="checked" type="checkbox" /></ArtCheck> 已核实线下凭证、收款主体、金额及账期</label>
          <FinanceAction permission="A15.write" :path="`/ops/finance/claims/${current.requestId}/proof`"
            :body="{terms:{purpose:upload,image:{...image,checked,reference:transfer,amountCents:upload==='TAX'?current.taxCents:net}}}"
            :title="upload==='TAX'?'登记完税凭证':'登记付款回单'" :disabled="!session?.financiallyAccredited||!checked||!image||!permitted(transfer)"
            detail="仅限原审核人按已核实的线下凭证登记。凭证不可覆盖，登记不会直接结清。" @done="refresh"/>
        </div>
        <div v-else-if="controls?.settle&&can('A15.approve')" class="ui-toolbar">
          <label>银行回单号 <ElInput v-model.trim="transfer" class="art-field" maxlength="48" autocomplete="off" /></label>
          <label v-if="current.taxCents!=='0'">完税凭证号 <ElInput v-model.trim="taxRef" class="art-field" maxlength="48" autocomplete="off" /></label>
          <label>复核说明 <ElInput v-model.trim="reason" class="art-field" maxlength="240" /></label>
          <label><ArtCheck><input v-model="checked" type="checkbox" /></ArtCheck> 已独立核实线下到账、税额与凭证</label>
          <FinanceAction permission="A15.approve" :path="`/ops/finance/claims/${current.requestId}/settle`"
            :body="{terms:{transferRef:transfer,taxRef,netCents:net,reason,checked}}" title="确认线下结清"
            :disabled="!session?.financiallyAccredited||!checked||reason.length<2||!permitted(transfer)||(current.taxCents!=='0'&&!permitted(taxRef))"
            :detail="'工单 #'+current.requestId+' 线下实付 ¥'+formatCents(net)+'。不发起银行转账，原审核人不得自批。'" @done="refresh"/>
        </div>
        <p v-else-if="controls?.waiting">等待{{upload?'原经办人登记凭证':'另一位管理员独立复核'}}。</p>
        <p v-else-if="data?.periodExecutor==='ISOLATED_FIXTURE'">当前没有可继续处理的独立初审记录。</p>
      </template>
    </ArtCard>
    <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="结算申请"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="refresh"
      />
      <ArtLoading v-if="busy" /><p v-else-if="error" class="ui-error">{{error}}</p>
      <template v-if="data">
        <ElEmpty v-if="!data.claims.items.length" class="ui-empty" :image-size="82"><template #description>本页无申请。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="data.claims.items" row-key="requestId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="工单 / 账期" min-width="165">
              <template #default="{ row: r }">{{r.requestId}} · {{r.period??'未归期'}}</template>
            </ElTableColumn>
            <ElTableColumn label="来源 / 推广员" min-width="138">
              <template #default="{ row: r }">{{r.clubId}} / {{r.promoterId}}</template>
            </ElTableColumn>
            <ElTableColumn label="类型" min-width="138">
              <template #default="{ row: r }">{{kind(r.kind)}}</template>
            </ElTableColumn>
            <ElTableColumn label="毛额 / 税（元）" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.amountCents)}} / {{formatCents(r.taxCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" min-width="165">
              <template #default="{ row: r }">{{r.state==='PAID'?(recorded(r)?(r.offline?'线下实付已复核':'已核实付款'):'待核实'):stateName(r.state)}}</template>
            </ElTableColumn>
            <ElTableColumn label="处理" min-width="138">
              <template #default="{ row: r }"><ArtButton class="ui-btn" native-type="button" @click="select(r)">查看明细</ArtButton></template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <h2>已封账明细</h2>
        <ElEmpty v-if="!data.months.items.length" class="ui-empty" :image-size="82"><template #description>本页无封账记录。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="data.months.items" :row-key="(r: any) => r.clubId+':'+r.promoterId+':'+r.period">
            <ElTableColumn label="账期" min-width="165">
              <template #default="{ row: r }">{{r.period}}</template>
            </ElTableColumn>
            <ElTableColumn label="来源 / 推广员" min-width="138">
              <template #default="{ row: r }">{{r.clubId}} / {{r.promoterId}}</template>
            </ElTableColumn>
            <ElTableColumn label="应计" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.earnedCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="退款" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.refundCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="扣罚" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.penaltyCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="释放" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.releaseCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="净额（元）" min-width="138">
              <template #default="{ row: r }">{{formatCents(r.netCents)}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <PageControls :page="page" :has-more="data.claims.hasMore||data.months.hasMore" :loading="busy" @change="go"/>
      </template>
    </ArtCard>
  </article>
</template>
