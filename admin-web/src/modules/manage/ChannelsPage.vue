<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtField from '../../components/art/ArtField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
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
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const busy = ref(false), error = ref('')
const items = shallowRef<ChannelItem[]>([]), smsLogs = shallowRef<SmsLog[]>([]), pushLogs = shallowRef<PushLog[]>([])
const oauthStats = shallowRef<OAuthStat[]>([]), activePushDevices = ref('0'), accountKeyReady = ref(false)
const picked = ref<string[]>([])
const editing = ref<ChannelItem | null>(null)
const drawerOpen = computed({
  get: () => Boolean(editing.value),
  set: (v: boolean) => { if (!v) closeEditor() },
})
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
}

function closeEditor() { editing.value = null; form.secrets = {} }

async function save() {
  if (!editing.value || !superAdmin.value || busy.value) return
  busy.value = true
  try {
    const cleanSecrets = channelCredentialDraft(editing.value.channelKey, form.secrets)
    await api.prepareWrite('POST', '/ops/manage/channels/save', {
      body: {
        channelKey: editing.value.channelKey,
        enabled: editing.value.channelKey === 'PAY_WECHAT_ISV' ? false : form.enabled,
        config: form.config,
        secrets: cleanSecrets,
        remark: form.remark,
      },
      decode: v => v,
    }).run()
    ElMessage.success(`${editing.value.displayName} 配置已保存`)
    closeEditor()
    await load()
  } catch (e) { ElMessage.error(e instanceof TypeError ? e.message : readableError(e)) }
  finally { busy.value = false }
}

