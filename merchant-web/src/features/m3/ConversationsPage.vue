<script setup lang="ts">
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtFilePicker from '../../ui/art/ArtFilePicker.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox } from 'element-plus/es/components/checkbox/index'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { merchantId } from '../../core/decimal'
import { chatImageRoute, compareCursor, mergeMessages, scopeLatch, transferBody, type ChatMessage } from './chat-core'
import { authorityLost, closed, context, conversations, messages, read, sent, transferred, transferTargets, unresolved, uploaded, usefulError } from './data'
import { startSignals, type SignalState } from './realtime'
import LockForm from './LockForm.vue'

const { api, session, can, navigate, openChat, refreshIdentity, leaseBlob, releaseBlob } = useMerchant()
type ID = ReturnType<typeof merchantId>
type Room = { id: ID; life: AbortController; syncing: boolean; again: boolean; initialized: boolean }
type Action = { run(signal: AbortSignal): Promise<unknown>; kind: 'send' | 'close' | 'transfer' }
const queue = ref<ReturnType<typeof conversations>>([])
const listVisible = ref(false)
const queueLoading = ref(false)
const queueError = ref('')
const mode = ref<'ALL' | 'PRESALE' | 'AFTERSALE'>('ALL')
const searchName=ref(''),unreadOnly=ref(false)
const visibleQueue = computed(() => queue.value.filter(item =>
  (mode.value === 'ALL' || item.channel === mode.value) &&
  (!unreadOnly.value || item.unread!=='0') && item.name.toLowerCase().includes(searchName.value.trim().toLowerCase())))
const currentId = ref<ID | null>(null)
const current = computed(() => queue.value.find(item => item.id === currentId.value))
const signalState = ref<SignalState>('connecting')
const roomSignal = ref<SignalState>('connecting')
const roomError = ref('')
const loading = ref(false)
const validated = ref(false)
const history = ref<ChatMessage[]>([])
const more = ref(true)
const historyBusy = ref(false)
const scrollbox = ref<HTMLElement | null>(null)
const showContext = ref(false)
const buyer = ref<ReturnType<typeof context> | null>(null)
const buyerError = ref('')
const draft = ref('')
const attachment = ref<File | null>(null)
const mutation = ref(false)
const retryAvailable = ref(false)
const marking = ref(false)
const askClose = ref(false)
const showTransfer = ref(false)
const transferBusy = ref(false)
const staffOptions = ref<ReturnType<typeof transferTargets>>([])
const selectedStaff = ref('')
let candidateEpoch = 0
const images = ref<Record<string, string>>({})
const imageError = ref('')
const imageBusy = new Set<string>()
let scope: AbortController | undefined
let queueAgain = false
let room: Room | undefined
let action: Action | undefined
let acknowledged = '0'
let contextEpoch = 0
const imageScope = scopeLatch()

const onDuty = computed(() => !!session.value && session.value.status === 'ON_DUTY' && can('cs.lock'))
const inScope = (value: AbortController) => scope === value && !value.signal.aborted && onDuty.value
const inRoom = (r: Room) => room === r && !r.life.signal.aborted && onDuty.value
const channel = (value?: string) => value === 'PRESALE' ? '售前' : '售后'
const linkStatus = (value: SignalState) => value === 'online' ? '实时在线' :
  value === 'connecting' ? '连接中' : '重新连接中'

function clearImages() {
  imageScope.invalidate()
  Object.values(images.value).forEach(releaseBlob)
  images.value = {}
  imageBusy.clear()
  imageError.value = ''
}
function resetRoom() {
  room?.life.abort()
  room = undefined
  currentId.value = null
  validated.value = false
  history.value = []
  loading.value = false
  historyBusy.value = false
  more.value = true
  roomError.value = ''
  contextEpoch++
  buyer.value = null
  buyerError.value = ''
  showContext.value = false
  draft.value = ''
  attachment.value = null

  action = undefined
  acknowledged = '0'
  mutation.value = false
  retryAvailable.value = false
  marking.value = false
  askClose.value = false
  hideTransfer()
  roomSignal.value = 'connecting'
  clearImages()
}
function resetScope() {
  scope?.abort()
  scope = undefined
  resetRoom()
  queueAgain = false
  listVisible.value = false
  queueLoading.value = false
  queueError.value = ''
  queue.value = []
  signalState.value = 'connecting'
}

