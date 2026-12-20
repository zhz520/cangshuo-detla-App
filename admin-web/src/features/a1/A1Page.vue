<!-- Art Design Pro · cards/art-data-list-card · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import ArtAction from '../../components/art/ArtAction.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import { Refresh } from '@element-plus/icons-vue'
import ArtStatsCard from '../../components/art/ArtStatsCard.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useAdmin } from '../../core/context'
import { formatCents } from '../../core/decimal'
import { hint, maintenanceDraft, overview, type Action } from './lifecycle'
import AnalyticsPanel from './AnalyticsPanel.vue'
import ConfirmAction from './ConfirmAction.vue'

const { session, can, navigate, api } = useAdmin()
const board = shallowRef<ReturnType<typeof overview>>(), action = shallowRef<Action>()
const panel = ref<InstanceType<typeof AnalyticsPanel>>()
const form = reactive({ enabled: false, message: '', recoveryAt: '' })
const busy = ref(false), error = ref('')
let ctrl: AbortController | undefined

function dashboardTime(asOf: string) {
  // UTC_TIMESTAMP(3) may arrive without an offset. Never interpret it as browser-local time.
  const utc = /(?:Z|[+-]\d{2}:\d{2})$/.test(asOf) ? asOf : asOf + 'Z'
  return new Date(utc).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai', hour12: false })
}

const todo = computed(() => {
  const b = board.value
  return b ? String(BigInt(b.intake) + BigInt(b.referrals) + BigInt(b.runoff)) : '—'
})

const cards = computed(() => {
  const b = board.value
  return b ? [
    { name: '私域俱乐部', amount: b.clubs, note: '营业中 ' + b.activeClubs + ' 家', route: 'a3.clubs' as const },
    { name: '平台用户', amount: b.users, note: '在线会话 ' + b.sessions, route: 'a1.users' as const },
    { name: '私域订单', amount: b.orders, note: '不含模拟单', route: 'a1.orders' as const },
    { name: '累计实付 GMV', amount: '¥' + formatCents(b.gmv), note: '支付成功口径', route: 'a5.ledger' as const },
    ...(can('A5.read') ? [
      { name: '分账净收入', amount: '¥' + formatCents(b.cash), note: '已扣除退佣', route: 'a5.ledger' as const },
      { name: '抵扣金核销', amount: '¥' + formatCents(b.rebates), note: '已扣除退回', route: 'a5.ledger' as const },
    ] : []),
  ] : []
})

const todos = computed(() => {
  const b = board.value
  return b ? [
    { label: '入驻审核', count: b.intake, can: can('A2.read'), route: 'a2.intakes' as const },
    { label: '收款变更', count: b.referrals, can: can('A3.read'), route: 'a3.referrals' as const },
    { label: '关店清偿', count: b.runoff, can: can('A3.read'), route: 'a3.closures' as const },
  ] : []
})

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal; busy.value = true; error.value = ''; board.value = undefined; action.value = undefined
  try {
    if (!session.value || !can('A1.read')) return
    const data = await api.get('/ops/lifecycle/dashboard', { decode: overview, signal })
    if (!signal.aborted) { board.value = data; Object.assign(form, data.current) }
  } catch (e) { if (!signal.aborted) error.value = hint(e) }
  finally { if (!signal.aborted) busy.value = false }
}

