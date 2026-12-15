<script setup lang="ts">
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
      <div class="ui-toolbar"><button class="ui-btn" type="button" @click="refresh">刷新</button>
        <button v-if="can('A13.write')" type="button" class="ui-btn ui-btn--primary" @click="edit()">新增等级</button>
      </div>
    </header>
    <section v-if="editing" class="ui-panel">
      <h2>{{editing.id==='0'?'新增等级':'修改等级 · '+code}}</h2>
      <div class="ui-toolbar">
        <label>代码 <input v-model.trim="code" maxlength="32" :disabled="editing.id!=='0'" class="ui-input" placeholder="例如 STAR"></label>
        <label>等级名称 <input v-model.trim="name" maxlength="64" class="ui-input"></label>
        <label>提成基点 <input v-model="rate" maxlength="4" inputmode="numeric" class="ui-input" placeholder="1500–3300"></label>
        <label>期限（月） <input v-model="months" maxlength="3" inputmode="numeric" class="ui-input"></label>
        <label><input v-model="life" type="checkbox"> 默认终身</label>
        <label>活跃门店门槛 <input v-model="minimum" inputmode="numeric" maxlength="6" class="ui-input"></label>
        <label>排序 <input v-model="rank" inputmode="numeric" maxlength="6" class="ui-input"></label>
      </div>
      <p v-if="!terms" class="ui-status">请填写大写英文代码、名称、1500–3300 基点和 1–120 个月；门槛与排序均为非负整数。</p>
      <div class="ui-toolbar"><FinanceAction permission="A13.write" :path="`/ops/finance/levels/${editing.id}`"
          title="保存等级" :body="{terms}" :disabled="!terms" @done="refresh"
          :detail="name+' · '+rate+' 基点 · '+(life?'终身':months+' 个月')+'。适用中的期限只可延长，不回收。'"/>
        <button type="button" class="ui-btn" @click="editing=undefined">取消</button></div>
    </section>
    <section class="ui-panel">
      <h2>等级列表</h2>
      <p v-if="busy" role="status">加载中…</p><p v-else-if="error" role="alert" class="ui-error">{{error}}</p>
      <template v-else-if="data">
        <p v-if="!data.items.length" class="ui-empty">没有已配置等级。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>名称 / 代码</th><th>等级编号</th><th>门店数下限</th><th>提成</th><th>期限</th><th>排序</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="r in data.items" :key="r.levelId"><td>{{r.name}} / {{r.code}}</td><td>{{r.levelId}}</td>
            <td>{{r.minimum}}</td><td>{{(r.shareBps/100).toFixed(2)}}%</td><td>{{r.lifetime?'终身':r.months+'个月'}}</td>
            <td>{{r.rankOrder}}</td><td>{{r.enabled?'启用':'停用'}}</td>
            <td><div v-if="can('A13.write')" class="ui-toolbar">
              <button v-if="r.enabled" class="ui-btn" type="button" @click="edit(r)">编辑</button>
              <FinanceAction permission="A13.write" :path="`/ops/finance/levels/${r.levelId}`" :title="r.enabled?'停用':'启用'"
                :body="{terms:{task:r.enabled?'DISABLE':'ENABLE',revision:r.revision}}" :detail="r.name+' · 被推广员引用时不可停用。'" @done="refresh"/>
              <FinanceAction v-if="!r.enabled" permission="A13.write" :path="`/ops/finance/levels/${r.levelId}`" title="删除" danger
                :body="{terms:{task:'DELETE',revision:r.revision}}" :detail="'删除未引用等级 '+r.name+'。操作不可撤销。'" @done="refresh"/>
            </div></td>
          </tr></tbody>
        </table></div>
        <PageControls :page="page" :has-more="data.hasMore" :loading="busy" @change="go"/>
      </template>
    </section>
    <LegacyQueue kind="levels"/>
  </article>
</template>