function failRoom(r: Room, error: unknown) {
  if (!inRoom(r)) return false
  if (!authorityLost(error)) return false
  resetRoom()
  queueError.value = usefulError(error, '会话权限已变化。')
  const host = scope
  if (host) void fetchQueue(host)
  void Promise.resolve(refreshIdentity()).catch(() => {})
  return true
}

async function fetchQueue(host: AbortController) {
  if (!inScope(host)) return
  if (queueLoading.value) { queueAgain = true; return }
  queueLoading.value = true
  try {
    do {
      queueAgain = false
      const next = await api.get('/conversations', { decode: conversations, signal: host.signal })
      if (!inScope(host)) return
      queue.value = next.filter(r => !r.closed)
      listVisible.value = true
      queueError.value = ''
      if (currentId.value && !queue.value.some(r => r.id === currentId.value)) resetRoom()
    } while (queueAgain && inScope(host))
  } catch (error) {
    if (!inScope(host)) return
    listVisible.value = false
    if (authorityLost(error)) {
      resetRoom()
      queue.value = []
      void Promise.resolve(refreshIdentity()).catch(() => {})
    }
    queueError.value = usefulError(error, '无法读取当前客服会话。')
  } finally { if (inScope(host)) queueLoading.value = false }
}

function scrollEnd() {
  const selected = room
  void nextTick(() => { if (selected && inRoom(selected) && scrollbox.value) scrollbox.value.scrollTop = scrollbox.value.scrollHeight })
}
function refreshQueue() { if (scope) void fetchQueue(scope) }
function refreshRoom() { if (room) void pull(room) }
function closeMediaForReconnect(r: Room) {
  if (!inRoom(r)) return
  validated.value = false
  clearImages()
  buyer.value = null
  contextEpoch++
  showContext.value = false
  askClose.value = false
  hideTransfer()
}

async function pull(r: Room) {
  if (!inRoom(r)) return
  if (r.syncing) { r.again = true; return }
  r.syncing = true
  loading.value = !r.initialized
  const path = `/conversations/${r.id}/messages` as const
  try {
    do {
      r.again = false
      const before = scrollbox.value
      const wasNearEnd = !before || before.scrollHeight - before.scrollTop - before.clientHeight < 60
      if (!r.initialized) {
        const first = await api.get(path, { query: { latest: true }, decode: messages, signal: r.life.signal })
        if (!inRoom(r)) return
        history.value = mergeMessages([], first)
        r.initialized = true
        more.value = first.length === 100
        scrollEnd()
      } else {
        let full = false
        do {
          const after = history.value.at(-1)?.messageId ?? '0'
          const next = await api.get(path, { query: { after }, decode: messages, signal: r.life.signal })
          if (!inRoom(r)) return
          if (next.some(m => compareCursor(m.messageId, after) <= 0)) throw new TypeError('补拉游标不前进')
          history.value = mergeMessages(history.value, next)
          full = next.length === 100
        } while (full && inRoom(r))
        if (wasNearEnd) scrollEnd()
      }
      validated.value = true
      roomError.value = ''
    } while (r.again && inRoom(r))
  } catch (error) {
    if (inRoom(r) && !failRoom(r, error)) {
      closeMediaForReconnect(r)
      roomError.value = usefulError(error, '无法加载会话消息。')
    }
  } finally {
    r.syncing = false
    if (inRoom(r)) loading.value = false
  }
}

