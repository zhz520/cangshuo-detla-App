<script setup lang="ts">
import ArtDetails from '../../ui/art/ArtDetails.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElTag } from 'element-plus/es/components/tag/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtStatsCard from '../../ui/art/ArtStatsCard.vue'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed } from 'vue'
import { useMerchant } from '../../core/context.ts'
import { canInspectStore } from '../../core/storeSignals.ts'
import { allowed } from '../../core/routes.ts'
import { routes } from '../../app/registry.ts'
import AnalyticsPanel from './AnalyticsPanel.vue'
import UiIcon from '../../ui/UiIcon.vue'
import { formatCents } from '../../core/decimal.ts'
import { dashboard, endpoints, formatBps, paymentHealth, rebateBalance, receipt } from './contracts.ts'
import { useAction, useRead } from './useM1.ts'

const { api, session, can, navigate, refreshIdentity } = useMerchant()
const overview = useRead(signal => api.get(endpoints.dashboard, { decode: dashboard, signal }), () => can('orders.read') && !session.value?.official)
const rebate = useRead(signal => api.get(endpoints.finance, { decode: rebateBalance, signal }), () => can('finance.read') && !session.value?.official)
const mayReadPayment = computed(() => can('finance.read') && canInspectStore(session.value))
const shortcuts = computed(() => routes.filter(route =>
  allowed(route.access, session.value) && (['m1.reports','m1.invites','m1.dispatch','m1.store','m3.locks'].includes(route.id)
    || (!session.value?.official && ['m2.queue','m2.proxy','m4.players'].includes(route.id)))))
const payment = useRead(signal => api.get(endpoints.payment, { decode: paymentHealth, signal }), () => mayReadPayment.value)
const action = useAction()
const today = computed(() => overview.value.value?.days.at(-1))
const onDuty = computed(() => session.value?.status === 'ON_DUTY')
function toggleDuty() {
  if (!can('staff.duty')) return
  const status = onDuty.value ? 'OFF_DUTY' : 'ON_DUTY'
  action.run(() => api.prepareWrite('PUT', endpoints.duty, { decode: receipt, body: { status } }),
    async () => { await refreshIdentity(); await overview.refresh() })
}
</script>

<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head">
      <div><h1>经营概览</h1><p>{{ session?.clubName }}</p></div>
      <div class="ui-toolbar">
        <ArtButton v-if="can('orders.read') && !session?.official" class="ui-btn" :disabled="overview.busy.value" @click="overview.refresh">
          <UiIcon name="refresh"/>刷新概况
        </ArtButton>
        <ElTag disable-transitions class="ui-badge" :class="onDuty ? 'ui-badge--ok' : 'ui-badge--orange'">{{ session?.status === 'ON_DUTY' ? '在岗' : session?.status === 'OFF_DUTY' ? '下班' : '状态未确认' }}</ElTag>
        <ArtButton type="primary" v-if="can('staff.duty')" class="ui-btn ui-btn--primary" :disabled="action.busy.value" @click="toggleDuty" :loading="action.busy.value">{{ onDuty ? '下班' : '上班' }}</ArtButton>
      </div>
    </header>
    <ElAlert v-if="action.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ action.error.value }}
      <ArtButton v-if="action.canRetry.value" class="ui-btn" @click="action.retry">重试</ArtButton>
    </template></ElAlert>
    <p v-else-if="action.status.value" class="ui-status" role="status">{{ action.status.value }}</p>
    <ArtEmpty v-if="session?.official">官方体验空间的模拟单不计入门店实收。</ArtEmpty>
    <ArtEmpty v-else-if="!can('orders.read')">当前账号没有经营概览权限。</ArtEmpty>
    <AnalyticsPanel v-else/>
    <ArtLoading v-if="overview.busy.value && !overview.value.value"/>
    <ElAlert v-else-if="overview.error.value" class="ui-error" type="error" :closable="false"><template #title>{{ overview.error.value }}
      <ArtButton class="ui-btn" @click="overview.refresh">重试</ArtButton>
    </template></ElAlert>
    <template v-else-if="overview.value.value">
      <div class="ui-grid m1-metrics">
        <ArtStatsCard title="在岗员工" :count="overview.value.value.onDuty"/>
        <ArtStatsCard title="待审退款" :count="overview.value.value.pending" interactive show-arrow @click="navigate('m2.refunds')"/>
        <ArtStatsCard title="我的未关闭会话" :count="overview.value.value.chats" :interactive="can('cs.lock')" :show-arrow="can('cs.lock')"
          @click="can('cs.lock') && navigate('m3.conversations')"/>
      </div>
      <ArtDetails class="art-card ui-panel"><template #title>近 7 天订单台账 · 按订单付款时间</template>
        <p v-if="today" class="ui-muted">今日未全退订单 {{ today.paid }} 笔，扣除退款后 ¥{{ formatCents(today.netCents) }}。台账包含尚未匹配渠道回单的订单。</p>
        <div v-if="overview.value.value.days.length" class="ui-table-wrap">
          <ArtTable :data="overview.value.value.days" row-key="dayLabel" :columns="[
            { prop:'dayLabel', label:'日期', minWidth:125 },
            { prop:'paid', label:'有效支付单', minWidth:98 },
            { prop:'netCents', label:'净实收', minWidth:96, align:'right' },
          ]">
            <template #dayLabel="{ row:day }">{{ day.dayLabel }}</template>
            <template #paid="{ row:day }">{{ day.paid }}</template>
            <template #netCents="{ row:day }">¥{{ formatCents(day.netCents) }}</template>
          </ArtTable>
        </div>
        <ArtEmpty v-else>暂无记录。</ArtEmpty>
      </ArtDetails>
    </template>
    <article v-if="can('finance.read') && !session?.official" class="art-card ui-panel">
      <h2>分账与抵扣金</h2>
      <div class="ui-grid m1-metrics">
        <div><h3>可用抵扣金</h3>
          <span v-if="rebate.value.value">¥{{ formatCents(rebate.value.value.availableCents) }}</span>
          <ArtLoading v-else-if="rebate.busy.value" inline/>
          <span v-else>{{ rebate.error.value || '暂无记录' }}</span>
          <ArtButton v-if="rebate.error.value" class="ui-btn" @click="rebate.refresh">重试</ArtButton>
        </div>
        <div><h3>分账授权</h3>
          <span v-if="payment.value.value?.observedLocally">测试记录（非正式授权）· 上限 {{ formatBps(payment.value.value.maximumBps) }}</span>
          <ArtLoading v-else-if="payment.busy.value" inline/>
          <span v-else>当前不可核验</span>
        </div>
      </div>
    </article>
    <div v-if="shortcuts.length" class="art-card ui-panel">
      <h2>快捷入口</h2>
      <div class="ui-toolbar">
        <ArtButton v-for="route in shortcuts" :key="route.id" class="ui-btn" @click="navigate(route.id)">{{ route.title }}</ArtButton>
      </div>
    </div>
  </section>
</template>

<style scoped>
.m1-metrics { grid-template-columns: repeat(auto-fit,minmax(min(155px,100%),1fr)); }
</style>
