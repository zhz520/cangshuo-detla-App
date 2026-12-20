<script setup lang="ts">
import ArtAction from '../../components/art/ArtAction.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { moneyText } from '../../core/decimal.ts'

interface ConvRow {
  clubId: string; clubName: string; officialDemo: boolean | number; conversationId: string
  subject: string; customerId: string; customerShortId: string; staffShortId: string
  channel: string; lastMessage: string; createdAt: string; status: string
}
interface MsgRow { messageId: string; senderId: string; senderShortId: string; body: string; productId?: string; orderId?: string; mediaId?: string; sentAt: string }
interface LockRow {
  lockId: string; clubId: string; clubName: string; csName: string; bossShortId: string
  lockSource: string; status: string; matchedOrders: number; matchedPayCents: string | number
  lockedAt: string; expireAt: string
}

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const tab = ref<'desk' | 'locks'>('desk')
const mode = ref<'ALL' | 'OFFICIAL_DEMO' | 'PRIVATE_CLUB'>('ALL')
const status = ref('')
const loading = ref(false)
const convs = shallowRef<ConvRow[]>([])
const active = shallowRef<ConvRow | null>(null)
const messages = shallowRef<MsgRow[]>([])

const locks = shallowRef<LockRow[]>([])
const lockPage = ref(1)
const lockTotal = ref(0)
const convPage = ref(1)
const convTotal = ref(0)
let ctrl: AbortController | undefined
let messageCtrl: AbortController | undefined

const search = ref('')
const chatQuery = ref('')
const reading = ref(false)
const readFailed = ref(false)
const chatList = ref<HTMLElement>()
const visibleConvs = computed(() => convs.value.filter(c =>
  match(search.value, c.clubName, c.customerShortId, c.staffShortId, c.conversationId, c.lastMessage)))
const visibleLocks = computed(() => locks.value.filter(l =>
  match(search.value, l.clubName, l.csName, l.bossShortId)))
const visibleMessages = computed(() => messages.value.filter(m =>
  match(chatQuery.value, m.senderShortId, m.body, m.orderId, m.productId)))
const clock = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', month: '2-digit',
  day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' })

