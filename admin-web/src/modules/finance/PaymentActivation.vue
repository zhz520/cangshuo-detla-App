<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {ref,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId} from '../../core/decimal.ts'
import {record,text} from '../../features/a4/contracts.ts'
import {useFinanceRead} from '../../features/a4/useFinance.ts'
import PageControls from '../../features/a4/PageControls.vue'
import FinanceAction from './FinanceAction.vue'

const props=defineProps<{clubId:string}>()
const emit=defineEmits<{refresh:[]}>()
const {api,can,session}=useAdmin()
const page=ref(1),notes=ref<Record<string,string>>({})
const states:Record<string,string>={
  REVIEWED_INACTIVE:'已核准，未激活',SANDBOX_ACTIVE:'已在沙箱激活',REJECTED:'已驳回',RETIRED:'沙箱版本已停用',
  PENDING:'待复核',EXPIRED:'已过期',STALE:'版本或经办资格失效'
}
function item(value:unknown){
  const r=record(value),state=text(r.state),digest=text(r.scopeDigest),receiver=text(r.maskedReceiver),app=text(r.maskedApp)
  const prefix=text(r.evidencePrefix)
  if(!Object.hasOwn(states,state)||!/^[0-9a-f]{64}$/.test(digest)||!/^\*{4}\d{4}$/.test(receiver)
    ||!/^wx…[0-9a-f]{4}$/.test(app)||!/^[0-9a-f]{12}$/.test(prefix))throw new TypeError()
  return {state,digest,receiver,app,prefix,expires:text(r.expiresAt),maker:adminId(r.makerId),version:adminId(r.version),
    reason:r.reason===null?'':text(r.reason)}
}
const {result,loading,error,load,clear}=useFinanceRead((index:number,signal)=>{
  const club=adminId(props.clubId)
  return api.get(`/ops/finance/payments/${club}`,{signal,query:{page:index},decode:x=>{
    const r=record(x)
    if(r.clubId!==club||r.page!==index||typeof r.hasMore!=='boolean'||typeof r.sandbox!=='boolean'
      ||!Array.isArray(r.items)||r.items.length>30)throw new TypeError()
    return {sandbox:r.sandbox,more:r.hasMore,items:r.items.map(item)}
  }})
})
function read(index:number){
  notes.value={};page.value=index
  if(!props.clubId||props.clubId==='1'||!can('A3.read')){clear();return}
  void load(index)
}
watch([()=>props.clubId,()=>session.value?.epoch],()=>read(1),{immediate:true,flush:'sync'})
function refresh(){read(1);emit('refresh')}
</script>

<template>
  <ArtCard as="section" v-if="clubId&&clubId!=='1'&&can('A3.read')" class="ui-panel">
    <div class="ui-toolbar"><h2>收款配置复核</h2><ArtButton class="ui-btn" native-type="button" :disabled="loading" @click="read(page)">刷新</ArtButton></div>
    <ArtLoading v-if="loading" />
    <p v-else-if="error" role="alert" class="ui-error">{{error}}</p>
    <template v-else-if="result">
      <p v-if="result.sandbox">仅限隔离沙箱。模拟激活须有对应商户的有效签名授权，无法用于生产收款。</p>
      <p v-else>真实激活已关闭。可提交版本并核准资料，核准不会更换收款账户或开启交易。正式激活还需要受信渠道接入与另行批准。</p>
      <p>资料核准为终态，修改请录入新版本。经办和复核须分别通过资金资格验证，互相代建、重置过账号的管理员不可互审。</p>
      <ElEmpty v-if="!result.items.length" class="ui-empty" :image-size="82"><template #description>暂无通过网页提交的收款版本。</template></ElEmpty>
      <div v-else class="ui-table-wrap">
        <ArtTable :data="result.items" :row-key="(r: any) => clubId+':'+r.version">
          <ElTableColumn label="版本 / 经办" min-width="138">
            <template #default="{ row: r }">V{{r.version}}<br>#{{r.maker}}</template>
          </ElTableColumn>
          <ElTableColumn label="商户 / 应用" min-width="138">
            <template #default="{ row: r }">{{r.receiver}}<br>{{r.app}}</template>
          </ElTableColumn>
          <ElTableColumn label="凭证摘要前缀" min-width="138">
            <template #default="{ row: r }">{{r.prefix}}</template>
          </ElTableColumn>
          <ElTableColumn label="结论 / 截止时间" min-width="165">
            <template #default="{ row: r }">{{states[r.state]}}<br>{{r.expires}}</template>
          </ElTableColumn>
          <ElTableColumn label="独立复核" min-width="250">
            <template #default="{ row: r }">
              <template v-if="r.state!=='PENDING'">{{r.reason||'请重新录入版本'}}</template>
              <template v-else-if="session?.actorId===r.maker">本人经办，须回避</template>
              <template v-else-if="!can('A3.approve')">仅可查看</template>
              <template v-else-if="!session?.financiallyAccredited">请先完成「资金资格」验证</template>
              <template v-else>
                          <label>复核意见 <ElInput v-model.trim="notes[r.version]" maxlength="240" class="art-field" placeholder="请勿填写密钥或账号" /></label>
                          <div class="ui-toolbar">
                            <FinanceAction v-for="action in (result.sandbox?['REVIEWED_INACTIVE','SANDBOX_ACTIVE','REJECTED']:['REVIEWED_INACTIVE','REJECTED'])"
                              :key="action" permission="A3.approve" :path="`/ops/finance/payments/${clubId}/${r.version}/review`"
                              :body="{terms:{action,scopeDigest:r.digest,reason:notes[r.version]}}" :disabled="(notes[r.version]?.length??0)<2"
                              :title="action==='REJECTED'?'驳回':action==='SANDBOX_ACTIVE'?'沙箱模拟激活':'仅核准资料'"
                              :danger="action!=='REVIEWED_INACTIVE'" @done="refresh"
                              :detail="`门店 #${clubId}，版本 V${r.version}，商户 ${r.receiver}。意见：${notes[r.version]}。`+
                                (action==='SANDBOX_ACTIVE'?'仅在隔离环境切换模拟收款。':action==='REJECTED'?'驳回本版，不会改动现行配置。':'仅登记核准，不激活收款。')"/>
                          </div>
                        </template>
            </template>
          </ElTableColumn>
        </ArtTable>
      </div>
      <PageControls :page="page" :has-more="result.more" :loading="loading" @change="read"/>
    </template>
  </ArtCard>
</template>
