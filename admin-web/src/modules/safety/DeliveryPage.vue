<script setup lang="ts">
import { computed, onMounted, reactive, ref, shallowRef } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import UiDrawer from '../../ui/UiDrawer.vue'
import UiModal from '../../ui/UiModal.vue'
import { toast } from '../../ui/toast.ts'
import { defaultL1Config, patchCanActivate, patchDraftData, releaseCanActivate } from '../manage/drafts.ts'
import { domains, health, platforms, type Platform } from './contracts.ts'
import { useDesk } from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

interface ReleaseRow {
  releaseId: string; clientType: Platform; versionCode: string; versionName: string
  updateMode: 'OPTIONAL' | 'MANDATORY'; minimumCode: string; rolloutBps: number
  downloadUrl: string; apkSha256: string; apkBytes: string; notes: string; status: 'DRAFT' | 'ACTIVE' | 'DISABLED'; updatedAt: string
}
interface PatchRow {
  patchId: string; clientType: Platform; patchKind: 'CONFIG' | 'NATIVE_PATCH'; baseVersionCode: string
  patchVersion: string; rolloutBps: number; downloadUrl: string; patchSha256: string
  patchSignature: string; patchBytes: string; configJson: Record<string, unknown>; notes: string; status: 'DRAFT' | 'ACTIVE' | 'DISABLED'; updatedAt: string
}

const { api, session } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const { write, error: deskError, notice: deskNotice, busy: deskBusy, confirm, prepare, read, load: deskLoad, commit } = useDesk('A10')

const tab = ref<'releases' | 'patches' | 'domains'>('releases')
const busy = ref(false), error = ref('')
const releases = shallowRef<ReleaseRow[]>([]), patches = shallowRef<PatchRow[]>([])
const display = ref<ReturnType<typeof domains>>(), addHost = ref('')
const pickedRel = ref<string[]>([]), pickedPatch = ref<string[]>([])
const confirmBox = ref<{ title: string; message: string; danger?: boolean; run: () => Promise<void> } | null>(null)

const relForm = reactive({
  releaseId: '', clientType: 'APP_ANDROID' as Platform, versionCode: 2, versionName: '1.0.1',
  updateMode: 'OPTIONAL' as 'OPTIONAL' | 'MANDATORY', minimumCode: 0, rolloutBps: 10000,
  downloadUrl: '', apkSha256: '', apkBytes: 0, notes: '', status: 'DRAFT' as 'DRAFT' | 'ACTIVE' | 'DISABLED',
})
const patchForm = reactive({
  patchId: '', clientType: 'APP_ANDROID' as Platform, patchKind: 'CONFIG' as 'CONFIG' | 'NATIVE_PATCH',
  baseVersionCode: 1, patchVersion: 1, rolloutBps: 10000, downloadUrl: '', patchSha256: '',
  patchSignature: '', patchBytes: 0, configText: defaultL1Config, notes: '', status: 'DRAFT' as 'DRAFT' | 'ACTIVE' | 'DISABLED',
})
const showRelForm = ref(false), showPatchForm = ref(false)

const pool = computed(() => display.value?.pool.active?.origins ?? [])
const available = computed(() => display.value?.owned.filter(x => !pool.value.includes(x.host)) ?? [])
function statusOf(host: string) { return display.value?.owned.find(x => x.host === host)?.state }
function constrainRelease() {
  if (relForm.status === 'ACTIVE' && !releaseCanActivate(relForm.clientType, relForm.updateMode)) relForm.status = 'DRAFT'
}
function constrainPatch() {
  if (patchForm.status === 'ACTIVE' && !patchCanActivate(patchForm.clientType, patchForm.patchKind)) patchForm.status = 'DRAFT'
}

async function loadAll() {
  busy.value = true; error.value = ''
  try {
    const [r, p] = await Promise.all([
      api.get('/ops/manage/releases', { decode: v => v as { items: ReleaseRow[] } }),
      api.get('/ops/manage/patches', { decode: v => v as { items: PatchRow[] } }),
    ])
    releases.value = r.items; patches.value = p.items
    pickedRel.value = []; pickedPatch.value = []
    await deskLoad(() => read('/ops/publishing/domains', domains), d => { display.value = d; addHost.value = '' })
  } catch (e) { error.value = readableError(e) }
  finally { busy.value = false }
}