async function batchToggle(enabled: boolean) {
  const channelKeys = enabled ? picked.value.filter(k => k !== 'PAY_WECHAT_ISV') : picked.value
  if (!superAdmin.value || !channelKeys.length || busy.value) return
  busy.value = true
  try {
    const res = await api.prepareWrite('POST', '/ops/manage/channels/batch', {
      body: { channelKeys, enabled },
      decode: v => v as { affected: number | string },
    }).run()
    ElMessage.success(`已${enabled ? '启用' : '停用'} ${res.affected} 个通道`)
    picked.value = []
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { busy.value = false }
}

function togglePick(key: string) {
  picked.value = picked.value.includes(key) ? picked.value.filter(k => k !== key) : [...picked.value, key]
}

watch(() => session.value?.epoch, () => { closeEditor(); picked.value = []; void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>短信与三方接入</h1>
      <div class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="busy" @click="load">刷新</ArtButton>
      </div>
    </header>
    <ElTabs v-model="tab">
      <ElTabPane name="config" label="通道配置" />
      <ElTabPane name="sms" :label="'短信记录 (' + smsLogs.length + ')'" />
      <ElTabPane name="push" :label="'推送记录 (' + pushLogs.length + ')'" />
    </ElTabs>

    <ArtLoading v-if="busy" />
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>

    <template v-if="tab === 'config'">
      <ArtSearchBar class="ui-filter-bar">
        <div class="ui-toolbar">
          <ElTag disable-transitions class="ui-badge">在线推送设备 {{ activePushDevices }}</ElTag>
          <ElTag disable-transitions v-for="o in oauthStats" :key="o.provider" class="ui-badge">{{ o.provider.toUpperCase() }} 绑定 {{ o.total }}</ElTag>
        </div>
        <div v-if="superAdmin && picked.length" class="ui-toolbar">
          <ElTag disable-transitions class="ui-badge ui-badge--accent">已选 {{ picked.length }}</ElTag>
          <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="busy" @click="batchToggle(true)">批量启用</ArtButton>
          <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="busy" @click="batchToggle(false)">批量停用</ArtButton>
        </div>
      </ArtSearchBar>

      <div class="ch-grid">
        <ArtCard as="article" v-for="item in items" :key="item.channelKey" class="ui-panel ch-card">
          <div class="ch-top">
            <label class="ch-title">
              <ArtCheck v-if="superAdmin"><input type="checkbox" :checked="picked.includes(item.channelKey)" @change="togglePick(item.channelKey)" :aria-label="'选择通道 ' + item.displayName" /></ArtCheck>
              <strong>{{ item.displayName }}</strong>
            </label>
            <ElTag disable-transitions class="ui-badge" :class="item.enabled ? 'ui-badge--ok' : ''">{{ item.enabled ? '已启用' : '未启用' }}</ElTag>
          </div>
          <div class="ch-meta">
            <ElTag disable-transitions class="ui-badge">{{ catLabel[item.category] ?? item.category }}</ElTag>
            <ElTag disable-transitions class="ui-badge" :class="item.secretConfigured ? 'ui-badge--accent' : ''">{{ item.secretConfigured ? '密钥已存' : '未配密钥' }}</ElTag>
            <ElTag disable-transitions class="ui-badge" :class="item.envReady ? 'ui-badge--ok' : ''">{{ item.envReady ? '进程已就绪' : '待环境启用' }}</ElTag>
          </div>
          <div class="ch-foot">
            <span class="ch-time">{{ item.updatedAt.slice(0, 16).replace('T', ' ') }}</span>
            <ArtButton v-if="superAdmin" class="ui-btn" :disabled="busy" @click="openEdit(item)">配置</ArtButton>
          </div>
        </ArtCard>
      </div>
    </template>

    <div v-else-if="tab === 'sms'" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="短信发送记录"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="load"
      />
      <ArtTable v-if="smsLogs.length" :data="smsLogs" row-key="issueId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
        <ElTableColumn label="流水号" min-width="165">
          <template #default="{ row: s }"><code>{{ s.issueId }}</code></template>
        </ElTableColumn>
        <ElTableColumn label="用途" min-width="138">
          <template #default="{ row: s }">{{ s.purpose }}</template>
        </ElTableColumn>
        <ElTableColumn label="状态" min-width="165">
          <template #default="{ row: s }"><ElTag disable-transitions class="ui-badge" :class="s.state === 'DELIVERED' ? 'ui-badge--ok' : s.state === 'FAILED' ? 'ui-badge--warn' : ''">{{ s.state }}</ElTag></template>
        </ElTableColumn>
        <ElTableColumn label="回执号" min-width="138">
          <template #default="{ row: s }">{{ s.bizId || '-' }}</template>
        </ElTableColumn>
        <ElTableColumn label="查证" min-width="138">
          <template #default="{ row: s }">{{ s.checkSeq }}</template>
        </ElTableColumn>
        <ElTableColumn label="时间" min-width="165">
          <template #default="{ row: s }">{{ s.issuedAt.slice(0, 19).replace('T', ' ') }}</template>
        </ElTableColumn>
      </ArtTable>
      <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>暂无短信发送记录</template></ElEmpty>
    </div>

    <div v-else class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="推送投递记录"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="load"
      />
      <ArtTable v-if="pushLogs.length" :data="pushLogs" row-key="deliveryId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
        <ElTableColumn label="投递 ID" min-width="138">
          <template #default="{ row: p }">{{ p.deliveryId }}</template>
        </ElTableColumn>
        <ElTableColumn label="俱乐部" min-width="165">
          <template #default="{ row: p }">{{ p.clubId }}</template>
        </ElTableColumn>
        <ElTableColumn label="分类" min-width="138">
          <template #default="{ row: p }">{{ p.category }}</template>
        </ElTableColumn>
        <ElTableColumn label="状态" min-width="165">
          <template #default="{ row: p }"><ElTag disable-transitions class="ui-badge" :class="p.state === 'RECEIVED' || p.state === 'ACCEPTED' ? 'ui-badge--ok' : ''">{{ p.state }}</ElTag></template>
        </ElTableColumn>
        <ElTableColumn label="重试" min-width="138">
          <template #default="{ row: p }">{{ p.attempts }}</template>
        </ElTableColumn>
        <ElTableColumn label="时间" min-width="165">
          <template #default="{ row: p }">{{ p.createdAt.slice(0, 19).replace('T', ' ') }}</template>
        </ElTableColumn>
      </ArtTable>
      <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>暂无推送投递记录</template></ElEmpty>
    </div>

    <ArtDrawer v-model="drawerOpen" :title="editing ? '配置 · ' + editing.displayName : ''" size="480px" destroy-on-close>
      <ArtForm v-if="editing" id="ch-form" class="ch-form" @submit.prevent="save">
        <ElSwitch v-if="editing.channelKey !== 'PAY_WECHAT_ISV'" class="ch-switch"
          v-model="form.enabled" active-text="启用配置" />
        <label v-for="(_, k) in form.config" :key="k" class="ch-field">
          <span>{{ fieldLabels[k] ?? k }}</span>
          <ElInput v-model="form.config[k]" class="art-field" :readonly="k === 'provider'" maxlength="256" />
        </label>
        <label v-for="[sk, label] in (secretFields[editing.channelKey] ?? [])" :key="sk" class="ch-field">
          <span>{{ label }}{{ editing.secretConfigured ? '（已加密，留空不变）' : '' }}</span>
          <ArtField secret><input v-model="form.secrets[sk]" type="password" autocomplete="off" placeholder="留空保持不变" /></ArtField>
        </label>
        <label class="ch-field">
          <span>备注</span>
          <ElInput v-model="form.remark" class="art-field" maxlength="255" />
        </label>
      </ArtForm>
      <template #footer>
        <ArtButton native-type="button" class="ui-btn" :disabled="busy" @click="closeEditor">取消</ArtButton>
        <ArtButton type="primary" :loading="busy" native-type="submit" form="ch-form" class="ui-btn ui-btn--primary" :disabled="busy">{{ '保存' }}</ArtButton>
      </template>
    </ArtDrawer>
  </section>
</template>

<style scoped>
.ch-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
.ch-card{display:grid;gap:14px;align-content:space-between}
.ch-top,.ch-foot{display:flex;align-items:center;justify-content:space-between;gap:10px}
.ch-title{display:inline-flex;align-items:center;gap:6px;font-size:14.5px;cursor:pointer}
.ch-meta{display:flex;flex-wrap:wrap;gap:6px}
.ch-time{font-size:12px;color:var(--ui-muted);font-variant-numeric:tabular-nums}
.ch-form{display:grid;gap:14px}
.ch-switch{display:inline-flex;align-items:center;font-weight:500;justify-self:start;cursor:pointer}
.ch-field{display:grid;gap:6px;font-size:13px;color:var(--ui-text-secondary)}
.ch-field :is(.art-field, .art-control){width:100%}
@media(max-width:1080px){.ch-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:640px){.ch-grid{grid-template-columns:1fr}}
</style>
