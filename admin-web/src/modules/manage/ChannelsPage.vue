<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { paymentMetadataKeys, readableError } from '../../core/api.ts'
import { channelCredentialDraft } from './drafts.ts'

interface ChannelItem {
  channelKey: string
  displayName: string
  category: 'SMS' | 'PUSH' | 'OAUTH' | 'PAYMENT'
  enabled: boolean
  secretConfigured: boolean
  envReady: boolean
  config: Record<string, string>
  remark: string
  updatedAt: string
}
interface SmsLog { issueId: string; purpose: string; state: string; bizId: string; checkSeq: string; issuedAt: string }
interface PushLog { deliveryId: string; clubId: string; category: string; state: string; attempts: string; createdAt: string }
interface OAuthStat { provider: string; total: string }

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const tab = ref<'config' | 'sms' | 'push'>('config')
const busy = ref(false), error = ref(''), notice = ref('')
const items = shallowRef<ChannelItem[]>([]), smsLogs = shallowRef<SmsLog[]>([]), pushLogs = shallowRef<PushLog[]>([])
const oauthStats = shallowRef<OAuthStat[]>([]), activePushDevices = ref('0'), accountKeyReady = ref(false)
const picked = ref<string[]>([])
const editing = ref<ChannelItem | null>(null)
const form = reactive<{ enabled: boolean; remark: string; config: Record<string, string>; secrets: Record<string, string> }>({
  enabled: false, remark: '', config: {}, secrets: {},
})
let ctrl: AbortController | undefined

const fieldLabels: Record<string, string> = {
  provider: '服务商', signName: '短信签名', templateLogin: '登录模板 ID', templateReset: '重置模板 ID',
  templateDelete: '注销模板 ID', templateOauthBind: '绑定手机模板 ID', appKey: 'AppKey',
  huaweiAppId: '华为 AppId', xiaomiAppId: '小米 AppId', oppoAppId: 'OPPO AppId',
  vivoAppId: 'vivo AppId', honorAppId: '荣耀 AppId', appId: '应用 AppId',
  servicesId: 'Services ID', teamId: 'Team ID', keyId: 'Key ID', callbackOrigin: '回调域名',
  spMchid: '服务商商户号', spAppid: '服务商 AppID', certSerialNo: '证书序列号', notifyOrigin: '回调域名',
}
const secretFields: Record<string, Array<[string, string]>> = {
  SMS_ALIYUN: [['accessKeyId', 'RAM AccessKey ID'], ['accessKeySecret', 'RAM AccessKey Secret']],
  PUSH_JPUSH: [['masterSecret', 'MasterSecret']],
  OAUTH_WECHAT: [['appSecret', 'AppSecret']],
  OAUTH_QQ: [['appKey', 'AppKey']],
  OAUTH_APPLE: [['clientSecret', 'Client Secret / 私钥']],
}
const catLabel: Record<string, string> = { SMS: '短信', PUSH: '推送', OAUTH: '第三方登录', PAYMENT: '支付' }

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  busy.value = true; error.value = ''
  try {
    if (!session.value || !can('A12.read')) return
    const res = await api.get('/ops/manage/channels', {
      decode: v => v as {
        items: ChannelItem[]; smsLogs: SmsLog[]; pushLogs: PushLog[];
        oauthStats: OAuthStat[]; activePushDevices: string | number; accountKeyReady: boolean
      },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items; smsLogs.value = res.smsLogs; pushLogs.value = res.pushLogs
      oauthStats.value = res.oauthStats; activePushDevices.value = String(res.activePushDevices)
      accountKeyReady.value = res.accountKeyReady
    }
  } catch (e) { if (!signal.aborted) error.value = readableError(e) }
  finally { if (!signal.aborted) busy.value = false }
}

function openEdit(item: ChannelItem) {
  editing.value = item
  form.enabled = item.channelKey !== 'PAY_WECHAT_ISV' && item.enabled
  form.remark = item.remark
  form.config = item.channelKey === 'PAY_WECHAT_ISV'
    ? Object.fromEntries(paymentMetadataKeys.filter(k => Object.hasOwn(item.config, k)).map(k => [k, item.config[k] ?? '']))
    : { ...item.config }
  form.secrets = Object.fromEntries((secretFields[item.channelKey] ?? []).map(([k]) => [k, '']))
  error.value = ''; notice.value = ''
}

function closeEditor() { editing.value = null; form.secrets = {} }