function selectRoom(id: ID) {
  if (!onDuty.value || !listVisible.value || !queue.value.some(row => row.id === id)) return
  if (room?.id === id) return
  resetRoom()
  const r: Room = { id, life: new AbortController(), syncing: false, again: false, initialized: false }
  room = r
  currentId.value = id
  void pull(r)
  startSignals({
    room: id, signal: r.life.signal, open: signal => openChat(id, signal),
    onStatus(state) { if (inRoom(r)) { roomSignal.value = state; if (state === 'recovering') closeMediaForReconnect(r) } },
    onPolling() { if (inRoom(r)) void pull(r) },
    onFrame(frame) {
      if (!inRoom(r) || frame.type !== 'MESSAGE') return
      if (frame.messageId === '0') {
        resetRoom()
        if (scope) void fetchQueue(scope)
        return
      }
      if (compareCursor(frame.messageId, history.value.at(-1)?.messageId ?? '0') > 0) void pull(r)
    },
    onDenied: error => failRoom(r, error),
  })
}

watch(() => [session.value?.epoch, session.value?.status, can('cs.lock'), can('orders.read')] as const, () => {
  resetScope()
  if (!onDuty.value) return
  const host = new AbortController()
  scope = host
  void fetchQueue(host)
  startSignals({
    signal: host.signal, open: signal => openChat(undefined, signal),
    onStatus(state) { if (inScope(host)) { signalState.value = state; if (state === 'recovering') listVisible.value = false } },
    onPolling() { void fetchQueue(host) },
    onFrame(frame) { if (frame.type === 'QUEUE') void fetchQueue(host) },
    onDenied(error) {
      if (!authorityLost(error) || !inScope(host)) return false
      resetScope()
      queueError.value = usefulError(error, '客服权限已变化。')
      void Promise.resolve(refreshIdentity()).catch(() => {})
      return true
    },
  })
}, { immediate: true, flush: 'sync' })
onBeforeUnmount(resetScope)

async function earlier() {
  const r = room
  const before = history.value[0]?.messageId
  if (!r || !before || !validated.value || historyBusy.value || !more.value) return
  historyBusy.value = true
  const oldHeight = scrollbox.value?.scrollHeight ?? 0
  const oldTop = scrollbox.value?.scrollTop ?? 0
  try {
    const page = await api.get(`/conversations/${r.id}/messages` as const, { query: { before }, decode: messages, signal: r.life.signal })
    if (!inRoom(r)) return
    if (page.some(m => compareCursor(m.messageId, before) >= 0)) throw new TypeError('历史游标不后退')
    history.value = mergeMessages(history.value, page)
    more.value = page.length === 100
    await nextTick()
    if (inRoom(r) && scrollbox.value) scrollbox.value.scrollTop = oldTop + scrollbox.value.scrollHeight - oldHeight
  } catch (error) {
    if (inRoom(r) && !failRoom(r, error)) roomError.value = usefulError(error, '历史消息加载失败。')
  } finally { if (inRoom(r)) historyBusy.value = false }
}

async function toggleContext() {
  const r = room
  if (!r || !validated.value) return
  const epoch = ++contextEpoch
  showContext.value = !showContext.value
  buyer.value = null
  buyerError.value = ''
  if (!showContext.value) return
  try {
    const value = await api.get(`/conversations/${r.id}/context`, { decode: context, signal: r.life.signal })
    if (inRoom(r) && epoch === contextEpoch && showContext.value && validated.value) buyer.value = value
  } catch (error) {
    if (inRoom(r) && epoch === contextEpoch && !failRoom(r, error)) {
      buyerError.value = usefulError(error, '老板上下文暂不可用。')
    }
  }
}
async function image(message: ChatMessage) {
  const r = room
  const club = session.value?.clubId
  if (!r || !club || !message.url || !validated.value || imageBusy.has(message.messageId) || images.value[message.messageId]) return
  const path = chatImageRoute(message.url, club)
  if (path === null || (message.mime !== 'image/jpeg' && message.mime !== 'image/png')) {
    imageError.value = '附件类型或归属不符合当前会话。'
    return
  }
  const stillCurrent = imageScope.snapshot()
  imageBusy.add(message.messageId)
  imageError.value = ''
  try {
    const blob = await api.download(path, { contentTypes: ['image/jpeg', 'image/png'], maxBytes: 5 * 1024 * 1024, signal: r.life.signal })
    if (inRoom(r) && stillCurrent() && validated.value) {
      images.value = { ...images.value, [message.messageId]: leaseBlob(blob) }
    }
  } catch (error) {
    if (inRoom(r) && stillCurrent() && !failRoom(r, error)) imageError.value = usefulError(error, '图片无法打开。')
  } finally { if (stillCurrent()) imageBusy.delete(message.messageId) }
}