function editRelease(row?: ReleaseRow) {
  showRelForm.value = true
  if (row) {
    Object.assign(relForm, {
      releaseId: row.releaseId, clientType: row.clientType, versionCode: Number(row.versionCode),
      versionName: row.versionName, updateMode: row.updateMode, minimumCode: Number(row.minimumCode),
      rolloutBps: Number(row.rolloutBps), downloadUrl: row.downloadUrl, apkSha256: row.apkSha256,
      apkBytes: Number(row.apkBytes), notes: row.notes,
      status: !releaseCanActivate(row.clientType, row.updateMode) && row.status === 'ACTIVE' ? 'DRAFT' : row.status,
    })
  } else {
    Object.assign(relForm, {
      releaseId: '', clientType: 'APP_ANDROID', versionCode: Math.max(1, ...releases.value.map(x => Number(x.versionCode) + 1)),
      versionName: '1.0.1', updateMode: 'OPTIONAL', minimumCode: 0, rolloutBps: 10000,
      downloadUrl: '', apkSha256: '', apkBytes: 0, notes: '', status: 'DRAFT',
    })
  }
}

async function saveRelease() {
  if (!superAdmin.value || busy.value || !releaseCanActivate(relForm.clientType, relForm.updateMode) && relForm.status === 'ACTIVE') return
  busy.value = true
  try {
    const body = {
      ...relForm,
      releaseId: relForm.releaseId || undefined,
      minimumCode: relForm.updateMode === 'MANDATORY' ? Math.max(1, relForm.minimumCode || relForm.versionCode) : 0,
      rolloutBps: relForm.updateMode === 'MANDATORY' ? 10000 : relForm.rolloutBps,
    }
    await api.prepareWrite('POST', '/ops/manage/releases/save', { body, decode: v => v }).run()
    showRelForm.value = false; toast.success('版本包已保存')
    await loadAll()
  } catch (e) { toast.error(readableError(e)) }
  finally { busy.value = false }
}

function askBatchReleases(action: 'ACTIVATE' | 'DISABLE' | 'DELETE', ids = pickedRel.value) {
  if (!superAdmin.value || !ids.length || action === 'ACTIVATE' &&
    !ids.every(id => releases.value.some(row => row.releaseId === id && releaseCanActivate(row.clientType, row.updateMode)))) return
  const label = { ACTIVATE: '启用版本', DISABLE: '停用版本', DELETE: '删除版本' }[action]
  confirmBox.value = {
    title: label,
    message: `确认对已选的 ${ids.length} 条版本记录执行「${label}」？`,
    danger: action === 'DELETE',
    run: async () => {
      const res = await api.prepareWrite('POST', '/ops/manage/releases/batch', {
        body: { releaseIds: ids, action }, decode: v => v as { affected: number | string },
      }).run()
      toast.success(`已处理 ${res.affected} 条版本记录`)
      await loadAll()
    },
  }
}

function editPatch(row?: PatchRow) {
  showPatchForm.value = true
  if (row) {
    Object.assign(patchForm, {
      patchId: row.patchId, clientType: row.clientType, patchKind: row.patchKind,
      baseVersionCode: Number(row.baseVersionCode), patchVersion: Number(row.patchVersion),
      rolloutBps: Number(row.rolloutBps), downloadUrl: row.downloadUrl, patchSha256: row.patchSha256,
      patchSignature: row.patchSignature, patchBytes: Number(row.patchBytes),
      configText: JSON.stringify(row.configJson ?? {}, null, 2), notes: row.notes,
      status: !patchCanActivate(row.clientType, row.patchKind) && row.status === 'ACTIVE' ? 'DRAFT' : row.status,
    })
  } else {
    Object.assign(patchForm, {
      patchId: '', clientType: 'APP_ANDROID', patchKind: 'CONFIG', baseVersionCode: 1,
      patchVersion: 1, rolloutBps: 10000, downloadUrl: '', patchSha256: '', patchSignature: '',
      patchBytes: 0, configText: defaultL1Config, notes: '', status: 'DRAFT',
    })
  }
}

