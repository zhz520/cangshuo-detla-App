<script setup lang="ts">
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
  if (!can('catalog.write') || session.value?.official || !item.active || !window.confirm('停用邀请码「' + item.code + '」？')) return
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
    <header class="ui-page-head">
      <div><h1>邀请码</h1></div>
      <button v-if="can('catalog.write') && !session?.official" class="ui-btn ui-btn--primary" type="button" @click="edit('new')">新增邀请码</button>
    </header>
    <p v-if="session?.official" class="ui-empty">官方体验空间不发私域邀请码。</p>
    <template v-else>
      <p v-if="action.error.value" class="ui-error" role="alert">{{ action.error.value }}
        <button v-if="action.canRetry.value" type="button" class="ui-btn" @click="action.retry">重试刚才操作</button>
      </p>
      <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
      <WorkDialog v-if="editing" :label="editing==='new'?'新增邀请码':'编辑邀请码'" :busy="action.busy.value" @cancel="editing=null">
      <form class="m1-form" @submit.prevent="submit">
        <div class="ui-grid">
          <label>邀请码 <input v-model="code" class="ui-input" required maxlength="32" :disabled="editing !== 'new' && editing.joined !== '0'"></label>
          <label>用途 <select v-model="target" class="ui-input" :disabled="editing !== 'new' && editing.joined !== '0'"><option value="CUSTOMER">顾客进店</option><option value="BOOSTER">达人招募</option></select></label>
          <label>渠道 <input v-model="channel" class="ui-input" required maxlength="64"></label>
          <label>人数上限（0 不限） <input v-model="maximum" class="ui-input" inputmode="numeric" required></label>
          <label>保存后有效天数（0 长期） <input v-model="validity" class="ui-input" inputmode="numeric" required></label>
          <label class="m1-check"><input v-model="active" type="checkbox">启用</label>
        </div>
        <p v-if="editing !== 'new' && editing.expiresAt">原到期时间：{{ editing.expiresAt }}；请重新指定本次保存后的有效期。</p>
        <p v-if="action.error.value" class="ui-error" role="alert">{{ action.error.value }}
          <button v-if="action.canRetry.value" type="button" class="ui-btn" @click="action.retry">重试刚才操作</button>
        </p>
        <p v-if="formError" class="ui-error" role="alert">{{ formError }}</p>
        <div class="ui-toolbar"><button class="ui-btn ui-btn--primary" :disabled="action.busy.value">保存</button>
          <button class="ui-btn" type="button" :disabled="action.busy.value" @click="editing = null">取消</button></div>
      </form>
      </WorkDialog>
      <p v-if="clipboard && !poster" class="ui-error" role="alert">{{ clipboard }}</p>
      <p v-if="incomplete && !state.busy.value" class="ui-caption">部分顾客码缺少转化数据，对应渠道暂不汇总。</p>
      <section v-if="channels.length && !state.busy.value" class="ui-panel">
        <h2>渠道转化</h2>
        <p class="ui-caption">顾客码 · 付费人数仅计当前在店且最近一次入店后成功付款的顾客</p>
        <div class="ui-table-wrap channel-table"><table class="ui-table">
          <thead><tr><th>渠道</th><th>顾客码</th><th>当前在店</th><th>已付费</th><th>付费转化率</th></tr></thead>
          <tbody><tr v-for="row in channels" :key="row.channel">
            <td><button type="button" class="ui-btn ui-btn--link" :aria-pressed="source===row.channel" @click="filterChannel(source===row.channel?'':row.channel)">{{ row.channel }}</button></td>
            <td>{{ row.codes }}</td><td>{{ row.current }}</td><td>{{ row.paid }}</td><td><div class="conversion"><progress v-if="row.ratio!==null" :value="row.ratio" max="10000" :aria-label="row.channel+'付费转化率'"></progress>
                <strong>{{ formatBps(row.ratio) }}</strong></div></td>
          </tr></tbody>
        </table></div>
      </section>
      <div class="ui-panel">
        <header class="ui-toolbar"><h2>本店邀请码</h2><button type="button" class="ui-btn" :disabled="state.busy.value" @click="state.refresh">刷新</button></header>
        <div class="ui-toolbar invite-filter">
          <input class="ui-input" v-model="search" type="search" placeholder="查找邀请码" aria-label="查找邀请码" maxlength="32" autocomplete="off">
          <select v-model="purpose" class="ui-input" aria-label="用途">
            <option value="">全部用途</option><option value="CUSTOMER">顾客进店</option><option value="BOOSTER">达人招募</option>
          </select>
          <select v-model="source" class="ui-input" aria-label="渠道"><option value="">全部渠道</option>
            <option v-for="name in channelList" :key="name" :value="name">{{ name }}</option>
          </select>
          <label><input v-model="usableOnly" type="checkbox">仅可用</label>
          <button class="ui-btn" type="button" @click="filterChannel()">重置</button>
        </div>
        <p v-if="state.value.value && !state.busy.value" class="ui-caption" role="status">匹配 {{ filtered.length }} / {{ codes.length }} 个邀请码</p>
        <p v-if="state.busy.value" class="ui-status" role="status">正在读取邀请码…</p>
        <p v-else-if="state.error.value" class="ui-error" role="alert">{{ state.error.value }}</p>
        <div v-else-if="filtered.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>邀请码</th><th>用途 / 渠道</th><th>已加入 / 上限</th><th v-if="showMetrics">在店 / 已付费 / 转化率</th><th>到期</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="item in filtered" :key="item.codeId">
            <td>{{ item.code }}</td><td>{{ item.target === 'CUSTOMER' ? '顾客进店' : '达人招募' }} / {{ item.channel }}</td>
            <td>{{ item.joined }} / {{ item.maxUses === '0' ? '不限' : item.maxUses }}</td>
            <td v-if="showMetrics"><template v-if="item.conversion">{{ item.conversion.current }} / {{ item.conversion.paid }} / {{ formatBps(item.conversion.ratio) }}</template><span v-else>—</span></td>
            <td>{{ item.expiresAt ?? '长期' }}</td>
            <td>{{ !item.active ? '已停用' : item.usable ? '可用' : '已到期或已达上限' }}</td>
            <td class="ui-toolbar">
              <button v-if="item.usable" type="button" class="ui-btn" @click="choose(item)">查看邀请码</button>
              <button v-if="can('catalog.write')" type="button" class="ui-btn" :disabled="action.busy.value" @click="edit(item)">编辑</button>
              <button v-if="can('catalog.write') && item.active" type="button" class="ui-btn ui-btn--danger" :disabled="action.busy.value" @click="deactivate(item)">停用</button>
            </td>
          </tr></tbody>
        </table></div>
        <p v-else class="ui-empty">{{ codes.length ? '没有符合筛选的记录' : '暂无邀请码' }}</p>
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
          <button type="button" class="ui-btn ui-btn--primary" @click="copy(poster.code)">复制邀请码</button>
          <button type="button" class="ui-btn" @click="copy(inviteRoute(poster.code, poster.target))">复制相对路径</button>
        </div>
        <p v-if="clipboard" class="ui-status" role="status">{{ clipboard }}</p>
      </WorkDialog>
    </template>
  </section>
</template>

<style scoped>
.channel-table { max-height:350px; }
.conversion { display:flex; gap:10px; align-items:center; }
.conversion progress { width:84px; height:8px; accent-color:var(--ui-accent); }
.invite-filter { margin: 12px 0; }
.m1-form { display:grid; gap:16px; }
.m1-form label { display: grid; gap: .38rem; }
.m1-form .m1-check { align-content: end; display: flex; align-items: center; }
.m1-qr { display:block; margin-inline:auto; width: min(240px,100%); height:auto; margin-block:.4rem; }
</style>