function chooseImage(event: Event) {
  const input = event.currentTarget as HTMLInputElement
  const file = input.files?.item(0)
  if (!file) { attachment.value = null; return }
  if (!['image/png', 'image/jpeg'].includes(file.type) || file.size <= 0 || file.size > 5 * 1024 * 1024) {
    attachment.value = null
    input.value = ''
    roomError.value = '请选择不超过 5 MB 的 PNG 或 JPEG 图片。'
    return
  }
  attachment.value = file
}

async function execute() {
  const r = room
  const staged = action
  if (!r || !staged || mutation.value || !validated.value) return
  mutation.value = true
  retryAvailable.value = false
  roomError.value = ''
  try {
    await staged.run(r.life.signal)
    if (!inRoom(r)) return
    action = undefined
    if (staged.kind === 'close' || staged.kind === 'transfer') { resetRoom(); if (scope) void fetchQueue(scope); return }
    draft.value = ''
    attachment.value = null

    await pull(r)
    if (inRoom(r)) scrollEnd()
  } catch (error) {
    if (inRoom(r) && !failRoom(r, error)) {
      retryAvailable.value = unresolved(error)
      if (!retryAvailable.value) action = undefined
      roomError.value = retryAvailable.value ? '结果未确认，请在此重试。' : usefulError(error, '会话操作未完成。')
    }
  } finally { if (inRoom(r)) mutation.value = false }
}
function send() {
  const r = room
  if (!r || !validated.value || mutation.value || action) return
  const body = draft.value.trim()
  const file = attachment.value
  if ((!body && !file) || (body && file) || body.length > 2000) { roomError.value = '请只提交一种消息：文字或图片。'; return }
  const clientMessageId = crypto.randomUUID()
  const path = `/conversations/${r.id}/messages` as const
  if (file) {
    const form = new FormData()
    form.append('file', file)
    const upload = api.prepareWrite('POST', '/media', { query: { scope: 'CHAT' }, body: form, decode: uploaded })
    let sendImage: { run(signal: AbortSignal): Promise<unknown> } | undefined
    action = { kind: 'send', async run(signal) {
      if (!sendImage) {
        const mediaId = await upload.run(signal)
        if (!inRoom(r)) throw new Error('scope changed')
        sendImage = api.prepareWrite('POST', path, { body: { clientMessageId, mediaId }, decode: sent })
      }
      return sendImage.run(signal)
    } }
  } else {
    const prepared = api.prepareWrite('POST', path, { body: { clientMessageId, body }, decode: sent })
    action = { kind: 'send', run: prepared.run }
  }
  void execute()
}
function hideTransfer() {
  candidateEpoch++
  showTransfer.value = false
  transferBusy.value = false
  staffOptions.value = []
  selectedStaff.value = ''
}
async function showCandidates() {
  const r = room
  if (!r || !validated.value || action || mutation.value) return
  if (showTransfer.value) { hideTransfer(); return }
  askClose.value = false
  const expected = ++candidateEpoch
  showTransfer.value = true
  transferBusy.value = true
  roomError.value = ''
  try {
    const choices = await api.get(`/conversations/${r.id}/transfer-targets`, {
      decode: transferTargets, signal: r.life.signal,
    })
    if (inRoom(r) && expected === candidateEpoch && validated.value) staffOptions.value = choices
  } catch (error) {
    if (inRoom(r) && expected === candidateEpoch && !failRoom(r, error)) {
      hideTransfer()
      roomError.value = usefulError(error, '无法读取本门店的转接候选。')
    }
  } finally { if (inRoom(r) && expected === candidateEpoch) transferBusy.value = false }
}
function transfer() {
  const r = room
  const body = transferBody(selectedStaff.value, staffOptions.value)
  if (!r || !body || !validated.value || action || mutation.value) return
  const prepared = api.prepareWrite('POST', `/conversations/${r.id}/transfer`, { body, decode: transferred })
  action = { kind: 'transfer', run: prepared.run }
  hideTransfer()
  void execute()
}
function finishRoom() {
  const r = room
  if (!r || action || mutation.value || !validated.value) return
  const prepared = api.prepareWrite('POST', `/conversations/${r.id}/close`, { decode: closed })
  action = { kind: 'close', run: prepared.run }
  askClose.value = false
  void execute()
}

