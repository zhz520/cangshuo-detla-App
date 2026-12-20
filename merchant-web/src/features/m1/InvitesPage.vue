<script setup lang="ts">
import ArtConfirmButton from '../../ui/art/ArtConfirmButton.vue'
import { ElProgress } from 'element-plus/es/components/progress/index'
import 'element-plus/es/components/progress/style/css.mjs'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { channelTotals, formatBps, childPath, endpoints, inviteDraft, inviteRoute, invites, message, receipt } from './contracts.ts'
import WorkDialog from '../../ui/WorkDialog.vue'
import { inviteSvgPath } from './inviteQr.ts'
import { useAction, useRead } from './useM1.ts'

type Invite = ReturnType<typeof invites>[number]
const { api, session, can } = useMerchant()
const state = useRead(signal => api.get(endpoints.invites, { decode: invites, signal }), () => can('catalog.read') && !session.value?.official)
const action = useAction()
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const search = ref(''), purpose = ref(''), source = ref(''), usableOnly = ref(false)
const codes = computed(() => state.value.value ?? [])
const canMeasure = computed(() => !session.value?.official && can('orders.read') && can('catalog.read'))
const channels = computed(() => canMeasure.value ? channelTotals(codes.value) : [])
const filtered = computed(() => codes.value.filter(item =>
  (!purpose.value || item.target === purpose.value) && (!source.value || item.channel === source.value) &&
  (!usableOnly.value || item.usable) && item.code.toUpperCase().includes(search.value.trim().toUpperCase())))
const incomplete = computed(() => canMeasure.value && codes.value.some(c => c.target==='CUSTOMER' && !c.conversion))
const channelList = computed(() => [...new Set(codes.value.map(item => item.channel))])
const showMetrics = computed(() => canMeasure.value && filtered.value.some(item => item.conversion))
function filterChannel(channel = '') {
  search.value = ''; purpose.value = channel ? 'CUSTOMER' : ''; source.value = channel; usableOnly.value = false
}
const editing = ref<Invite | 'new' | null>(null), poster = ref<Invite | null>(null)
const code = ref(''), target = ref<'CUSTOMER' | 'BOOSTER'>('CUSTOMER'), channel = ref('')
const maximum = ref('0'), validity = ref('0'), active = ref(true)
const clipboard = ref(''), posterPath = ref('')
const formError = ref('')
watch(() => session.value?.epoch, () => {
  editing.value = null; poster.value = null; clipboard.value = ''; posterPath.value = ''; formError.value = ''
}, { flush: 'sync' })
function edit(item: Invite | 'new') {
  if (!can('catalog.write') || session.value?.official) return
  if (action.busy.value) return
  editing.value = item
  code.value = item === 'new' ? '' : item.code
  target.value = item === 'new' ? 'CUSTOMER' : item.target
  channel.value = item === 'new' ? '' : item.channel
  maximum.value = item === 'new' ? '0' : item.maxUses
  validity.value = item === 'new' || item.expiresAt === null ? '0' : ''
  active.value = item === 'new' || item.active
  formError.value = ''
}
function submit() {
  if (!editing.value || !can('catalog.write') || session.value?.official) return
  const existing = editing.value === 'new' ? null : editing.value
  try {
    const body = inviteDraft(code.value, target.value, channel.value, maximum.value, validity.value, active.value)
    formError.value = ''
    action.run(() => api.prepareWrite(existing ? 'PUT' : 'POST',
      existing ? childPath(endpoints.invites, existing.codeId) : endpoints.invites, { decode: receipt, body }),
      async () => { editing.value = null; poster.value = null; await state.refresh() })
  } catch (problem) { formError.value = message(problem) }
}
function deactivate(item: Invite) {
  if (!can('catalog.write') || session.value?.official || !item.active) return
  action.run(() => api.prepareWrite('DELETE', childPath(endpoints.invites, item.codeId), { decode: receipt }),
    async () => { poster.value = null; await state.refresh() })
}
function choose(item: Invite) {
  clipboard.value = ''
  try { posterPath.value = item.target === 'CUSTOMER' ? inviteSvgPath(item.code) : ''; poster.value = item }
  catch (problem) { poster.value = null; clipboard.value = message(problem) }
}
async function copy(value: string) {
  try { await navigator.clipboard.writeText(value); clipboard.value = '已复制。' }
  catch { clipboard.value = '无法访问剪贴板，请选中上方文字手动复制。' }
}
</script>

