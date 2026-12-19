<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { cents, formatCents } from '../../core/decimal.ts'

interface ConvRow {
  clubId: string; clubName: string; officialDemo: boolean | number; conversationId: string
  subject: string; customerId: string; customerShortId: string; staffShortId: string
  channel: string; lastMessage: string; createdAt: string; status: string
}
interface MsgRow { messageId: string; senderId: string; senderShortId: string; body: string; sentAt: string }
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
const replyText = ref('')
const sending = ref(false)

const locks = shallowRef<LockRow[]>([])
const lockPage = ref(1)
const lockTotal = ref(0)
const convPage = ref(1)
const convTotal = ref(0)
let ctrl: AbortController | undefined

async function loadConvs() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true
  try {
    if (!session.value || !can('A1.read')) return
    const res = await api.get('/ops/manage/cs/conversations', {
      query: { mode: mode.value, status: status.value, page: convPage.value, size: 20 },
      decode: v => v as { items: ConvRow[]; total: number | string },
      signal,
    })
    if (!signal.aborted) {
      convs.value = res.items.map(r => ({ ...r, clubId: String(r.clubId), conversationId: String(r.conversationId) }))
      convTotal.value = Number(res.total ?? res.items.length)
      if (active.value) {
        const still = convs.value.find(c => c.conversationId === active.value?.conversationId)
        if (still) { active.value = still; void loadMessages(still) }
      }
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function loadMessages(conv: ConvRow) {
  active.value = conv
  try {
    const res = await api.get('/ops/manage/cs/messages', {
      query: { clubId: conv.clubId, conversationId: conv.conversationId },
      decode: v => v as { items: MsgRow[] },
    })
    messages.value = res.items
  } catch (e) { ElMessage.error(readableError(e)) }
}

async function sendReply() {
  if (!superAdmin.value || !active.value || !replyText.value.trim() || sending.value) return
  sending.value = true
  try {
    await api.prepareWrite('POST', '/ops/manage/cs/reply', {
      body: { clubId: active.value.clubId, conversationId: active.value.conversationId, body: replyText.value.trim() },
      decode: v => v,
    }).run()
    replyText.value = ''
    await loadMessages(active.value)
    ElMessage.success('回复已发送')
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { sending.value = false }
}

async function closeConv() {
  if (!superAdmin.value || !active.value) return
  try {
    await ElMessageBox.confirm('确认关闭当前客服会话？', '关闭会话', { type: 'warning' })
    await api.prepareWrite('POST', '/ops/manage/cs/close', {
      body: { clubId: active.value.clubId, conversationId: active.value.conversationId },
      decode: v => v,
    }).run()
    ElMessage.success('会话已关闭')
    await loadConvs()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function loadLocks() {
  loading.value = true
  try {
    if (!session.value || !can('A1.read')) return
    const res = await api.get('/ops/manage/cs/locks', {
      query: { page: lockPage.value, size: 20 },
      decode: v => v as { items: LockRow[]; total: number | string },
    })
    locks.value = res.items
    lockTotal.value = Number(res.total ?? res.items.length)
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { loading.value = false }
}

watch(() => session.value?.epoch, () => {
  active.value = null; messages.value = []; convPage.value = 1; lockPage.value = 1
  if (tab.value === 'desk') void loadConvs(); else void loadLocks()
}, { immediate: true })
watch(tab, v => { if (v === 'desk') void loadConvs(); else void loadLocks() })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="eladmin-page">
    <el-tabs v-model="tab" type="border-card">
      <el-tab-pane label="客服会话工作台" name="desk">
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
          <el-button size="small" :icon="Refresh" :loading="loading" @click="loadConvs()">刷新</el-button>
        </div>

        <div class="cs-split">
          <div class="cs-list">
            <div
              v-for="c in convs"
              :key="c.conversationId"
              class="cs-item"
              :class="{ active: active?.conversationId === c.conversationId }"
              @click="loadMessages(c)"
            >
              <div class="cs-item-top">
                <el-tag :type="Number(c.officialDemo) ? 'primary' : 'success'" size="small">
                  {{ Number(c.officialDemo) ? '官方' : '私域' }}
                </el-tag>
                <span class="cs-club">{{ c.clubName }}</span>
                <el-tag :type="c.status === 'OPEN' ? 'warning' : 'info'" size="small">{{ c.status === 'OPEN' ? '进行中' : '已关' }}</el-tag>
              </div>
              <div class="cs-item-mid">老板 {{ c.customerShortId || '-' }} · {{ c.channel }}</div>
              <div class="cs-item-msg">{{ c.lastMessage || '暂无消息' }}</div>
            </div>
            <el-empty v-if="!convs.length && !loading" description="暂无会话" :image-size="60" />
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
                <el-button v-if="superAdmin && active.status === 'OPEN'" type="danger" plain size="small" @click="closeConv">关闭会话</el-button>
              </div>
              <div class="cs-msgs">
                <div v-for="m in messages" :key="m.messageId" class="cs-msg" :class="{ mine: m.senderId !== active.customerId }">
                  <div class="cs-msg-meta">{{ m.senderShortId || m.senderId }} · {{ m.sentAt.slice(5, 16).replace('T', ' ') }}</div>
                  <div class="cs-msg-body">{{ m.body }}</div>
                </div>
              </div>
              <div v-if="superAdmin && active.status === 'OPEN'" class="cs-reply">
                <el-input v-model="replyText" placeholder="输入回复内容，按 Enter 发送" @keyup.enter="sendReply" />
                <el-button type="primary" :loading="sending" @click="sendReply">发送</el-button>
              </div>
            </template>
            <el-empty v-else description="请选择左侧会话查看记录或回复" :image-size="72" />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="客服 5 小时锁客记录" name="locks">
        <div class="cs-toolbar">
          <el-button size="small" :icon="Refresh" :loading="loading" @click="loadLocks()">刷新</el-button>
        </div>
        <el-table v-loading="loading" :data="locks" border stripe>
          <el-table-column prop="clubName" label="俱乐部" min-width="140" />
          <el-table-column prop="csName" label="客服" width="120" />
          <el-table-column prop="bossShortId" label="老板短 ID" width="110" />
          <el-table-column prop="status" label="锁客状态" width="110" align="center" />
          <el-table-column prop="matchedOrders" label="成单数" width="80" align="center" />
          <el-table-column label="成单金额" width="120" align="right">
            <template #default="{ row }">¥{{ formatCents(cents(String(row.matchedPayCents || '0'))) }}</template>
          </el-table-column>
          <el-table-column prop="lockedAt" label="锁客时间" width="170" />
          <el-table-column prop="expireAt" label="到期时间" width="170" />
        </el-table>
        <div class="eladmin-pager">
          <el-pagination v-model:current-page="lockPage" :total="lockTotal" :page-size="20" layout="total, prev, pager, next" @current-change="loadLocks()" />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.cs-toolbar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.cs-split { display: grid; grid-template-columns: 320px minmax(0, 1fr); gap: 14px; min-height: 520px; }
.cs-list { border: 1px solid #ebeef5; border-radius: 4px; padding: 8px; overflow-y: auto; max-height: 580px; }
.cs-item { padding: 10px; border-radius: 4px; border-bottom: 1px solid #f2f4f7; cursor: pointer; }
.cs-item:hover { background: #f5f7fa; }
.cs-item.active { background: #ecf5ff; }
.cs-item-top { display: flex; align-items: center; gap: 6px; }
.cs-club { flex: 1; font-size: 13px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cs-item-mid { font-size: 12px; color: #606266; margin-top: 4px; }
.cs-item-msg { font-size: 12px; color: #909399; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cs-chat { border: 1px solid #ebeef5; border-radius: 4px; display: flex; flex-direction: column; height: 580px; }
.cs-chat-head { padding: 10px 14px; border-bottom: 1px solid #ebeef5; display: flex; justify-content: space-between; align-items: center; }
.cs-meta { font-size: 12px; color: #909399; margin-left: 10px; }
.cs-msgs { flex: 1; overflow-y: auto; padding: 14px; display: flex; flex-direction: column; gap: 10px; background: #fafbfc; }
.cs-msg { max-width: 72%; align-self: flex-start; }
.cs-msg.mine { align-self: flex-end; text-align: right; }
.cs-msg-meta { font-size: 11px; color: #909399; margin-bottom: 3px; }
.cs-msg-body { display: inline-block; padding: 8px 12px; border-radius: 6px; background: #fff; border: 1px solid #e4e7ed; font-size: 13px; text-align: left; }
.cs-msg.mine .cs-msg-body { background: #ecf5ff; border-color: #c6e2ff; }
.cs-reply { padding: 10px 14px; border-top: 1px solid #ebeef5; display: flex; gap: 8px; }
@media (max-width: 900px) { .cs-split { grid-template-columns: 1fr; } }
</style>
