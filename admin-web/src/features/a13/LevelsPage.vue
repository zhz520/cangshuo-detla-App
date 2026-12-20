<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import LegacyQueue from '../../modules/finance/LegacyQueue.vue'
import {computed,ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId,cursor} from '../../core/decimal.ts'
import {makeLevel,object,pageOf,readLevel} from './partner.ts'
import {useRead} from './useRead.ts'
import PageControls from '../a4/PageControls.vue'
import FinanceAction from '../../modules/finance/FinanceAction.vue'
const {can}=useAdmin()
function level(v:unknown){
  const d=object(v)
  return {...readLevel(v),revision:adminId(d.revision),minimum:cursor(d.minimum),rankOrder:cursor(d.rankOrder)}
}
const {page,data,busy,error,go,load}=useRead('A13.read','/ops/levels',v=>pageOf(v,level))
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const editing=shallowRef<{id:string;revision:string}>(),code=ref(''),name=ref(''),rate=ref(''),months=ref('12')
const life=ref(false),minimum=ref('0'),rank=ref('0')
function edit(item?:ReturnType<typeof level>){
  editing.value={id:item?.levelId??'0',revision:item?.revision??'0'}
  code.value=item?.code??'';name.value=item?.name??'';rate.value=item?.shareBps.toString()??''
  months.value=item?.months.toString()??'12';life.value=item?.lifetime??false
  minimum.value=item?.minimum??'0';rank.value=item?.rankOrder??'0'
}
const terms=computed(()=>{
  const target=editing.value
  if(!target||![minimum.value,rank.value].every(v=>/^(0|[1-9][0-9]{0,5})$/.test(v)))return null
  try{return {revision:target.revision,task:target.id==='0'?'CREATE':'EDIT',
    rules:makeLevel(code.value,name.value,rate.value,life.value,months.value),
    minimum:Number(minimum.value),rankOrder:Number(rank.value)}}catch{return null}
})
function refresh(){editing.value=undefined;void load()}
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>推广等级与抽佣阶梯</h1>
      <p>比例以平台净服务费为基数。调整只影响后续结算条件，不撤销既有终身权益。</p></div>
      <div class="ui-toolbar"><ArtButton class="ui-btn" native-type="button" @click="refresh">刷新</ArtButton>
        <ArtButton type="primary" v-if="can('A13.write')" native-type="button" class="ui-btn ui-btn--primary" @click="edit()">新增等级</ArtButton>
      </div>
    </header>
    <ArtCard as="section" v-if="editing" class="ui-panel">
      <h2>{{editing.id==='0'?'新增等级':'修改等级 · '+code}}</h2>
      <div class="ui-toolbar">
        <label>代码 <ElInput v-model.trim="code" maxlength="32" :disabled="editing.id!=='0'" class="art-field" placeholder="例如 STAR" /></label>
        <label>等级名称 <ElInput v-model.trim="name" maxlength="64" class="art-field" /></label>
        <label>提成基点 <ElInput v-model="rate" maxlength="4" inputmode="numeric" class="art-field" placeholder="1500–3300" /></label>
        <label>期限（月） <ElInput v-model="months" maxlength="3" inputmode="numeric" class="art-field" /></label>
        <label><ArtCheck><input v-model="life" type="checkbox" /></ArtCheck> 默认终身</label>
        <label>活跃门店门槛 <ElInput v-model="minimum" inputmode="numeric" maxlength="6" class="art-field" /></label>
        <label>排序 <ElInput v-model="rank" inputmode="numeric" maxlength="6" class="art-field" /></label>
      </div>
      <p v-if="!terms" class="ui-status">请填写大写英文代码、名称、1500–3300 基点和 1–120 个月；门槛与排序均为非负整数。</p>
      <div class="ui-toolbar"><FinanceAction permission="A13.write" :path="`/ops/finance/levels/${editing.id}`"
          title="保存等级" :body="{terms}" :disabled="!terms" @done="refresh"
          :detail="name+' · '+rate+' 基点 · '+(life?'终身':months+' 个月')+'。适用中的期限只可延长，不回收。'"/>
        <ArtButton native-type="button" class="ui-btn" @click="editing=undefined">取消</ArtButton></div>
    </ArtCard>
    <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="等级列表"
        :show-add="can('A13.write')"
        :searchable="false"
        :loading="busy"
        @add="edit()"
        @refresh="refresh"
      />
      <ArtLoading v-if="busy" /><p v-else-if="error" role="alert" class="ui-error">{{error}}</p>
      <template v-else-if="data">
        <ElEmpty v-if="!data.items.length" class="ui-empty" :image-size="82"><template #description>没有已配置等级。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="data.items" row-key="levelId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="名称 / 代码" min-width="165">
              <template #default="{ row: r }">{{r.name}} / {{r.code}}</template>
            </ElTableColumn>
            <ElTableColumn label="等级编号" min-width="165">
              <template #default="{ row: r }">{{r.levelId}}</template>
            </ElTableColumn>
            <ElTableColumn label="门店数下限" min-width="165">
              <template #default="{ row: r }">{{r.minimum}}</template>
            </ElTableColumn>
            <ElTableColumn label="提成" min-width="138">
              <template #default="{ row: r }">{{(r.shareBps/100).toFixed(2)}}%</template>
            </ElTableColumn>
            <ElTableColumn label="期限" min-width="138">
              <template #default="{ row: r }">{{r.lifetime?'终身':r.months+'个月'}}</template>
            </ElTableColumn>
            <ElTableColumn label="排序" min-width="138">
              <template #default="{ row: r }">{{r.rankOrder}}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" min-width="165">
              <template #default="{ row: r }">{{r.enabled?'启用':'停用'}}</template>
            </ElTableColumn>
            <ElTableColumn label="操作" min-width="250">
              <template #default="{ row: r }">
                <div v-if="can('A13.write')" class="ui-toolbar">
                  <ArtButton v-if="r.enabled" class="ui-btn" native-type="button" @click="edit(r)">编辑</ArtButton>
                  <FinanceAction permission="A13.write" :path="`/ops/finance/levels/${r.levelId}`" :title="r.enabled?'停用':'启用'"
                    :body="{terms:{task:r.enabled?'DISABLE':'ENABLE',revision:r.revision}}" :detail="r.name+' · 被推广员引用时不可停用。'" @done="refresh"/>
                  <FinanceAction v-if="!r.enabled" permission="A13.write" :path="`/ops/finance/levels/${r.levelId}`" title="删除" danger
                    :body="{terms:{task:'DELETE',revision:r.revision}}" :detail="'删除未引用等级 '+r.name+'。操作不可撤销。'" @done="refresh"/>
                </div>
              </template>
            </ElTableColumn>
          </ArtTable>
        </div>
        <PageControls :page="page" :has-more="data.hasMore" :loading="busy" @change="go"/>
      </template>
    </ArtCard>
    <LegacyQueue kind="levels"/>
  </article>
</template>