async function savePatch() {
  if (!superAdmin.value || busy.value || !patchCanActivate(patchForm.clientType, patchForm.patchKind) && patchForm.status === 'ACTIVE') return
  busy.value = true
  try {
    const patchData = patchDraftData(patchForm)
    await api.prepareWrite('POST', '/ops/manage/patches/save', {
      body: {
        patchId: patchForm.patchId || undefined, clientType: patchForm.clientType, patchKind: patchForm.patchKind,
        ...patchData, patchVersion: patchForm.patchVersion, rolloutBps: patchForm.rolloutBps,
        notes: patchForm.notes, status: patchForm.status,
      },
      decode: v => v,
    }).run()
    showPatchForm.value = false; toast.success('热更新已保存')
    await loadAll()
  } catch (e) { toast.error(e instanceof SyntaxError ? 'L1 配置须为合法 JSON（仅支持 homeAnnouncement / showPromoBanner）' : readableError(e)) }
  finally { busy.value = false }
}

function askBatchPatches(action: 'ACTIVATE' | 'DISABLE' | 'DELETE', ids = pickedPatch.value) {
  if (!superAdmin.value || !ids.length || action === 'ACTIVATE' &&
    !ids.every(id => patches.value.some(row => row.patchId === id && patchCanActivate(row.clientType, row.patchKind)))) return
  const label = { ACTIVATE: '启用热更新', DISABLE: '停用热更新', DELETE: '删除热更新' }[action]
  confirmBox.value = {
    title: label,
    message: `确认对已选的 ${ids.length} 条热更新记录执行「${label}」？`,
    danger: action === 'DELETE',
    run: async () => {
      const res = await api.prepareWrite('POST', '/ops/manage/patches/batch', {
        body: { patchIds: ids, action }, decode: v => v as { affected: number | string },
      }).run()
      toast.success(`已处理 ${res.affected} 条热更新记录`)
      await loadAll()
    },
  }
}

async function runConfirm() {
  if (!confirmBox.value || busy.value) return
  const work = confirmBox.value.run
  busy.value = true
  try { await work(); confirmBox.value = null }
  catch (e) { toast.error(readableError(e)) }
  finally { busy.value = false }
}

function changePool(origins: string[], action: string) {
  const b = display.value?.pool
  if (!b) return
  prepare('/ops/publishing/domains', { expected: b.revision, seq: b.seq, draft: false, value: { origins } }, action)
}

function toggleRel(id: string) {
  pickedRel.value = pickedRel.value.includes(id) ? pickedRel.value.filter(x => x !== id) : [...pickedRel.value, id]
}
function togglePatch(id: string) {
  pickedPatch.value = pickedPatch.value.includes(id) ? pickedPatch.value.filter(x => x !== id) : [...pickedPatch.value, id]
}

onMounted(loadAll)
</script>

