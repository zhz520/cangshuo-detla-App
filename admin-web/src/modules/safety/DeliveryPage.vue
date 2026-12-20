<script setup lang="ts">
import ArtCheck from '../../components/art/ArtCheck.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDialog from '../../components/art/ArtDialog.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import { computed, onMounted, reactive, ref, shallowRef } from 'vue'
import { ElMessage } from 'element-plus'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import DeliveryEditors from './DeliveryEditors.vue'
import { patchDraft, releaseDraft } from './deliveryDraft'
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
const tableSize = ref<'small' | 'default' | 'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const busy = ref(false), error = ref('')
const releases = shallowRef<ReleaseRow[]>([]), patches = shallowRef<PatchRow[]>([])
const display = ref<ReturnType<typeof domains>>(), addHost = ref('')
const pickedRel = ref<string[]>([]), pickedPatch = ref<string[]>([])
const confirmBox = ref<{ title: string; message: string; danger?: boolean; run: () => Promise<void> } | null>(null)
const confirmOpen = computed({
  get: () => Boolean(confirmBox.value),
  set: (v: boolean) => { if (!v && !busy.value) confirmBox.value = null },
})

const relForm = reactive(releaseDraft())
const patchForm = reactive(patchDraft())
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
    showRelForm.value = false; ElMessage.success('版本包已保存')
    await loadAll()
  } catch (e) { ElMessage.error(readableError(e)) }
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
      ElMessage.success(`已处理 ${res.affected} 条版本记录`)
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
    showPatchForm.value = false; ElMessage.success('热更新已保存')
    await loadAll()
  } catch (e) { ElMessage.error(e instanceof SyntaxError ? 'L1 配置须为合法 JSON（仅支持 homeAnnouncement / showPromoBanner）' : readableError(e)) }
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
      ElMessage.success(`已处理 ${res.affected} 条热更新记录`)
      await loadAll()
    },
  }
}