async function markRead() {
  const r = room
  const messageId = history.value.at(-1)?.messageId
  if (!r || !messageId || !validated.value || marking.value || compareCursor(acknowledged, messageId) >= 0) return
  marking.value = true
  const prepared = api.prepareWrite('POST', `/conversations/${r.id}/read`, { body: { messageId }, decode: read })
  try {
    await prepared.run(r.life.signal)
    if (inRoom(r)) {
      acknowledged = messageId
      if (scope) void fetchQueue(scope)
    }
  } catch (error) {
    if (inRoom(r) && !failRoom(r, error)) roomError.value = usefulError(error, '消息尚未标记已读。')
  } finally { if (inRoom(r)) marking.value = false }
}
function sendShortcut(event:Event) {
  if (event instanceof KeyboardEvent && !event.isComposing && draft.value.trim()) void send()
}
</script>

<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head">
      <div><h1>客服会话</h1><p v-if="onDuty" role="status" class="ui-status">{{ linkStatus(signalState) }}</p></div>
      <ArtButton v-if="onDuty" class="ui-btn" :disabled="queueLoading" @click="refreshQueue">刷新队列</ArtButton>
    </header>
    <ArtEmpty v-if="!onDuty">当前未上班。上班后可接待分派给你的会话。</ArtEmpty>
    <ElAlert v-else-if="queueError" class="ui-error" type="error" :closable="false"><template #title>{{ queueError }}</template></ElAlert>
    <div v-if="onDuty" class="m3-desk">
      <aside class="art-card ui-panel m3-queue" aria-label="我的客服队列">
        <ElInput class="art-input" v-model="searchName" type="search" clearable maxlength="60" placeholder="搜索会话名称" autocomplete="off" aria-label="搜索会话名称"/>
        <div class="ui-toolbar">
        <label>会话类型
          <ElSelect v-model="mode" class="art-select" :empty-values="[null,undefined]">
            <ElOption value="ALL" label="全部"/><ElOption value="PRESALE" label="售前"/><ElOption value="AFTERSALE" label="售后"/>
          </ElSelect>
        </label>
        <ElCheckbox v-model="unreadOnly">只看未读</ElCheckbox>
        </div>
        <ArtLoading v-if="!listVisible && !queueError"/>
        <ArtEmpty v-else-if="!listVisible">队列不可用</ArtEmpty>
        <ArtEmpty v-else-if="!visibleQueue.length">当前没有符合筛选的待接待会话</ArtEmpty>
        <ArtButton v-for="row in listVisible ? visibleQueue : []" :key="row.id" class="art-card-xs m3-room"
          :aria-pressed="currentId === row.id" @click="selectRoom(row.id)">
          <span><strong>{{ row.name }}</strong> <small>{{ channel(row.channel) }}</small>
            <strong v-if="row.unread !== '0'" class="m3-unread">{{ row.unread }} 条未读</strong></span>
          <small>{{ row.preview || '暂无消息' }}</small>
        </ArtButton>
      </aside>

      <article class="art-card ui-panel m3-conversation" aria-label="当前会话">
        <ArtEmpty v-if="!current">选择一条已分派会话查看消息。</ArtEmpty>
        <template v-else>
          <header class="ui-toolbar">
            <div><strong v-if="validated">{{ current.name }} · {{ channel(current.channel) }}</strong>
              <strong v-else>会话核验</strong>
              <small class="ui-status">{{ linkStatus(roomSignal) }}</small>
            </div>
            <ArtButton class="ui-btn" :disabled="!validated" :aria-expanded="showContext" @click="toggleContext">老板上下文</ArtButton>
            <ArtButton class="ui-btn" :disabled="!validated || !history.length || marking" @click="markRead" :loading="marking">标记已读</ArtButton>
            <ArtButton class="ui-btn" :disabled="!validated || mutation || retryAvailable" :aria-expanded="showTransfer" @click="showCandidates">转接</ArtButton>
            <ArtButton class="ui-btn" :disabled="!validated || mutation || retryAvailable" @click="hideTransfer(); askClose = !askClose">结束会话</ArtButton>
          </header>
          <ArtForm v-if="validated && showTransfer" class="ui-toolbar" @submit.prevent="transfer">
            <ArtLoading v-if="transferBusy"/>
            <ArtEmpty v-else-if="!staffOptions.length">暂无可转接的当班客服</ArtEmpty>
            <template v-else>
              <ArtRequiredSelect v-model="selectedStaff" label="转接给" placeholder="选择当班客服"
                :options="staffOptions.map(staff=>({value:staff.id,label:staff.name}))"/>
              <span>转接不改变原有锁客归因。</span>
              <ArtButton native-type="submit" class="ui-btn" :disabled="!selectedStaff || mutation" :loading="mutation">确认转接</ArtButton>
            </template>
            <ArtButton class="ui-btn" @click="hideTransfer">取消</ArtButton>
          </ArtForm>
          <div v-if="validated && askClose" class="ui-toolbar">
            <span>结束后，本次会话不能继续发送消息。</span>
            <ArtButton class="ui-btn" @click="finishRoom">确认结束</ArtButton>
            <ArtButton class="ui-btn" @click="askClose = false">取消</ArtButton>
          </div>
          <ElAlert v-if="roomError" class="ui-error" type="error" :closable="false"><template #title>{{ roomError }}</template></ElAlert>
          <ArtButton v-if="retryAvailable && validated" class="ui-btn" :disabled="mutation" @click="execute">重试</ArtButton>
          <ArtButton v-else-if="!validated && !loading" class="ui-btn" @click="refreshRoom">重新验证</ArtButton>
          <ArtLoading v-if="!validated && loading"/>
          <div v-if="validated" ref="scrollbox" class="m3-feed" aria-label="会话消息" tabindex="0">
            <ArtButton v-if="more && history.length" class="ui-btn" :disabled="historyBusy" @click="earlier" :loading="historyBusy">加载更早消息</ArtButton>
            <ArtEmpty v-if="history.length === 0">还没有消息</ArtEmpty>
            <div v-for="msg in history" :key="msg.messageId" class="m3-message" :class="{ 'm3-mine': msg.mine }">
              <small>{{ msg.mine ? '我' : (msg.senderLabel || '老板') }}<span v-if="msg.sentAt"> · {{ msg.sentAt }}</span></small>
              <p v-if="msg.body">{{ msg.body }}</p>
              <img v-if="images[msg.messageId]" :src="images[msg.messageId]" alt="会话附件">
              <ArtButton v-else-if="msg.url" class="ui-btn" @click="image(msg)">查看图片</ArtButton>
            </div>
          </div>
          <ElAlert v-if="imageError" class="ui-error" type="error" :closable="false"><template #title>{{ imageError }}</template></ElAlert>
          <ArtForm v-if="validated" class="m3-composer" @submit.prevent="send">
            <ElInput type="textarea" v-model="draft" class="art-input" aria-label="回复消息" maxlength="2000" :rows="3"
              :disabled="mutation || retryAvailable || !!attachment" placeholder="回复消息（Ctrl + Enter 发送）"
              @keydown.ctrl.enter.prevent="sendShortcut"/>
            <div class="ui-toolbar">
              <ArtFilePicker label="选择图片" :file="attachment" :disabled="mutation || retryAvailable || !!draft.trim()" @change="chooseImage"/>
              <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="mutation || retryAvailable || !draft.trim() && !attachment" :loading="mutation">发送</ArtButton>
            </div>
          </ArtForm>
        </template>
      </article>

      <aside v-if="current && showContext && validated" class="art-card ui-panel m3-context" aria-label="老板上下文">
        <h2>老板上下文</h2>
        <ElAlert v-if="buyerError" class="ui-error" type="error" :closable="false"><template #title>{{ buyerError }}</template></ElAlert>
        <ArtLoading v-else-if="!buyer"/>
        <template v-else>
          <dl>
            <dt>昵称</dt><dd>{{ buyer.nickname || '未显示' }}</dd>
            <dt>老板短 ID</dt><dd>{{ buyer.bossShortId }}</dd>
            <template v-if="buyer.membership"><dt>会员等级</dt><dd>{{ buyer.membership }}</dd></template>
          </dl>
          <section v-if="buyer.orders !== null && can('orders.read')">
            <h3>最近订单</h3>
            <ArtEmpty v-if="!buyer.orders.length">暂无订单</ArtEmpty>
            <ul v-else><li v-for="order in buyer.orders" :key="order.id"><ArtButton type="primary" link v-if="!session?.official" class="ui-btn ui-btn--link" :disabled="mutation || retryAvailable || !!draft || !!attachment" @click="navigate('m2.detail',{params:{orderId:order.id}})">{{ order.number }}</ArtButton><span v-else>{{ order.number }}</span> · {{ order.status }}</li></ul>
          </section>
          <LockForm :key="buyer.bossShortId" :boss="buyer.bossShortId" />
        </template>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.m3-desk { display:flex; align-items:flex-start; flex-wrap:wrap; gap:16px; }
