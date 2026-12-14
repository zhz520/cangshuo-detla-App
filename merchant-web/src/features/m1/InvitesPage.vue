<script setup lang="ts">
import { ref, watch } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { childPath, endpoints, inviteDraft, inviteRoute, invites, message, receipt } from './contracts.ts'
import { inviteSvgPath } from './inviteQr.ts'
import { useAction, useRead } from './useM1.ts'

type Invite = ReturnType<typeof invites>[number]
const { api, session, can } = useMerchant()
const state = useRead(signal => api.get(endpoints.invites, { decode: invites, signal }), () => can('catalog.read') && !session.value?.official)
const action = useAction()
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
      <div><h1>邀请码</h1><p>进店与招募分开管理。</p></div>
      <button v-if="can('catalog.write') && !session?.official" class="ui-btn ui-btn--primary" type="button" @click="edit('new')">新增邀请码</button>
    </header>
    <p v-if="session?.official" class="ui-empty">官方体验空间不发私域邀请码。</p>
    <template v-else>
      <p v-if="action.error.value" class="ui-error" role="alert">{{ action.error.value }}
        <button v-if="action.canRetry.value" type="button" class="ui-btn" @click="action.retry">重试刚才操作</button>
      </p>
      <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
      <form v-if="editing" class="ui-panel m1-form" @submit.prevent="submit">
        <h2>{{ editing === 'new' ? '新增邀请码' : '编辑邀请码' }}</h2>
        <div class="ui-grid">
          <label>邀请码 <input v-model="code" class="ui-input" required maxlength="32" :disabled="editing !== 'new' && editing.joined !== '0'"></label>
          <label>用途 <select v-model="target" class="ui-input" :disabled="editing !== 'new' && editing.joined !== '0'"><option value="CUSTOMER">顾客进店</option><option value="BOOSTER">达人招募</option></select></label>
          <label>渠道 <input v-model="channel" class="ui-input" required maxlength="64"></label>
          <label>人数上限（0 不限） <input v-model="maximum" class="ui-input" inputmode="numeric" required></label>
          <label>保存后有效天数（0 长期） <input v-model="validity" class="ui-input" inputmode="numeric" required></label>
          <label class="m1-check"><input v-model="active" type="checkbox">启用</label>
        </div>
        <p v-if="editing !== 'new' && editing.expiresAt">原到期时间：{{ editing.expiresAt }}；请重新指定本次保存后的有效期。</p>
        <p v-if="formError" class="ui-error" role="alert">{{ formError }}</p>
        <div class="ui-toolbar"><button class="ui-btn ui-btn--primary" :disabled="action.busy.value">保存</button>
          <button class="ui-btn" type="button" :disabled="action.busy.value" @click="editing = null">取消</button></div>
      </form>
      <div class="ui-panel">
        <header class="ui-toolbar"><h2>本店邀请码</h2><button type="button" class="ui-btn" :disabled="state.busy.value" @click="state.refresh">刷新</button></header>
        <p v-if="state.busy.value" class="ui-status" role="status">正在读取邀请码…</p>
        <p v-else-if="state.error.value" class="ui-error" role="alert">{{ state.error.value }}</p>
        <div v-else-if="state.value.value?.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>邀请码</th><th>用途 / 渠道</th><th>人数</th><th>到期</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="item in state.value.value" :key="item.codeId">
            <td>{{ item.code }}</td><td>{{ item.target === 'CUSTOMER' ? '顾客进店' : '达人招募' }} / {{ item.channel }}</td>
            <td>{{ item.joined }} / {{ item.maxUses === '0' ? '不限' : item.maxUses }}</td><td>{{ item.expiresAt ?? '长期' }}</td>
            <td>{{ !item.active ? '已停用' : item.usable ? '可用' : '已到期或已达上限' }}</td>
            <td class="ui-toolbar">
              <button v-if="item.usable" type="button" class="ui-btn" @click="choose(item)">查看邀请码</button>
              <button v-if="can('catalog.write')" type="button" class="ui-btn" :disabled="action.busy.value" @click="edit(item)">编辑</button>
              <button v-if="can('catalog.write') && item.active" type="button" class="ui-btn ui-btn--danger" :disabled="action.busy.value" @click="deactivate(item)">停用</button>
            </td>
          </tr></tbody>
        </table></div>
        <p v-else class="ui-empty">暂无邀请码。</p>
      </div>
      <article v-if="poster" class="ui-panel">
        <div class="ui-toolbar"><h2>{{ poster.target === 'CUSTOMER' ? '顾客进店码' : '达人招募码' }}</h2>
          <button class="ui-btn" type="button" @click="poster = null">关闭</button></div>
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
      </article>
    </template>
  </section>
</template>

<style scoped>
.m1-form label { display: grid; gap: .38rem; }
.m1-form .m1-check { align-content: end; display: flex; align-items: center; }
.m1-qr { width: min(240px,100%); height: auto; margin: .4rem 0; }
</style>
