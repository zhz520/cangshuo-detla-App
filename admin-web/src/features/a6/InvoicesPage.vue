<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import LegacyQueue from '../../modules/finance/LegacyQueue.vue'
import {onMounted,ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeInvoices,money,stateLabel} from '../a4/contracts.ts'
import {useFinanceRead} from '../a4/useFinance.ts'
import PageControls from '../a4/PageControls.vue'
import FinanceAction from '../../modules/finance/FinanceAction.vue'
import InvoiceEvidenceInput from '../../modules/finance/InvoiceEvidenceInput.vue'
import FileCopy from '../../modules/finance/FileCopy.vue'
import type {InvoiceAttachment} from '../../modules/finance/privateFile.ts'

const {api,can}=useAdmin(),page=ref(1),checked=ref(false),reference=ref(''),reason=ref('')
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
type Invoice=ReturnType<typeof decodeInvoices>['items'][number]
const item=shallowRef<Invoice>(),image=shallowRef<InvoiceAttachment|null>(null)
const queue=useFinanceRead((page:number,signal)=>api.get('/ops/invoices',{query:{page},signal,decode:decodeInvoices}))
function edit(invoice?:Invoice){
  checked.value=false;reference.value='';reason.value='';image.value=null;item.value=invoice
}
function load(value:number){edit();page.value=value;void queue.load(value)}
function refresh(){load(page.value)}
function label(row:Invoice){return '俱乐部 #'+row.clubId+' · '+row.period+' · 净额 '+money(row.amountCents)}
onMounted(refresh)
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>发票审核与登记</h1><p>按已核实的账期与净额审批。可登记 PDF 原件或影像，登记不代表税务验真或已签发。PDF 只下载，不在线预览。</p></div>
      <ArtButton native-type="button" class="ui-btn" @click="refresh">刷新</ArtButton>
    </header>
    <ArtCard as="section" v-if="item" :key="item.requestId" class="ui-panel">
      <div class="ui-toolbar"><h2>{{label(item)}}</h2><ArtButton native-type="button" class="ui-btn" @click="edit()">取消</ArtButton></div>
      <p>毛额 {{money(item.grossCents)}} · 折扣 {{money(item.discountCents)}} · 净额 {{money(item.amountCents)}}</p>
      <div v-if="item.state==='PENDING'" class="ui-toolbar">
        <label><ArtCheck><input v-model="checked" type="checkbox" /></ArtCheck> 已核对账期、毛额、抵扣与净额</label>
        <label>审批意见 <ElInput v-model.trim="reason" class="art-field" maxlength="240" /></label>
        <FinanceAction v-for="approve in [true,false]" :key="String(approve)" permission="A6.approve"
          :path="`/ops/finance/invoices/${item.requestId}/review`" :body="{terms:{approve,discountReviewed:checked,reason}}"
          :title="approve?'审核通过':'驳回'" :disabled="reason.length<2||(approve&&!checked)" :danger="!approve"
          :detail="label(item)+' · '+reason+(approve?'。通过后等待开票。':'。驳回后不可撤销。')" @done="refresh"/>
      </div>
      <div v-else-if="item.state==='AWAITING_TAX_PROVIDER'" class="ui-toolbar">
        <label>发票号码 <ElInput v-model.trim="reference" class="art-field" maxlength="48" autocomplete="off" /></label>
        <InvoiceEvidenceInput @change="image=$event"/>
        <label><ArtCheck><input v-model="checked" type="checkbox" /></ArtCheck> 已人工核实发票抬头、税号、号码与净额</label>
        <FinanceAction permission="A6.write" :path="`/ops/finance/invoices/${item.requestId}/register`"
          :body="{terms:{...image,reference,checked,amountCents:item.amountCents}}" title="登记电子发票"
          :disabled="!checked||!image||!/^[A-Z0-9]{8,48}$/.test(reference)"
          :detail="label(item)+'。PDF保留原字节，图片留存为清理元数据后的副本。不会发起开票、变更渠道账本或替代税务验真。'" @done="refresh"/>
      </div>
    </ArtCard>
    <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="商家申请"
        :show-add="false"
        :searchable="false"
        :loading="queue.loading.value"
        @refresh="refresh"
      />
      <ArtLoading v-if="queue.loading.value" />
      <p v-else-if="queue.error.value" class="ui-error" role="alert">{{queue.error.value}}</p>
      <template v-else-if="queue.result.value">
        <ElEmpty v-if="!queue.result.value.items.length" class="ui-empty" :image-size="82"><template #description>本页没有发票申请。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="queue.result.value.items" row-key="requestId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="申请编号 / 俱乐部" min-width="165">
              <template #default="{ row }">{{row.requestId}} / {{row.clubId}}</template>
            </ElTableColumn>
            <ElTableColumn label="账期" min-width="165">
              <template #default="{ row }">{{row.period}}</template>
            </ElTableColumn>
            <ElTableColumn label="毛额" min-width="138">
              <template #default="{ row }">{{money(row.grossCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="折扣" min-width="138">
              <template #default="{ row }">{{money(row.discountCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="净额" min-width="138">
              <template #default="{ row }">{{money(row.amountCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" min-width="165">
              <template #default="{ row }">{{stateLabel(row.state)}}</template>
            </ElTableColumn>
            <ElTableColumn label="操作" min-width="250">
              <template #default="{ row }">
                <ArtButton v-if="row.state==='PENDING'&&can('A6.approve')" class="ui-btn" native-type="button" @click="edit(row)">审核申请</ArtButton>
                <ArtButton v-if="row.state==='AWAITING_TAX_PROVIDER'&&can('A6.write')" class="ui-btn" native-type="button" @click="edit(row)">登记发票</ArtButton>
                <FileCopy v-if="row.state==='OFFLINE_DOCUMENT_REGISTERED'" :path="`/ops/finance/files/${row.requestId}`" label="获取发票附件" pdf-attachment/>
              </template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <PageControls :page="page" :has-more="queue.result.value.hasMore" :loading="queue.loading.value" @change="load"/>
      </template>
    </ArtCard>
    <LegacyQueue kind="invoices"/>
  </article>
</template>