.m3-queue { flex:1 1 210px; max-width:310px; min-width:0; }
.m3-conversation { flex:3 1 420px; min-width:0; }
.m3-context { flex:1 1 230px; max-width:360px; min-width:0; }
.m3-room { display:flex; width:100%; flex-direction:column; align-items:flex-start; gap:4px; margin-block:6px; text-align:left; }
.m3-queue { max-height:72dvh; overflow:auto; }
.m3-queue > .art-input { width:100%; margin-bottom:12px; }
.m3-queue .ui-toolbar { justify-content:space-between; font-size:13px; margin-bottom:12px; }
.m3-room { border-color:transparent; padding:10px; }
.m3-room:hover,.m3-room[aria-pressed=true] { background:var(--ui-accent-soft); color:var(--ui-accent); }
.m3-room small { color:var(--ui-text-secondary); }
.m3-conversation .ui-toolbar { justify-content:space-between; }
.m3-room > small { max-width:100%; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.m3-unread { margin-inline-start:6px; color:var(--ui-danger); font-size:12px; }
.m3-feed { display:flex; flex-direction:column; min-height:220px; height:clamp(220px,47vh,540px); overflow:auto; gap:12px; padding:10px 2px; }
.m3-message { width:fit-content; max-width:92%; padding:6px 10px; border:1px solid var(--ui-line); border-radius:2px 12px 12px; background:var(--ui-surface-subtle); }
.m3-message p { white-space:pre-wrap; overflow-wrap:anywhere; margin-block:4px; }
.m3-message img { display:block; max-width:min(260px,100%); max-height:260px; object-fit:contain; }
.m3-mine { align-self:flex-end; border-radius:12px 2px 12px 12px; background:var(--ui-accent-soft); border-color:var(--ui-accent-ring); }
@media(max-width:700px) {
  .m3-queue,.m3-context { max-width:none; flex-basis:100%; }
  .m3-queue { max-height:32dvh; }
}
.m3-composer textarea { width:100%; box-sizing:border-box; }
.m3-context dl { display:grid; grid-template-columns:auto 1fr; gap:6px; }
.m3-context dd { margin:0; overflow-wrap:anywhere; }
</style>