<template>
  <main class="ui-page">
    <header class="ui-page-head">
      <h1>更新与热修复</h1>
      <div class="ui-toolbar">
        <div class="ui-segmented" role="tablist">
          <button type="button" :class="{ 'is-active': tab === 'releases' }" @click="tab = 'releases'">普通 / 强制更新</button>
          <button type="button" :class="{ 'is-active': tab === 'patches' }" @click="tab = 'patches'">热更新 / 热修复</button>
          <button type="button" :class="{ 'is-active': tab === 'domains' }" @click="tab = 'domains'">分享域名</button>
        </div>
        <button class="ui-btn" :disabled="busy || deskBusy" @click="loadAll">刷新</button>
      </div>
    </header>

    <p v-if="busy || deskBusy" class="ui-skeleton">加载中…</p>
    <p v-if="error || deskError" role="alert" class="ui-error">{{ error || deskError }}</p>
    <p v-if="deskNotice" role="status" class="ui-status">{{ deskNotice }}</p>

    <template v-if="tab === 'releases'">
      <div v-if="superAdmin" class="ui-filter-bar">
        <button class="ui-btn ui-btn--primary" @click="editRelease()">+ 新增版本包</button>
        <div v-if="pickedRel.length" class="ui-toolbar">
          <span class="ui-badge ui-badge--accent">已选 {{ pickedRel.length }}</span>
          <button class="ui-btn" :disabled="busy" @click="askBatchReleases('DISABLE')">批量停用</button>
          <button class="ui-btn ui-btn--danger" :disabled="busy" @click="askBatchReleases('DELETE')">批量删除</button>
        </div>
      </div>

      <div v-if="releases.length" class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th v-if="superAdmin" class="dv-chk"></th><th>平台</th><th>版本</th><th>类型</th><th>灰度</th><th>状态</th><th>更新时间</th><th v-if="superAdmin">操作</th></tr></thead>
          <tbody>
            <tr v-for="r in releases" :key="r.releaseId">
              <td v-if="superAdmin" class="dv-chk"><input type="checkbox" :checked="pickedRel.includes(r.releaseId)" @change="toggleRel(r.releaseId)" /></td>
              <td>{{ platforms[r.clientType] }}</td>
              <td><strong>{{ r.versionName }}</strong> ({{ r.versionCode }})</td>
              <td><span class="ui-badge" :class="r.updateMode === 'MANDATORY' ? 'ui-badge--warn' : 'ui-badge--accent'">{{ r.updateMode === 'MANDATORY' ? '强更 ≥ ' + r.minimumCode : '普通更新' }}</span></td>
              <td>{{ r.rolloutBps / 100 }}%</td>
              <td><span class="ui-badge" :class="r.status === 'ACTIVE' ? 'ui-badge--ok' : ''">{{ r.status === 'ACTIVE' ? '生效中' : r.status === 'DRAFT' ? '草稿' : '已停用' }}</span></td>
              <td>{{ r.updatedAt.slice(0, 16).replace('T', ' ') }}</td>
              <td v-if="superAdmin" class="dv-ops">
                <button class="ui-btn--link" @click="editRelease(r)">编辑</button>
                <button v-if="r.status !== 'ACTIVE' && releaseCanActivate(r.clientType, r.updateMode)" class="ui-btn--link" @click="askBatchReleases('ACTIVATE', [r.releaseId])">启用</button>
                <button v-else-if="r.status === 'ACTIVE'" class="ui-btn--link" @click="askBatchReleases('DISABLE', [r.releaseId])">停用</button>
                <button class="ui-btn--link-danger" @click="askBatchReleases('DELETE', [r.releaseId])">删除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!busy" class="ui-empty">暂无版本包记录</p>
    </template>

    <template v-else-if="tab === 'patches'">
      <div v-if="superAdmin" class="ui-filter-bar">
        <button class="ui-btn ui-btn--primary" @click="editPatch()">+ 新增热更新</button>
        <div v-if="pickedPatch.length" class="ui-toolbar">
          <span class="ui-badge ui-badge--accent">已选 {{ pickedPatch.length }}</span>
          <button class="ui-btn" :disabled="busy" @click="askBatchPatches('DISABLE')">批量停用</button>
          <button class="ui-btn ui-btn--danger" :disabled="busy" @click="askBatchPatches('DELETE')">批量删除</button>
        </div>
      </div>

      <div v-if="patches.length" class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th v-if="superAdmin" class="dv-chk"></th><th>层级</th><th>基准版</th><th>补丁版</th><th>灰度</th><th>状态</th><th>说明</th><th v-if="superAdmin">操作</th></tr></thead>
          <tbody>
            <tr v-for="p in patches" :key="p.patchId">
              <td v-if="superAdmin" class="dv-chk"><input type="checkbox" :checked="pickedPatch.includes(p.patchId)" @change="togglePatch(p.patchId)" /></td>
              <td><span class="ui-badge ui-badge--accent">{{ p.patchKind === 'CONFIG' ? 'L1 远程配置' : 'L2 原生补丁' }}</span></td>
              <td>{{ p.patchKind === 'NATIVE_PATCH' ? 'Build ' + p.baseVersionCode : '全局' }}</td>
              <td><strong>#{{ p.patchVersion }}</strong></td>
              <td>{{ p.rolloutBps / 100 }}%</td>
              <td><span class="ui-badge" :class="p.status === 'ACTIVE' ? 'ui-badge--ok' : ''">{{ p.status === 'ACTIVE' ? '生效中' : p.status === 'DRAFT' ? '草稿' : '已停用' }}</span></td>
              <td>{{ p.notes }}</td>
              <td v-if="superAdmin" class="dv-ops">
                <button class="ui-btn--link" @click="editPatch(p)">编辑</button>
                <button v-if="p.status !== 'ACTIVE' && patchCanActivate(p.clientType, p.patchKind)" class="ui-btn--link" @click="askBatchPatches('ACTIVATE', [p.patchId])">启用</button>
                <button v-else-if="p.status === 'ACTIVE'" class="ui-btn--link" @click="askBatchPatches('DISABLE', [p.patchId])">停用</button>
                <button class="ui-btn--link-danger" @click="askBatchPatches('DELETE', [p.patchId])">删除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!busy" class="ui-empty">暂无热更新记录</p>
    </template>

    <section v-else-if="display" class="ui-panel">
      <h2>分享域名池</h2>
      <div v-if="write" class="ui-toolbar">
        <select v-model="addHost" aria-label="可用域名" class="ui-input">
          <option value="">选择已核验域名</option>
          <option v-for="h in available" :key="h.host" :value="h.host">{{ h.host }} · {{ health[h.state] }}</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="deskBusy || !addHost || pool.length >= 8 || statusOf(pool[0] ?? addHost) !== 'HEALTHY'"
          @click="changePool([...pool, addHost], '添加 ' + addHost)">添加</button>
      </div>
      <p v-if="!display.owned.length" class="ui-empty dv-gap">未配置自有分享域名</p>
      <div v-if="pool.length" class="ui-table-wrap dv-gap">
        <table class="ui-table">
          <thead><tr><th>角色</th><th>域名</th><th>状态</th><th v-if="write">操作</th></tr></thead>
          <tbody>
            <tr v-for="(host, i) in pool" :key="host">
              <td>{{ i ? '备用 ' + i : '主域名' }}</td><td>{{ host }}</td><td>{{ health[statusOf(host) ?? 'NOT_VERIFIABLE'] }}</td>
              <td v-if="write" class="dv-ops">
                <button v-if="i" class="ui-btn--link" :disabled="deskBusy || statusOf(host) !== 'HEALTHY'" @click="changePool([host, ...pool.filter(h => h !== host)], '切换主域名')">设为主域名</button>
                <button class="ui-btn--link-danger" :disabled="deskBusy" @click="changePool(pool.filter(h => h !== host), '移除 ' + host)">移除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <UiDrawer :open="showRelForm" :title="relForm.releaseId ? '编辑版本包' : '新增版本包'" @close="showRelForm = false">
      <form id="rel-form" class="dv-form" @submit.prevent="saveRelease">
        <label>平台<select v-model="relForm.clientType" class="ui-input" @change="constrainRelease"><option v-for="(n, k) in platforms" :key="k" :value="k">{{ n }}</option></select></label>
        <label>更新类型<select v-model="relForm.updateMode" class="ui-input" @change="constrainRelease"><option value="OPTIONAL">普通更新</option><option value="MANDATORY">强制更新（草稿）</option></select></label>
        <label>版本号<input v-model.trim="relForm.versionName" class="ui-input" required maxlength="31" placeholder="1.0.1" /></label>
        <label>版本码<input v-model.number="relForm.versionCode" type="number" min="1" class="ui-input" required /></label>
        <label v-if="relForm.updateMode === 'MANDATORY'">最低版本码<input v-model.number="relForm.minimumCode" type="number" min="1" :max="relForm.versionCode" class="ui-input" required /></label>
        <label v-else>灰度（万分比）<input v-model.number="relForm.rolloutBps" type="number" min="0" max="10000" class="ui-input" required /></label>
        <label>状态<select v-model="relForm.status" class="ui-input"><option value="DRAFT">草稿</option><option v-if="releaseCanActivate(relForm.clientType, relForm.updateMode)" value="ACTIVE">立即生效</option><option value="DISABLED">停用</option></select></label>
        <label>APK 下载地址（HTTPS）<input v-model.trim="relForm.downloadUrl" class="ui-input" placeholder="https://club.idcgov.cn/releases/android/..." /></label>
        <label>APK SHA-256<input v-model.trim="relForm.apkSha256" class="ui-input" maxlength="64" placeholder="64 位小写十六进制" /></label>
        <label>安装包大小（字节）<input v-model.number="relForm.apkBytes" type="number" min="0" class="ui-input" /></label>
        <label>更新说明<textarea v-model.trim="relForm.notes" class="ui-input" maxlength="600" required /></label>
      </form>
      <template #footer>
        <button type="button" class="ui-btn" :disabled="busy" @click="showRelForm = false">取消</button>
        <button type="submit" form="rel-form" class="ui-btn ui-btn--primary" :disabled="busy">保存</button>
      </template>
    </UiDrawer>

    <UiDrawer :open="showPatchForm" :title="patchForm.patchId ? '编辑热更新' : '新增热更新'" @close="showPatchForm = false">
      <form id="patch-form" class="dv-form" @submit.prevent="savePatch">
        <label>平台<select v-model="patchForm.clientType" class="ui-input" @change="constrainPatch"><option v-for="(n, k) in platforms" :key="k" :value="k">{{ n }}</option></select></label>
        <label>层级<select v-model="patchForm.patchKind" class="ui-input" @change="constrainPatch"><option value="CONFIG">L1 远程配置</option><option value="NATIVE_PATCH">L2 原生补丁（草稿）</option></select></label>
        <label v-if="patchForm.patchKind === 'NATIVE_PATCH'">目标基准版本码<input v-model.number="patchForm.baseVersionCode" type="number" min="1" class="ui-input" required /></label>
        <label>补丁版本号<input v-model.number="patchForm.patchVersion" type="number" min="1" class="ui-input" required /></label>
        <label>灰度（万分比）<input v-model.number="patchForm.rolloutBps" type="number" min="0" max="10000" class="ui-input" required /></label>
        <label>状态<select v-model="patchForm.status" class="ui-input"><option value="DRAFT">草稿</option><option v-if="patchCanActivate(patchForm.clientType, patchForm.patchKind)" value="ACTIVE">立即生效</option><option value="DISABLED">停用</option></select></label>
        <template v-if="patchForm.patchKind === 'NATIVE_PATCH'">
          <label>补丁 URL（HTTPS）<input v-model.trim="patchForm.downloadUrl" class="ui-input" required /></label>
          <label>补丁 SHA-256<input v-model.trim="patchForm.patchSha256" class="ui-input" maxlength="64" required /></label>
          <label>RSA 签名（可选）<input v-model.trim="patchForm.patchSignature" class="ui-input" maxlength="512" /></label>
          <label>字节数<input v-model.number="patchForm.patchBytes" type="number" min="0" class="ui-input" /></label>
        </template>
        <label v-else>配置 JSON<textarea v-model="patchForm.configText" class="ui-input" rows="5" /></label>
        <label>说明<input v-model.trim="patchForm.notes" class="ui-input" maxlength="600" required /></label>
      </form>
      <template #footer>
        <button type="button" class="ui-btn" :disabled="busy" @click="showPatchForm = false">取消</button>
        <button type="submit" form="patch-form" class="ui-btn ui-btn--primary" :disabled="busy">保存</button>
      </template>
    </UiDrawer>

    <UiModal
      :open="!!confirmBox"
      :title="confirmBox?.title ?? ''"
      :message="confirmBox?.message ?? ''"
      :danger="confirmBox?.danger"
      :busy="busy"
      @cancel="confirmBox = null"
      @confirm="runConfirm"
    />
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm = null" @confirm="commit($event, loadAll)" />
  </main>
</template>

<style scoped>
.dv-form{display:grid;gap:14px}
.dv-form label{display:grid;gap:6px;font-size:13px;color:var(--ui-text-secondary)}
.dv-form .ui-input{width:100%}
.dv-chk{width:38px}
.dv-ops{display:flex;gap:4px;white-space:nowrap}
.dv-gap{margin-top:14px}
</style>