watch(() => session.value?.epoch, () => { void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())

function confirm() {
  if (!board.value || !can('A1.write')) return
  try {
    const data = maintenanceDraft({ ...form, recoveryAt: form.enabled ? form.recoveryAt : '' })
    action.value = {
      path: '/ops/lifecycle/maintenance', expect: 'PUBLISHED',
      title: data.enabled ? '开启系统维护' : '恢复正常服务',
      description: (data.enabled ? '将暂停新订单等写入，查单仍可用。' : '维护限制将立即解除。') + '\n公告：' + data.message,
      body: { ...data, revision: board.value.revision }
    }
  } catch (e) { ElMessage.error(hint(e)) }
}

function saved() {
  ElMessage.success('维护设置已发布')
  void load()
}
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <div class="db-head-left">
        <h1>经营大盘</h1>
      </div>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" @click="navigate('a1.orders')">订单总览</ArtButton>
        <ArtButton class="ui-btn" @click="navigate('a1.users')">用户管理</ArtButton>
        <ArtButton class="ui-btn" @click="navigate('a3.products')">商家商品</ArtButton>
        <ArtButton v-if="session?.roles.includes('SUPER_ADMIN')" class="ui-btn" @click="navigate('a1.cs-desk')">客服工作台</ArtButton>
        <ArtButton v-if="can('A10.read')" class="ui-btn" @click="navigate('a10.settings')">App 设置</ArtButton>
        <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="busy" @click="load(); panel?.reload()">
          <ElIcon><Refresh /></ElIcon>
          <span>刷新</span>
        </ArtButton>
      </div>
    </header>

    <AnalyticsPanel ref="panel" />
    <ArtLoading v-if="busy" />
    <p v-if="error" class="ui-error" role="alert">{{ error }} <ArtButton type="primary" link class="ui-btn ui-btn--link" @click="load">重新加载总览</ArtButton></p>

    <template v-if="board">
      <div class="ui-page-head">
        <h2>平台总览</h2>
        <span class="db-time">更新于 {{ dashboardTime(board.asOf) }}</span>
      </div>
      <div class="db-kpi-grid" :class="{ limited: !can('A5.read') }">
        <ArtStatsCard v-for="card in cards" :key="card.name"
          :disabled="(card.route === 'a3.clubs' && !can('A3.read')) || (card.route === 'a5.ledger' && !can('A5.read'))"
          :title="card.name" :count="card.amount" :description="card.note" show-arrow @click="navigate(card.route)" />
      </div>

      <div class="db-split">
        <ArtCard as="section" class="ui-panel">
          <div class="db-sec-head">
            <h2>待办审批</h2>
            <ElTag disable-transitions class="ui-badge" :class="todo !== '0' ? 'ui-badge--orange' : ''">{{ todo }} 项</ElTag>
          </div>
          <ElScrollbar class="db-todo-list" max-height="280px">
            <ArtAction v-for="item in todos" :key="item.label" class="db-todo-row" :disabled="!item.can" @click="navigate(item.route)">
              <span>{{ item.label }}</span>
              <span class="db-todo-right">
                <strong class="db-todo-cnt" :class="{ 'has-work': item.count !== '0' }">{{ item.count }}</strong>
                <span class="db-arrow" aria-hidden="true">›</span>
              </span>
            </ArtAction>
          </ElScrollbar>
          <div class="db-sys-meta">
            <span>未关闭会话 <strong>{{ board.chats }}</strong></span>
            <span>推送通道 <strong :class="board.push === 'CONFIGURED' ? 'text-ok' : ''">{{ board.push === 'CONFIGURED' ? '已配置' : '未配置' }}</strong></span>
          </div>
        </ArtCard>

        <ArtCard as="section" class="ui-panel">
          <div class="db-sec-head">
            <h2>系统维护</h2>
            <ElTag disable-transitions class="ui-badge" :class="board.current.enabled ? 'ui-badge--warn' : 'ui-badge--ok'">
              <i class="ui-dot" :class="board.current.enabled ? 'ui-dot--warn' : ''" aria-hidden="true"></i>
              {{ board.current.enabled ? '维护中' : '正常服务' }}
            </ElTag>
          </div>
          <ArtForm v-if="can('A1.write')" class="db-form" @submit.prevent="confirm">
            <ElSwitch v-model="form.enabled" active-text="开启维护模式" />
            <label class="db-field"><span>维护公告</span><ElInput type="textarea" v-model="form.message" class="art-field" maxlength="160" required /></label>
            <label v-if="form.enabled" class="db-field"><span>预计恢复（UTC，可选）</span><ElInput v-model="form.recoveryAt" class="art-field" placeholder="如 2026-12-20T04:00:00Z" /></label>
            <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary">发布维护设置</ArtButton>
          </ArtForm>
          <p v-else class="db-readonly">{{ board.current.message }} {{ board.current.recoveryAt }}</p>
        </ArtCard>
      </div>
    </template>

    <ConfirmAction v-if="action" v-bind="action" @cancel="action = undefined" @saved="saved" />
  </section>
</template>

<style scoped>
.db-head-left{display:flex;align-items:baseline;gap:12px;flex-wrap:wrap}
.db-time{font-size:12.5px;color:var(--ui-muted);font-variant-numeric:tabular-nums}
.db-kpi-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:var(--gap)}
.db-todo-row:disabled .db-arrow{visibility:hidden}
@media(min-width:1025px){.db-kpi-grid.limited{grid-template-columns:repeat(4,minmax(0,1fr))}}
.db-split{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr);gap:var(--gap);align-items:start}
.db-sec-head{display:flex;align-items:center;justify-content:space-between;margin-bottom:14px}
.db-sec-head h2{margin:0}
.db-todo-list{display:grid;gap:8px}
.db-todo-row{width:100%;margin-bottom:6px;display:flex;align-items:center;justify-content:space-between;padding:12px 14px;border-radius:10px;border:1px solid var(--ui-line);background:var(--ui-surface-subtle);color:var(--ui-text);font-size:13.5px;font-weight:500}
.db-todo-row:not(:disabled):hover{border-color:var(--ui-accent);background:var(--ui-bg);color:var(--ui-accent)}
.db-todo-right{display:inline-flex;align-items:center;gap:8px}
.db-todo-cnt{font-variant-numeric:tabular-nums;color:var(--ui-muted);font-size:14px}
.db-todo-cnt.has-work{color:var(--ui-accent)}
.db-arrow{font-size:16px;color:var(--ui-muted)}
.db-sys-meta{display:flex;gap:20px;flex-wrap:wrap;margin-top:16px;padding-top:14px;border-top:1px solid var(--ui-line);font-size:13px;color:var(--ui-muted)}
.db-sys-meta strong{color:var(--ui-text);margin-left:4px}
.db-sys-meta .text-ok{color:var(--ui-success)}
.db-form{display:grid;grid-template-columns:minmax(0,1fr);gap:12px}
.db-field{display:grid;gap:6px;font-size:13px;color:var(--ui-text-secondary)}
.db-field .art-field{width:100%}
.db-form button{justify-self:start}
.db-readonly{font-size:13.5px;color:var(--ui-text-secondary)}
@media(max-width:1024px){.db-kpi-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.db-split{grid-template-columns:1fr}}
@media(max-width:560px){.db-kpi-grid{grid-template-columns:1fr}}
</style>