async function save() {
  if (!editing.value || !superAdmin.value || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    const cleanSecrets = channelCredentialDraft(editing.value.channelKey, form.secrets)
    const task = api.prepareWrite('POST', '/ops/manage/channels/save', {
      body: {
        channelKey: editing.value.channelKey,
        enabled: editing.value.channelKey === 'PAY_WECHAT_ISV' ? false : form.enabled,
        config: form.config,
        secrets: cleanSecrets,
        remark: form.remark,
      },
      decode: v => v,
    })
    await task.run()
    notice.value = `${editing.value.displayName} 已保存。`
    closeEditor()
    await load()
  } catch (e) { error.value = e instanceof TypeError ? e.message : readableError(e) }
  finally { busy.value = false }
}

async function batchToggle(enabled: boolean) {
  const channelKeys = enabled ? picked.value.filter(k => k !== 'PAY_WECHAT_ISV') : picked.value
  if (!superAdmin.value || !channelKeys.length || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    const task = api.prepareWrite('POST', '/ops/manage/channels/batch', {
      body: { channelKeys, enabled },
      decode: v => v as { affected: number | string },
    })
    const res = await task.run()
    notice.value = `已更新 ${res.affected} 个通道的配置状态。`
    picked.value = []
    await load()
  } catch (e) { error.value = readableError(e) }
  finally { busy.value = false }
}

function togglePick(key: string) {
  picked.value = picked.value.includes(key) ? picked.value.filter(k => k !== key) : [...picked.value, key]
}

