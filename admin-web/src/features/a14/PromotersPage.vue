<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import LegacyQueue from '../../modules/finance/LegacyQueue.vue'
import {computed,ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId} from '../../core/decimal.ts'
import {makePromoter,maySetPolicy,object,pageOf,readPromoter} from '../a13/partner.ts'
import {useRead} from '../a13/useRead.ts'
import PageControls from '../a4/PageControls.vue'
import FinanceAction from '../../modules/finance/FinanceAction.vue'
const {can}=useAdmin()
function partner(value:unknown){
  const row=object(value)
  return {...readPromoter(value),revision:adminId(row.revision),waiting:row.admission==='AWAITING_CONTRACT',
    live:row.codeLive===true||row.codeLive===1||row.codeLive==='1'}
}
const {page,data,busy,error,go,load}=useRead('A14.read','/ops/promoters',v=>pageOf(v,partner))
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const selected=shallowRef<ReturnType<typeof partner>>()
const level=ref(''),share=ref(''),lifetime=ref<'inherit'|'yes'|'no'>('inherit'),code=ref(''),reason=ref('')
function edit(r:ReturnType<typeof partner>){
  selected.value=r;level.value=r.levelId;code.value='';reason.value=''
  share.value=r.customBps?.toString()??''
  lifetime.value=r.customLifetime===null?'inherit':r.customLifetime?'yes':'no'
}
const rules=computed(()=>{try{return makePromoter(level.value,share.value,lifetime.value)}catch{return null}})
function refresh(){selected.value=undefined;void load()}
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>推广员与招商码</h1><p>资格复核与签约分开。停发招商码不撤销已经生效的归因。</p></div>
      <ArtButton class="ui-btn" native-type="button" @click="refresh">刷新</ArtButton></header>
    <ArtCard as="section" v-if="selected" class="ui-panel">
      <div class="ui-toolbar"><h2>推广员 #{{selected.promoterId}}</h2><ArtButton class="ui-btn" native-type="button" @click="selected=undefined">取消</ArtButton></div>
      <div v-if="selected.status==='PENDING_AUDIT'&&can('A14.approve')" class="ui-toolbar">
        <template v-if="!selected.waiting">
          <label>审核意见 <ElInput v-model.trim="reason" class="art-field" maxlength="240" /></label>
          <FinanceAction v-for="task in ['ACCEPT','DECLINE']" :key="task" permission="A14.approve" :path="`/ops/finance/admissions/${selected.promoterId}`"
            :body="{terms:{task,revision:selected.revision,reason}}" :title="task==='ACCEPT'?'审核通过':'驳回申请'" :danger="task==='DECLINE'"
            :detail="reason+(task==='ACCEPT'?'。仅在签约回执核验通过后正式入驻。':'。驳回后本申请终止。')"
            :disabled="reason.length<2||task==='ACCEPT'&&!selected.adultVerified" @done="refresh"/>
        </template>
        <FinanceAction v-else permission="A14.approve" :path="`/ops/finance/admissions/${selected.promoterId}`"
          :body="{terms:{task:'VERIFY',revision:selected.revision}}" title="核验签约" detail="重新核实签约回执，缺少可信签章时保持待签约。" @done="refresh"/>
      </div>
      <template v-if="maySetPolicy(selected)&&can('A14.write')">
        <div class="ui-toolbar">
          <label>等级编号 <ElInput v-model.trim="level" class="art-field" inputmode="numeric" maxlength="19" /></label>
          <label>特批基点 <ElInput v-model.trim="share" class="art-field" inputmode="numeric" maxlength="4" placeholder="留空继承等级" /></label>
          <label>抽佣期限 <ElSelect v-model="lifetime" class="art-choice" :teleported="false"><ElOption value="inherit" label="继承等级" /><ElOption value="yes" label="终身" /><ElOption value="no" label="按期限" /></ElSelect></label>
          <FinanceAction permission="A14.write" :path="`/ops/finance/partners/${selected.promoterId}`"
            :body="{terms:{task:'POLICY',revision:selected.revision,rules}}" :disabled="!rules" title="保存特批"
            :detail="'等级 #'+level+' · '+(share?share+' 基点':'继承比例')+'。已授予的终身权益不回收。'" @done="refresh"/>
        </div>
        <div class="ui-toolbar">
          <label>专属招商码 <ElInput v-model.trim="code" class="art-field" maxlength="16" placeholder="留空恢复原码" /></label>
          <FinanceAction permission="A14.write" :path="`/ops/finance/partners/${selected.promoterId}`"
            :body="{terms:{task:'ISSUE',revision:selected.revision,code}}" title="发放招商码" :disabled="!code&&selected.live"
            :detail="'新码 '+(code||'沿用原码')+'。已有归因的账号不能替换原码。'" @done="refresh"/>
          <FinanceAction v-if="selected.live" permission="A14.write" :path="`/ops/finance/partners/${selected.promoterId}`"
            :body="{terms:{task:'PAUSE',revision:selected.revision}}" title="停用招商码" detail="阻止新增绑定，原有合同与历史佣金不受影响。" danger @done="refresh"/>
        </div>
      </template>
    </ArtCard>
    <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="推广员名单"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="refresh"
      />
      <ArtLoading v-if="busy" /><p v-else-if="error" role="alert" class="ui-error">{{error}}</p>
      <template v-else-if="data">
        <ElEmpty v-if="!data.items.length" class="ui-empty" :image-size="82"><template #description>暂无推广申请。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="data.items" row-key="promoterId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="推广员 / 类型" min-width="138">
              <template #default="{ row: r }">{{r.promoterId}} / {{r.entityType}}</template>
            </ElTableColumn>
            <ElTableColumn label="审核进度" min-width="138">
              <template #default="{ row: r }">{{r.status==='PENDING_AUDIT'?(r.waiting?'待电子签约':'待审核'):r.status==='REJECTED'?'已驳回':r.status==='ACTIVE'?'已入驻':r.status}} · {{r.adultVerified?'实名成年':'待实名'}}</template>
            </ElTableColumn>
            <ElTableColumn label="等级" min-width="138">
              <template #default="{ row: r }">{{r.levelId}}</template>
            </ElTableColumn>
            <ElTableColumn label="提成" min-width="138">
              <template #default="{ row: r }">{{(r.effectiveBps/100).toFixed(2)}}% · {{r.lifetime?'终身':'按期限'}}</template>
            </ElTableColumn>
            <ElTableColumn label="招商码" min-width="138">
              <template #default="{ row: r }">{{r.live?r.promoCode??'未发放':'已停用'}}</template>
            </ElTableColumn>
            <ElTableColumn label="管理" min-width="250">
              <template #default="{ row: r }">
                <ArtButton v-if="r.status==='PENDING_AUDIT'&&can('A14.approve')||maySetPolicy(r)&&can('A14.write')"
                native-type="button" class="ui-btn" @click="edit(r)">{{r.status==='PENDING_AUDIT'?'审核':'管理'}}</ArtButton>
              </template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <PageControls :page="page" :has-more="data.hasMore" :loading="busy" @change="go"/>
      </template>
    </ArtCard>
    <LegacyQueue kind="promoters"/>
  </article>
</template>