<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head">
      <div><h1>邀请码</h1></div>
      <ArtButton type="primary" v-if="can('catalog.write') && !session?.official" class="ui-btn ui-btn--primary" @click="edit('new')">新增邀请码</ArtButton>
    </header>
    <ArtEmpty v-if="session?.official">官方体验空间不发私域邀请码。</ArtEmpty>
    <template v-else>
      <ElAlert v-if="action.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ action.error.value }}
        <ArtButton v-if="action.canRetry.value" class="ui-btn" @click="action.retry">重试</ArtButton>
      </template></ElAlert>
      <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
      <WorkDialog v-if="editing" :label="editing==='new'?'新增邀请码':'编辑邀请码'" :busy="action.busy.value" @cancel="editing=null">
      <ArtForm class="m1-form" @submit.prevent="submit">
        <div class="ui-grid">
          <label>邀请码 <ElInput v-model="code" class="art-input" required maxlength="32" :disabled="editing !== 'new' && editing.joined !== '0'"/></label>
          <label>用途 <ElSelect v-model="target" class="art-select" :disabled="editing !== 'new' && editing.joined !== '0'" :empty-values="[null,undefined]"><ElOption value="CUSTOMER" label="顾客进店"/><ElOption value="BOOSTER" label="达人招募"/></ElSelect></label>
          <label>渠道 <ElInput v-model="channel" class="art-input" required maxlength="64"/></label>
          <label>人数上限（0 不限） <ElInput v-model="maximum" class="art-input" inputmode="numeric" required/></label>
          <label>保存后有效天数（0 长期） <ElInput v-model="validity" class="art-input" inputmode="numeric" required/></label>
          <ElCheckbox class="m1-check" v-model="active">启用</ElCheckbox>
        </div>
        <p v-if="editing !== 'new' && editing.expiresAt">原到期时间：{{ editing.expiresAt }}；请重新指定本次保存后的有效期。</p>
        <ElAlert v-if="action.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ action.error.value }}
          <ArtButton v-if="action.canRetry.value" class="ui-btn" @click="action.retry">重试</ArtButton>
        </template></ElAlert>
        <ElAlert v-if="formError" class="ui-error" type="error" :closable="false"><template #title>{{ formError }}</template></ElAlert>
        <div class="ui-toolbar"><ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="action.busy.value" :loading="action.busy.value">保存</ArtButton>
          <ArtButton class="ui-btn" :disabled="action.busy.value" @click="editing = null">取消</ArtButton></div>
      </ArtForm>
      </WorkDialog>
      <ElAlert v-if="clipboard && !poster" class="ui-error" type="error" :closable="false"><template #title>{{ clipboard }}</template></ElAlert>
      <p v-if="incomplete && !state.busy.value" class="ui-caption">部分顾客码缺少转化数据，对应渠道暂不汇总。</p>
      <section v-if="channels.length && !state.busy.value" class="art-card ui-panel">
        <h2>渠道转化</h2>
        <p class="ui-caption">顾客码 · 付费人数仅计当前在店且最近一次入店后成功付款的顾客</p>
        <div class="ui-table-wrap channel-table"><ArtTable :data="channels" row-key="channel" :columns="[
            { prop:'channel', label:'渠道', minWidth:96 },
            { prop:'codes', label:'顾客码', minWidth:96 },
            { prop:'current', label:'当前在店', minWidth:96 },
            { prop:'paid', label:'已付费', minWidth:96 },
            { prop:'ratio', label:'付费转化率', minWidth:175 },
          ]">
            <template #channel="{ row:row }"><ArtButton type="primary" link class="ui-btn ui-btn--link" :aria-pressed="source===row.channel" @click="filterChannel(source===row.channel?'':row.channel)">{{ row.channel }}</ArtButton></template>
            <template #codes="{ row:row }">{{ row.codes }}</template>
            <template #current="{ row:row }">{{ row.current }}</template>
            <template #paid="{ row:row }">{{ row.paid }}</template>
            <template #ratio="{ row:row }">
              <div class="conversion"><ElProgress v-if="row.ratio!==null" :percentage="row.ratio / 100" :show-text="false"
                :aria-label="row.channel+'付费转化率'" :aria-valuetext="formatBps(row.ratio)"/>
              <strong>{{ formatBps(row.ratio) }}</strong></div>
            </template>
          </ArtTable></div>
      </section>
      <div class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="本店邀请码"
          :loading="state.busy.value"
          @refresh="state.refresh"
        />
        <div class="ui-toolbar invite-filter">
          <ElInput class="art-input" v-model="search" type="search" clearable placeholder="查找邀请码" aria-label="查找邀请码" maxlength="32" autocomplete="off"/>
          <ElSelect v-model="purpose" class="art-select" aria-label="用途" :empty-values="[null,undefined]">
            <ElOption value="" label="全部用途"/><ElOption value="CUSTOMER" label="顾客进店"/><ElOption value="BOOSTER" label="达人招募"/>
          </ElSelect>
          <ElSelect v-model="source" class="art-select" aria-label="渠道" :empty-values="[null,undefined]"><ElOption value="" label="全部渠道"/>
            <ElOption v-for="name in channelList" :key="name" :value="name" :label="name"/>
          </ElSelect>
          <ElCheckbox v-model="usableOnly">仅可用</ElCheckbox>
          <ArtButton class="ui-btn" @click="filterChannel()">重置</ArtButton>
        </div>
        <p v-if="state.value.value && !state.busy.value" class="ui-caption" role="status">匹配 {{ filtered.length }} / {{ codes.length }} 个邀请码</p>
        <ArtLoading v-if="state.busy.value"/>
        <ElAlert v-else-if="state.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ state.error.value }}</template></ElAlert>
        <div v-else-if="filtered.length" class="ui-table-wrap"><ArtTable :data="filtered" row-key="codeId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'code', label:'邀请码', minWidth:96 },
            { prop:'target', label:'用途 / 渠道', minWidth:126 },
            { prop:'joined', label:'已加入 / 上限', minWidth:140 },
            ...(showMetrics ? [{ prop:'conversion', label:'在店 / 已付费 / 转化率', minWidth:224 }] : []),
            { prop:'expiresAt', label:'到期', minWidth:164 },
            { prop:'active', label:'状态', minWidth:96 },
            { prop:'actions', label:'操作', minWidth:275 },
          ]">
            <template #code="{ row:item }">{{ item.code }}</template>
            <template #target="{ row:item }">{{ item.target === 'CUSTOMER' ? '顾客进店' : '达人招募' }} / {{ item.channel }}</template>
            <template #joined="{ row:item }">{{ item.joined }} / {{ item.maxUses === '0' ? '不限' : item.maxUses }}</template>
            <template #conversion="{ row:item }"><template v-if="item.conversion">{{ item.conversion.current }} / {{ item.conversion.paid }} / {{ formatBps(item.conversion.ratio) }}</template><span v-else>—</span></template>
            <template #expiresAt="{ row:item }">{{ item.expiresAt ?? '长期' }}</template>
            <template #active="{ row:item }">{{ !item.active ? '已停用' : item.usable ? '可用' : '已到期或已达上限' }}</template>
            <template #actions="{ row:item }">
              <div class="ui-toolbar"><ArtButton v-if="item.usable" class="ui-btn" @click="choose(item)">查看邀请码</ArtButton>
              <ArtButton v-if="can('catalog.write')" class="ui-btn" :disabled="action.busy.value" @click="edit(item)">编辑</ArtButton>
              <ArtConfirmButton v-if="can('catalog.write') && item.active" :key="item.codeId" label="停用"
                :question="'停用邀请码「'+item.code+'」？'" :disabled="action.busy.value" @confirm="deactivate(item)"/></div>
            </template>
          </ArtTable></div>
        <ArtEmpty v-else>{{ codes.length ? '没有符合筛选的记录' : '暂无邀请码' }}</ArtEmpty>
      </div>
      <WorkDialog v-if="poster" :label="poster.target === 'CUSTOMER' ? '顾客进店码' : '达人招募码'" @cancel="poster=null;clipboard=''">
        <svg v-if="posterPath" class="m1-qr" viewBox="0 0 41 41" role="img" aria-label="顾客进店二维码" shape-rendering="crispEdges">
          <rect width="41" height="41" fill="#fff"/><path :d="posterPath" fill="#000"/>
        </svg>
        <p>邀请码：<code>{{ poster.code }}</code></p>
        <p>相对路径：<code>{{ inviteRoute(poster.code, poster.target) }}</code></p>
        <p v-if="poster.target === 'CUSTOMER'">用 Android App 的进店扫描打开。当前没有可验证的 H5 分享地址。</p>
        <p v-else>当前没有可验证的 H5 招募地址。不要使用顾客扫码入口处理此码。</p>
        <div class="ui-toolbar">
          <ArtButton type="primary" class="ui-btn ui-btn--primary" @click="copy(poster.code)">复制邀请码</ArtButton>
          <ArtButton class="ui-btn" @click="copy(inviteRoute(poster.code, poster.target))">复制相对路径</ArtButton>
        </div>
        <p v-if="clipboard" class="ui-status" role="status">{{ clipboard }}</p>
      </WorkDialog>
    </template>
  </section>
</template>

<style scoped>
.channel-table { max-height:350px; }
.conversion { display:flex; gap:10px; align-items:center; }
.conversion .el-progress { flex:1; min-width:56px; }
.invite-filter { margin: 12px 0; }
.m1-form { display:grid; gap:16px; }
.m1-form label { display: grid; gap: .38rem; }
.m1-form .m1-check { align-content: end; display: flex; align-items: center; }
.m1-qr { display:block; margin-inline:auto; width: min(240px,100%); height:auto; margin-block:.4rem; }
</style>