watch(() => session.value?.epoch, () => { closeEditor(); picked.value = []; void load() }, { immediate: true })
onBeforeUnmount(() => { closeEditor(); ctrl?.abort() })
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>短信与三方接入</h1>
      <div class="ui-toolbar">
        <button class="ui-btn" :class="{ 'ui-btn--primary': tab === 'config' }" @click="tab = 'config'">通道配置</button>
        <button class="ui-btn" :class="{ 'ui-btn--primary': tab === 'sms' }" @click="tab = 'sms'">短信记录 ({{ smsLogs.length }})</button>
        <button class="ui-btn" :class="{ 'ui-btn--primary': tab === 'push' }" @click="tab = 'push'">推送记录 ({{ pushLogs.length }})</button>
        <button class="ui-btn" :disabled="busy" @click="load">刷新</button>
      </div>
    </header>

    <p v-if="busy" class="ui-skeleton">加载中…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>

    <template v-if="tab === 'config'">
      <div class="ui-toolbar">
        <span class="ui-badge">在线推送设备 {{ activePushDevices }}</span>
        <span v-for="o in oauthStats" :key="o.provider" class="ui-badge">{{ o.provider.toUpperCase() }} 绑定 {{ o.total }}</span>
        <template v-if="superAdmin && picked.length">
          <button v-if="picked.some(k => k !== 'PAY_WECHAT_ISV')" class="ui-btn ui-btn--primary" :disabled="busy" @click="batchToggle(true)">批量标记启用</button>
          <button class="ui-btn ui-btn--danger" :disabled="busy" @click="batchToggle(false)">批量停用 ({{ picked.length }})</button>
        </template>
      </div>

      <section v-if="editing" class="ui-panel ch-editor">
        <div class="ui-page-head">
          <h2>{{ editing.displayName }}</h2>
          <button class="ui-btn ui-btn--quiet" @click="closeEditor">关闭</button>
        </div>
        <form class="ch-form" @submit.prevent="save">
          <label class="ch-switch"><input v-model="form.enabled" type="checkbox" role="switch" :disabled="editing.channelKey === 'PAY_WECHAT_ISV'" /><span>记录通道启用状态</span></label>
          <div class="ui-grid">
            <label v-for="(_, k) in form.config" :key="k" class="ch-field">
              <span>{{ fieldLabels[k] ?? k }}</span>
              <input v-model="form.config[k]" class="ui-input" maxlength="256" />
            </label>
          </div>
          <p v-if="editing.channelKey === 'PAY_WECHAT_ISV'" class="ui-empty">这里只登记支付公开配置。支付密钥不通过网页录入，保存不会启用真实支付。</p>
          <div v-else-if="(secretFields[editing.channelKey] ?? []).length" class="ui-grid">
            <p v-if="editing.channelKey === 'SMS_ALIYUN'">短信凭据须同时填写两项；同时留空不变。</p>
            <label v-for="[sk, label] in secretFields[editing.channelKey]" :key="sk" class="ch-field">
              <span>{{ label }} {{ editing.secretConfigured ? '（已加密存储，留空不变）' : '' }}</span>
              <input v-model="form.secrets[sk]" type="password" class="ui-input" autocomplete="off" placeholder="留空保持不变" />
            </label>
          </div>
          <label class="ch-field">
            <span>备注</span>
            <input v-model="form.remark" class="ui-input" maxlength="255" />
          </label>
          <div class="ui-toolbar">
            <button type="submit" class="ui-btn ui-btn--primary" :disabled="busy">保存配置</button>
            <button type="button" class="ui-btn" @click="closeEditor">取消</button>
          </div>
        </form>
      </section>

      <div class="ui-grid ch-grid">
        <article v-for="item in items" :key="item.channelKey" class="ui-panel ch-card">
          <div class="ch-top">
            <label class="ch-title">
              <input v-if="superAdmin" type="checkbox" :checked="picked.includes(item.channelKey)" @change="togglePick(item.channelKey)" />
              <strong>{{ item.displayName }}</strong>
            </label>
            <span class="ui-badge" :class="item.enabled ? 'ui-badge--ok' : ''">{{ item.enabled ? '配置标记启用' : '配置标记停用' }}</span>
          </div>
          <div class="ch-meta">
            <span class="ui-badge">{{ catLabel[item.category] ?? item.category }}</span>
            <span class="ui-badge" :class="item.secretConfigured ? 'ui-badge--accent' : ''">{{ item.secretConfigured ? '密钥已配置' : '无密钥' }}</span>
            <span class="ui-badge" :class="item.envReady ? 'ui-badge--ok' : ''">{{ item.envReady ? '检测到环境配置' : '环境未配置' }}</span>
          </div>
          <div class="ch-foot">
            <span class="ch-time">{{ item.updatedAt.slice(0, 16).replace('T', ' ') }}</span>
            <button v-if="superAdmin" class="ui-btn" :disabled="busy" @click="openEdit(item)">配置</button>
          </div>
        </article>
      </div>
    </template>

    <div v-else-if="tab === 'sms'" class="ui-table-wrap">
      <table v-if="smsLogs.length" class="ui-table">
        <thead><tr><th>流水号</th><th>用途</th><th>状态</th><th>回执号</th><th>查证次数</th><th>发送时间</th></tr></thead>
        <tbody>
          <tr v-for="s in smsLogs" :key="s.issueId">
            <td><code>{{ s.issueId }}</code></td><td>{{ s.purpose }}</td>
            <td><span class="ui-badge" :class="s.state === 'DELIVERED' ? 'ui-badge--ok' : s.state === 'FAILED' ? 'ui-badge--warn' : ''">{{ s.state }}</span></td>
            <td>{{ s.bizId || '-' }}</td><td>{{ s.checkSeq }}</td><td>{{ s.issuedAt.slice(0, 19).replace('T', ' ') }}</td>
          </tr>
        </tbody>
      </table>
      <p v-else class="ui-empty">暂无短信发送记录</p>
    </div>

    <div v-else class="ui-table-wrap">
      <table v-if="pushLogs.length" class="ui-table">
        <thead><tr><th>投递 ID</th><th>俱乐部</th><th>分类</th><th>状态</th><th>重试</th><th>时间</th></tr></thead>
        <tbody>
          <tr v-for="p in pushLogs" :key="p.deliveryId">
            <td>{{ p.deliveryId }}</td><td>{{ p.clubId }}</td><td>{{ p.category }}</td>
            <td><span class="ui-badge" :class="p.state === 'RECEIVED' || p.state === 'ACCEPTED' ? 'ui-badge--ok' : ''">{{ p.state }}</span></td>
            <td>{{ p.attempts }}</td><td>{{ p.createdAt.slice(0, 19).replace('T', ' ') }}</td>
          </tr>
        </tbody>
      </table>
      <p v-else class="ui-empty">暂无推送投递记录</p>
    </div>
  </section>
</template>

<style scoped>
.ch-grid{grid-template-columns:repeat(auto-fit,minmax(min(19rem,100%),1fr))}
.ch-card{display:grid;gap:14px;align-content:space-between}
.ch-top,.ch-foot{display:flex;align-items:center;justify-content:space-between;gap:10px}
.ch-title{display:inline-flex;align-items:center;gap:6px;font-size:15px;cursor:pointer}
.ch-meta{display:flex;flex-wrap:wrap;gap:6px}
.ch-time{font-size:12px;color:var(--ui-muted);font-variant-numeric:tabular-nums}
.ch-form{display:grid;gap:14px}
.ch-switch{display:inline-flex;align-items:center;gap:6px;font-weight:550;justify-self:start;cursor:pointer}
.ch-field{display:grid;gap:6px;font-size:13px;font-weight:550;color:var(--ui-text-secondary)}
</style>