async function runConfirm() {
  if (!confirmBox.value || busy.value) return
  const work = confirmBox.value.run
  busy.value = true
  try { await work(); confirmBox.value = null }
  catch (e) { ElMessage.error(readableError(e)) }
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
        <ArtButton class="ui-btn" :disabled="busy || deskBusy" @click="loadAll">刷新</ArtButton>
      </div>
    </header>
    <ElTabs v-model="tab">
      <ElTabPane name="releases" label="普通 / 强制更新" />
      <ElTabPane name="patches" label="热更新 / 热修复" />
      <ElTabPane name="domains" label="分享域名" />
    </ElTabs>

    <ArtLoading v-if="busy || deskBusy" />
    <p v-if="error || deskError" role="alert" class="ui-error">{{ error || deskError }}</p>
    <p v-if="deskNotice" role="status" class="ui-status">{{ deskNotice }}</p>

    <template v-if="tab === 'releases'">
      <div class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="安装包版本"
          :show-add="superAdmin"
          :show-delete="superAdmin"
          :searchable="false"
          :selected-count="pickedRel.length"
          :loading="busy"
          @add="editRelease()"
          @delete="askBatchReleases('DELETE')"
          @clear-selection="pickedRel = []"
          @refresh="loadAll"
        >
          <template #left>
            <ArtButton v-if="superAdmin && pickedRel.length" size="small" :disabled="busy" @click="askBatchReleases('DISABLE')">批量停用</ArtButton>
          </template>
        </ArtTableHeader>
        <ArtTable v-if="releases.length" :data="releases" row-key="releaseId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
          <ElTableColumn v-if="superAdmin" width="48">
            <template #default="{ row: r }"><ArtCheck><input type="checkbox" :checked="pickedRel.includes(r.releaseId)" @change="toggleRel(r.releaseId)" :aria-label="'选择版本 ' + r.versionName" /></ArtCheck></template>
          </ElTableColumn>
          <ElTableColumn label="平台" min-width="138">
            <template #default="{ row: r }: { row: ReleaseRow }">{{ platforms[r.clientType] }}</template>
          </ElTableColumn>
          <ElTableColumn label="版本" min-width="138">
            <template #default="{ row: r }"><strong>{{ r.versionName }}</strong> ({{ r.versionCode }})</template>
          </ElTableColumn>
          <ElTableColumn label="类型" min-width="138">
            <template #default="{ row: r }"><ElTag disable-transitions class="ui-badge" :class="r.updateMode === 'MANDATORY' ? 'ui-badge--warn' : 'ui-badge--accent'">{{ r.updateMode === 'MANDATORY' ? '强更 ≥ ' + r.minimumCode : '普通更新' }}</ElTag></template>
          </ElTableColumn>
          <ElTableColumn label="灰度" min-width="138">
            <template #default="{ row: r }">{{ r.rolloutBps / 100 }}%</template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row: r }"><ElTag disable-transitions class="ui-badge" :class="r.status === 'ACTIVE' ? 'ui-badge--ok' : ''">{{ r.status === 'ACTIVE' ? '生效中' : r.status === 'DRAFT' ? '草稿' : '已停用' }}</ElTag></template>
          </ElTableColumn>
          <ElTableColumn label="更新时间" min-width="165">
            <template #default="{ row: r }">{{ r.updatedAt.slice(0, 16).replace('T', ' ') }}</template>
          </ElTableColumn>
          <ElTableColumn v-if="superAdmin" label="操作" min-width="250">
            <template #default="{ row: r }">
              <ArtButton type="primary" link class="ui-btn--link" @click="editRelease(r)">编辑</ArtButton>
              <ArtButton type="primary" link v-if="r.status !== 'ACTIVE' && releaseCanActivate(r.clientType, r.updateMode)" class="ui-btn--link" @click="askBatchReleases('ACTIVATE', [r.releaseId])">启用</ArtButton>
              <ArtButton type="primary" link v-else-if="r.status === 'ACTIVE'" class="ui-btn--link" @click="askBatchReleases('DISABLE', [r.releaseId])">停用</ArtButton>
              <ArtButton type="danger" link class="ui-btn--link-danger" @click="askBatchReleases('DELETE', [r.releaseId])">删除</ArtButton>
            </template>
          </ElTableColumn>
        </ArtTable>
        <ElEmpty v-else-if="!busy" class="ui-empty" :image-size="82"><template #description>暂无版本包记录</template></ElEmpty>
      </div>
    </template>

    <template v-else-if="tab === 'patches'">
      <div class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="热更新 / 热修复"
          :show-add="superAdmin"
          :show-delete="superAdmin"
          :searchable="false"
          :selected-count="pickedPatch.length"
          :loading="busy"
          @add="editPatch()"
          @delete="askBatchPatches('DELETE')"
          @clear-selection="pickedPatch = []"
          @refresh="loadAll"
        >
          <template #left>
            <ArtButton v-if="superAdmin && pickedPatch.length" size="small" :disabled="busy" @click="askBatchPatches('DISABLE')">批量停用</ArtButton>
          </template>
        </ArtTableHeader>
        <ArtTable v-if="patches.length" :data="patches" row-key="patchId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
          <ElTableColumn v-if="superAdmin" width="48">
            <template #default="{ row: p }"><ArtCheck><input type="checkbox" :checked="pickedPatch.includes(p.patchId)" @change="togglePatch(p.patchId)" :aria-label="'选择补丁 ' + p.patchVersion" /></ArtCheck></template>
          </ElTableColumn>
          <ElTableColumn label="层级" min-width="138">
            <template #default="{ row: p }"><ElTag disable-transitions class="ui-badge ui-badge--accent">{{ p.patchKind === 'CONFIG' ? 'L1 远程配置' : 'L2 原生补丁' }}</ElTag></template>
          </ElTableColumn>
          <ElTableColumn label="基准版" min-width="138">
            <template #default="{ row: p }">{{ p.patchKind === 'NATIVE_PATCH' ? 'Build ' + p.baseVersionCode : '全局' }}</template>
          </ElTableColumn>
          <ElTableColumn label="补丁版" min-width="138">
            <template #default="{ row: p }"><strong>#{{ p.patchVersion }}</strong></template>
          </ElTableColumn>
          <ElTableColumn label="灰度" min-width="138">
            <template #default="{ row: p }">{{ p.rolloutBps / 100 }}%</template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row: p }"><ElTag disable-transitions class="ui-badge" :class="p.status === 'ACTIVE' ? 'ui-badge--ok' : ''">{{ p.status === 'ACTIVE' ? '生效中' : p.status === 'DRAFT' ? '草稿' : '已停用' }}</ElTag></template>
          </ElTableColumn>
          <ElTableColumn label="说明" min-width="210">
            <template #default="{ row: p }">{{ p.notes }}</template>
          </ElTableColumn>
          <ElTableColumn v-if="superAdmin" label="操作" min-width="250">
            <template #default="{ row: p }">
              <ArtButton type="primary" link class="ui-btn--link" @click="editPatch(p)">编辑</ArtButton>
              <ArtButton type="primary" link v-if="p.status !== 'ACTIVE' && patchCanActivate(p.clientType, p.patchKind)" class="ui-btn--link" @click="askBatchPatches('ACTIVATE', [p.patchId])">启用</ArtButton>
              <ArtButton type="primary" link v-else-if="p.status === 'ACTIVE'" class="ui-btn--link" @click="askBatchPatches('DISABLE', [p.patchId])">停用</ArtButton>
              <ArtButton type="danger" link class="ui-btn--link-danger" @click="askBatchPatches('DELETE', [p.patchId])">删除</ArtButton>
            </template>
          </ElTableColumn>
        </ArtTable>
        <ElEmpty v-else-if="!busy" class="ui-empty" :image-size="82"><template #description>暂无热更新记录</template></ElEmpty>
      </div>
    </template>

    <ArtCard as="section" v-else-if="display" class="ui-panel">
      <h2>分享域名池</h2>
      <div v-if="write" class="ui-toolbar">
        <ElSelect v-model="addHost" aria-label="可用域名" class="art-choice" :empty-values="[null, undefined]" :teleported="false">
          <ElOption value="" label="选择已核验域名" />
          <ElOption v-for="h in available" :key="h.host" :value="h.host" :label="(h.host) + ' · ' + (health[h.state])" />
        </ElSelect>
        <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="deskBusy || !addHost || pool.length >= 8 || statusOf(pool[0] ?? addHost) !== 'HEALTHY'"
          @click="changePool([...pool, addHost], '添加 ' + addHost)">添加</ArtButton>
      </div>
      <ElEmpty v-if="!display.owned.length" class="ui-empty dv-gap" :image-size="82"><template #description>未配置自有分享域名</template></ElEmpty>
      <div v-if="pool.length" class="ui-table-wrap dv-gap">
        <ArtTable :data="pool" :row-key="(host: string) => host">
          <ElTableColumn label="角色" min-width="138">
            <template #default="{ row: host, $index: i }">{{ i ? '备用 ' + i : '主域名' }}</template>
          </ElTableColumn>
          <ElTableColumn label="域名" min-width="138">
            <template #default="{ row: host, $index: i }">{{ host }}</template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row: host, $index: i }">{{ health[statusOf(host) ?? 'NOT_VERIFIABLE'] }}</template>
          </ElTableColumn>
          <ElTableColumn v-if="write" label="操作" min-width="250">
            <template #default="{ row: host, $index: i }">
              <ArtButton type="primary" link v-if="i" class="ui-btn--link" :disabled="deskBusy || statusOf(host) !== 'HEALTHY'" @click="changePool([host, ...pool.filter(h => h !== host)], '切换主域名')">设为主域名</ArtButton>
              <ArtButton type="danger" link class="ui-btn--link-danger" :disabled="deskBusy" @click="changePool(pool.filter(h => h !== host), '移除 ' + host)">移除</ArtButton>
            </template>
          </ElTableColumn>
        </ArtTable>
      </div>
    </ArtCard>

    <DeliveryEditors v-model:show-rel-form="showRelForm" v-model:show-patch-form="showPatchForm"
      :busy="busy" :rel-form="relForm" :patch-form="patchForm"
      @constrain-release="constrainRelease" @constrain-patch="constrainPatch"
      @save-release="saveRelease" @save-patch="savePatch" />
    <ArtDialog
      v-model="confirmOpen"
      :title="confirmBox?.title ?? ''"
      width="420px"
      :close-on-click-modal="false"
      :close-on-press-escape="!busy"
      :show-close="!busy"
      destroy-on-close
    >
      <p style="margin: 0; line-height: 1.6">{{ confirmBox?.message }}</p>
      <template #footer>
        <ArtButton :disabled="busy" @click="confirmBox = null">取消</ArtButton>
        <ArtButton :type="confirmBox?.danger ? 'danger' : 'primary'" :loading="busy" @click="runConfirm">确认</ArtButton>
      </template>
    </ArtDialog>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm = null" @confirm="commit($event, loadAll)" />
  </main>
</template>

<style scoped>
.dv-chk{width:38px}
.dv-ops{display:flex;gap:4px;white-space:nowrap}
.dv-gap{margin-top:14px}
</style>