function match(query: string, ...values: unknown[]) {
  return values.some(v => String(v ?? '').toLowerCase().includes(query.trim().toLowerCase()))
}
function clearChat() {
  messageCtrl?.abort()
  active.value = null; messages.value = []; reading.value = false; chatQuery.value = ''
}
async function loadConvs() {
  const prev = active.value
  clearChat()
  convs.value = []
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true
  try {
    if (!superAdmin.value || !can('A1.read')) return
    const res = await api.get('/ops/manage/cs/conversations', {
      query: { mode: mode.value, status: status.value, page: convPage.value, size: 20 },
      decode: v => v as { items: ConvRow[]; total: number | string },
      signal,
    })
    if (!signal.aborted) {
      convs.value = res.items.map(r => ({ ...r, clubId: String(r.clubId), conversationId: String(r.conversationId) }))
      convTotal.value = Number(res.total ?? res.items.length)
      if (prev) {
        const still = convs.value.find(c => c.clubId === prev.clubId && c.conversationId === prev.conversationId)
        if (still) void loadMessages(still)
      }
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function loadMessages(conv: ConvRow) {
  if (!superAdmin.value || !can('A1.read')) return
  messageCtrl?.abort()
  const signal = (messageCtrl = new AbortController()).signal
  active.value = conv; messages.value = []; chatQuery.value = ''
  reading.value = true; readFailed.value = false
  try {
    const res = await api.get('/ops/manage/cs/messages', {
      query: { clubId: conv.clubId, conversationId: conv.conversationId },
      decode: v => v as { items: MsgRow[] }, signal,
    })
    if (signal.aborted) return
    messages.value = res.items
    await nextTick()
    if (!signal.aborted && chatList.value) chatList.value.scrollTop = chatList.value.scrollHeight
  } catch (e) {
    if (!signal.aborted) { readFailed.value = true; ElMessage.error(readableError(e)) }
  } finally { if (!signal.aborted) reading.value = false }
}

async function loadLocks() {
  ctrl?.abort()
  const signal = (ctrl = new AbortController()).signal
  locks.value = []
  loading.value = true
  try {
    if (!superAdmin.value || !can('A1.read')) return
    const res = await api.get('/ops/manage/cs/locks', {
      signal, query: { page: lockPage.value, size: 20 },
      decode: v => v as { items: LockRow[]; total: number | string },
    })
    if (signal.aborted) return
    locks.value = res.items
    lockTotal.value = Number(res.total ?? res.items.length)
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

watch(() => session.value?.epoch, () => {
  clearChat(); search.value = ''; lockTotal.value = 0; convTotal.value = 0
  convs.value = []; locks.value = []; convPage.value = 1; lockPage.value = 1
  if (tab.value === 'desk') void loadConvs(); else void loadLocks()
}, { immediate: true })
watch(tab, v => {
  search.value = ''
  if (v === 'desk') void loadConvs()
  else { clearChat(); void loadLocks() }
})
onBeforeUnmount(() => { ctrl?.abort(); messageCtrl?.abort() })
</script>

<template>
  <div class="art-page">
    <el-alert v-if="!superAdmin || !can('A1.read')" type="info" :closable="false" title="客服记录仅供获准的平台超级管理员查看" />
    <el-tabs v-else v-model="tab" type="border-card">
      <el-tab-pane label="会话查阅" name="desk">
        <div class="cs-toolbar">
          <el-radio-group v-model="mode" size="small" @change="convPage = 1; loadConvs()">
            <el-radio-button value="ALL">全部会话</el-radio-button>
            <el-radio-button value="OFFICIAL_DEMO">官方体验站</el-radio-button>
            <el-radio-button value="PRIVATE_CLUB">私域俱乐部</el-radio-button>
          </el-radio-group>
          <el-select v-model="status" size="small" placeholder="全部状态" clearable style="width:120px" @change="convPage = 1; loadConvs()">
            <el-option label="进行中" value="OPEN" />
            <el-option label="已关闭" value="CLOSED" />
          </el-select>
          <el-input v-model="search" clearable placeholder="本页：俱乐部、短 ID、最近消息" class="cs-search" />
          <ArtButton size="small" :icon="Refresh" :loading="loading" @click="loadConvs()">刷新</ArtButton>
        </div>

        <div class="cs-split">
          <div class="cs-list" :aria-busy="loading">
            <ArtLoading v-if="loading" mask />
            <ArtAction type="button"
              v-for="c in visibleConvs"
              :key="c.clubId + ':' + c.conversationId"
              :aria-pressed="active === c"
              class="cs-item"
              :class="{ active: active === c }"
              @click="loadMessages(c)"
            >
              <div class="cs-item-top">
                <el-tag :type="Number(c.officialDemo) ? 'primary' : 'success'" size="small">
                  {{ Number(c.officialDemo) ? '官方' : '私域' }}
                </el-tag>
                <span class="cs-club">{{ c.clubName }}</span>
                <el-tag :type="c.status === 'OPEN' ? 'warning' : 'info'" size="small">{{ c.status === 'OPEN' ? '进行中' : '已关' }}</el-tag>
              </div>
              <div class="cs-item-mid">老板 {{ c.customerShortId || '-' }} · {{ c.channel === 'PRESALE' ? '售前' : '售后' }} · 客服 {{ c.staffShortId || '—' }}</div>
              <div class="cs-item-msg">{{ c.lastMessage || '暂无消息' }}</div>
            </ArtAction>
            <el-empty v-if="!visibleConvs.length && !loading" :description="search ? '本页没有匹配的会话' : '暂无会话'" :image-size="60" />
            <el-pagination
              v-if="convTotal > 20"
              v-model:current-page="convPage"
              :total="convTotal"
              :page-size="20"
              small
              layout="prev, pager, next"
              style="margin-top:8px"
              @current-change="loadConvs()"
            />
          </div>

          <div class="cs-chat">
            <template v-if="active">
              <div class="cs-chat-head">
                <div>
                  <strong>{{ active.clubName }}</strong>
                  <span class="cs-meta">会话 #{{ active.conversationId }} · 老板 {{ active.customerShortId }}</span>
                </div>
                <el-input v-model="chatQuery" class="cs-search" clearable placeholder="检索最近 100 条消息" />
              </div>
              <div ref="chatList" :aria-busy="reading" class="cs-msgs">
                <ArtLoading v-if="reading" mask />
                <el-empty v-if="!reading && !visibleMessages.length" :image-size="56" :description="readFailed ? '读取失败，请重新选择会话' : chatQuery ? '未匹配到消息' : '暂无消息'" />
                <div v-for="m in visibleMessages" :key="m.messageId" class="cs-msg" :class="{ mine: m.senderId !== active.customerId }">
                  <div class="cs-msg-meta">{{ m.senderShortId || m.senderId }} · {{ clock.format(new Date(m.sentAt)) }}</div>
                  <div class="cs-msg-body">{{ m.body }}<div v-if="m.orderId">订单 #{{ m.orderId }}</div><div v-if="m.productId">商品 #{{ m.productId }}</div><div v-if="m.mediaId">附件 #{{ m.mediaId }}</div></div>
                </div>
              </div>

            </template>
            <el-empty v-else description="选择会话查看记录" :image-size="72" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="5 小时锁客" name="locks">
        <div class="cs-toolbar">
          <el-input v-model="search" clearable class="cs-search" placeholder="本页：俱乐部、客服、老板短 ID" />
          <ArtButton size="small" :icon="Refresh" :loading="loading" @click="loadLocks()">刷新</ArtButton>
        </div>
        <ArtTable :loading="loading" :data="visibleLocks" empty-text="本页暂无锁客记录">
          <el-table-column prop="clubName" label="俱乐部" min-width="140" />
          <el-table-column prop="csName" label="客服" width="120" />
          <el-table-column prop="bossShortId" label="老板短 ID" width="110" />
          <el-table-column label="锁客状态" width="110" align="center">
            <template #default="{ row }">{{ row.status === 'ACTIVE' ? '已锁客' : row.status === 'EXPIRED' ? '已到期' : row.status }}</template>
          </el-table-column>
          <el-table-column prop="matchedOrders" label="成单数" width="80" align="center" />
          <el-table-column label="成单金额" width="120" align="right">
            <template #default="{ row }">{{ moneyText(row.matchedPayCents) }}</template>
          </el-table-column>
          <el-table-column label="锁客时间" width="152"><template #default="{ row }">{{ clock.format(new Date(row.lockedAt)) }}</template></el-table-column>
          <el-table-column label="到期时间" width="152"><template #default="{ row }">{{ clock.format(new Date(row.expireAt)) }}</template></el-table-column>
        </ArtTable>
        <div class="art-pager">
          <el-pagination v-model:current-page="lockPage" :total="lockTotal" :page-size="20" layout="total, prev, pager, next" @current-change="loadLocks()" />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.cs-toolbar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.cs-search { max-width: 242px; flex: 1 1 200px; }
.cs-split { display: grid; grid-template-columns: 320px minmax(0, 1fr); gap: 14px; min-height: 520px; }
.cs-list, .cs-msgs { position: relative; min-height: 140px; }
.cs-list { border: 1px solid var(--line); border-radius: 12px; padding: 8px; overflow-y: auto; max-height: 580px; }
.cs-item { width: 100%; text-align: left; font: inherit; display: block; color: inherit; background: transparent; border: none; padding: 12px; border-radius: 9px; border-bottom: 1px solid var(--line); cursor: pointer; }
.cs-item:hover { background: var(--surface-subtle); }
.cs-item.active { background: color-mix(in srgb, var(--accent) 11%, var(--surface)); }
.cs-item-top { display: flex; align-items: center; gap: 6px; }
.cs-club { flex: 1; font-size: 13px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cs-item-mid { font-size: 12px; color: var(--muted); margin-top: 4px; }
.cs-item-msg { font-size: 12px; color: var(--muted); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cs-chat { border: 1px solid var(--line); border-radius: 9px; display: flex; flex-direction: column; height: 580px; }
.cs-chat-head { padding: 10px 14px; border-bottom: 1px solid var(--line); display: flex; justify-content: space-between; gap: 8px; flex-wrap: wrap; align-items: center; }
.cs-meta { font-size: 12px; color: var(--muted); margin-left: 10px; }
.cs-msgs { flex: 1; overflow-y: auto; padding: 14px; display: flex; flex-direction: column; gap: 10px; background: var(--surface-subtle); }
.cs-msg { max-width: 72%; align-self: flex-start; }
.cs-msg.mine { align-self: flex-end; text-align: right; }
.cs-msg-meta { font-size: 11px; color: var(--muted); margin-bottom: 3px; }
.cs-msg-body { display: inline-block; padding: 8px 12px; border-radius: 6px; background: var(--surface); overflow-wrap: anywhere; white-space: pre-wrap; border: 1px solid var(--line); font-size: 13px; text-align: left; }
.cs-msg.mine .cs-msg-body { background: color-mix(in srgb, var(--accent) 11%, var(--surface)); border-color: color-mix(in srgb, var(--accent) 11%, var(--surface)); }
@media (max-width: 900px) { .cs-split { grid-template-columns: minmax(0, 1fr); } .cs-list { max-height: 280px; } .cs-chat { height: 480px; } }
</style>
