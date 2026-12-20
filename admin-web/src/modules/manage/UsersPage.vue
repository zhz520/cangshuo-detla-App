<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDialog from '../../components/art/ArtDialog.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, Refresh, Search, View } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { mainlandPhone, readableError } from '../../core/api.ts'
import { isOrdinaryStatus, combinesStatusAndReset } from './accountEdit.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'

interface ClubOpt { clubId: string; clubName: string }
interface UserRow {
  userId: string; shortId: string; phone: string; status: string; ageStatus: string
  lastClubId: string; clubCount: string; activeSessions: string; oauthProviders: string; createdAt: string
}
interface UserDetail {
  userId: string; shortId: string; phone: string; status: string; ageStatus: string; note: string; createdAt: string
  realOrderCount: number; demoOrderCount: number
  clubs: Array<{ clubId: string; clubName: string; nickname: string; status: string; wealthLevel: number; gloryPoints: number }>
  staffRoles: Array<{ clubName: string; staffName: string; staffStatus: string; dutyStatus: string }>
  talents: Array<{ clubName: string; stageNickname: string; auditStatus: string; dutyStatus: string }>
  sessions: Array<{ sessionId: string; clientType: string; loginMethod: string; loginAt: string; expiresAt: string }>
}

const optionalColumns = ['手机号', '实名', '加店', '在线', '三方登录', '注册时间']
const tableSize = ref<'default'|'small'|'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const visible = ref([...optionalColumns])
const { api, session, can, navigate } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const showSearch = ref(true)
const loading = ref(false)
const listError = ref('')
const table = ref<{ clearSelection(): void }>()
const saving = ref(false)
const clubs = shallowRef<ClubOpt[]>([])
const filters = reactive({ q: '', status: '', ageStatus: '', clubId: '' })
const page = ref(1), size = ref(20), total = ref(0)
const items = shallowRef<UserRow[]>([])
const picked = ref<UserRow[]>([])
const showClosureLink = ref(false)
const canPhoneLookup = computed(() => superAdmin.value && can('A3-B.read') && can('A3-B.write'))
let ctrl: AbortController | undefined

const dialogOpen = ref(false)
const form = reactive({ userId: '', phone: '', shortId: '', password: '', currentPassword: '', status: 'ACTIVE', originalStatus: 'ACTIVE' })
const combinedChange = computed(() => combinesStatusAndReset(!!form.userId, form.originalStatus, form.status, !!form.password))

const detailOpen = ref(false)
const detailLoading = ref(false)
const detail = shallowRef<UserDetail | null>(null)
const detailError = ref('')
const selectedUser = shallowRef<UserRow>()
let detailCtrl: AbortController | undefined

const statusLabel: Record<string, string> = { ACTIVE: '正常', FROZEN: '已冻结', PLAT_PAUSED: '平台限制', PLAT_BANNED: '平台封禁', DELETED: '已注销' }
const ageLabel: Record<string, string> = { UNKNOWN: '未认证', MINOR: '未成年', ADULT_VERIFIED: '已成年' }

async function loadClubs() {
  if (!session.value) return
  try {
    const res = await api.get('/ops/manage/clubs', { query: { page: 1, size: 100 }, decode: v => v as { items: ClubOpt[] } })
    clubs.value = res.items.map(c => ({ clubId: String(c.clubId), clubName: c.clubName }))
  } catch { /* ignore */ }
}

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true; picked.value = []
  listError.value = ''
  items.value = []
  try {
    if (!session.value || !can('A1.read')) return
    const q = filters.q.trim()
    if (mainlandPhone.test(q)) {
      filters.q = ''
      listError.value = canPhoneLookup.value ? '本页仅查询短 ID 或用户 ID，查手机号请点击「手机号安全查询」' : '本页仅查询短 ID 或用户 ID'
      return
    }
    if (!/^[0-9]{0,19}$/.test(q)) { listError.value = '短 ID 或用户 ID 只能包含数字'; return }
    const query: Record<string, string | number> = { q, status: filters.status, ageStatus: filters.ageStatus, page: page.value, size: size.value }
    if (filters.clubId) query.clubId = filters.clubId
    const res = await api.get('/ops/manage/users', {
      query, decode: v => v as { items: UserRow[]; total?: string | number }, signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(u => ({ ...u, userId: String(u.userId) }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { q: '', status: '', ageStatus: '', clubId: '' })
  page.value = 1; void load()
}

function clearForm() {
  dialogOpen.value = false
  Object.assign(form, { userId: '', phone: '', shortId: '', password: '', currentPassword: '', status: 'ACTIVE', originalStatus: 'ACTIVE' })
}

function openCreate() { clearForm(); dialogOpen.value = true }
function openEdit(u: UserRow) {
  if (!isOrdinaryStatus(u.status)) return
  clearForm()
  Object.assign(form, { userId: u.userId, shortId: u.shortId, status: u.status, originalStatus: u.status })
  dialogOpen.value = true
}

async function openDetail(u: UserRow) {
  if (!can('A1.read')) return
  detailCtrl?.abort()
  const signal = (detailCtrl = new AbortController()).signal
  selectedUser.value = u
  detailOpen.value = true; detailLoading.value = true; detail.value = null
  detailError.value = ''
  try {
    const data = await api.get('/ops/manage/users/detail', { query: { userId: u.userId }, signal, decode: v => v as UserDetail })
    if (String(data.userId) !== u.userId) throw new TypeError()
    if (!signal.aborted) detail.value = data
  } catch (e) { if (!signal.aborted) detailError.value = readableError(e) }
  finally { if (!signal.aborted) detailLoading.value = false }
}

watch(detailOpen, open => {
  if (open) return
  detailCtrl?.abort()
  selectedUser.value = undefined
  detail.value = null
})

async function submitUser() {
  if (!superAdmin.value || saving.value) return
  if (combinedChange.value) { ElMessage.error('请分别提交状态修改和密码重置'); return }
  const editing = !!form.userId
  if (!editing && !mainlandPhone.test(form.phone.trim())) { ElMessage.error('请输入 11 位手机号'); return }
  const bytes = new TextEncoder().encode(form.password).length
  const protectedChange = !editing || bytes > 0
  if (protectedChange && (bytes < 8 || bytes > 72)) { ElMessage.error('目标账号密码须为 8–72 字节'); return }
  if (protectedChange && !form.currentPassword) { ElMessage.error('请输入当前管理员密码以确认'); return }
  if (!editing && form.shortId.trim() && !/^[0-9]{7,8}$/.test(form.shortId.trim())) { ElMessage.error('短 ID 须为 7~8 位数字'); return }
  saving.value = true
  const currentPassword = protectedChange ? form.currentPassword : undefined
  try {
    const body: Record<string, string> = { status: form.status }
    if (editing) body.userId = form.userId
    else {
      body.phone = form.phone.trim()
      if (form.shortId.trim()) body.shortId = form.shortId.trim()
    }
    if (form.password) body.password = form.password
    form.password = ''; form.currentPassword = ''
    const res = await api.prepareWrite('POST', '/ops/manage/users/save', {
      body, decode: v => v as { shortId: string; created: boolean },
    }).run(undefined, currentPassword)
    clearForm()
    ElMessage.success(res.created ? `已新增用户（短 ID ${res.shortId}）` : '用户信息已更新')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'FREEZE' | 'UNFREEZE' | 'REVOKE_SESSIONS', rows = picked.value) {
  const ids = rows.filter(r => r.status !== 'DELETED').map(r => r.userId)
  if (!superAdmin.value || !ids.length) return
  const labels = { FREEZE: '冻结账号', UNFREEZE: '解冻账号', REVOKE_SESSIONS: '踢下线' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${ids.length} 位用户执行「${labels[action]}」？`, labels[action], { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/users/batch', {
      body: { userIds: ids, action }, decode: v => v as { affected: number | string },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function askClosure(rows = picked.value) {
  const ids = rows.filter(r => r.status !== 'DELETED').map(r => r.userId)
  if (!superAdmin.value || !ids.length) return
  try {
    await ElMessageBox.confirm(`仅核查已选 ${ids.length} 位用户的注销资格，不会直接删除数据。`, '核查注销资格', { type: 'info' })
    const res = await api.prepareWrite('POST', '/ops/manage/users/delete', {
      body: { userIds: ids },
      decode: v => v as { closureRequired: number | string; alreadyClosed: number | string; protected: number | string; missing: number | string },
    }).run()
    showClosureLink.value = Number(res.closureRequired) > 0
    ElMessage.success(`需走注销流程 ${res.closureRequired} · 已关闭 ${res.alreadyClosed} · 受保护 ${res.protected} · 未找到 ${res.missing}`)
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => {
  clearForm(); detailOpen.value = false; showClosureLink.value = false; page.value = 1
  void loadClubs(); void load()
}, { immediate: true })
onBeforeUnmount(() => { ctrl?.abort(); detailCtrl?.abort(); clearForm() })
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-input v-model="filters.q" autocomplete="off" @clear="page = 1; load()" placeholder="短 ID / 用户 ID" clearable maxlength="19" style="width:180px" @keyup.enter="page = 1; load()" />
      <el-select v-model="filters.clubId" filterable placeholder="按俱乐部筛选" clearable style="width:180px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <template #more>
        <el-select v-model="filters.status" placeholder="账号状态" clearable style="width:130px" @change="page = 1; load()">
        <el-option v-for="(label, key) in statusLabel" :key="key" :label="label" :value="key" />
      </el-select>
      <el-select v-model="filters.ageStatus" placeholder="实名状态" clearable style="width:120px" @change="page = 1; load()">
        <el-option label="已成年" value="ADULT_VERIFIED" />
        <el-option label="未认证" value="UNKNOWN" />
        <el-option label="未成年" value="MINOR" />
      </el-select>
      </template>
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="page = 1; load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="resetFilters">重置</ArtButton>
      <ArtButton v-if="canPhoneLookup" @click="navigate('a3b.storefront', { query: { mode: 'users' } })">手机号安全查询</ArtButton>
      <ArtButton v-if="showClosureLink && can('A11.read')" type="warning" plain @click="navigate('a11.closures')">前往账号注销</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="用户列表"
        :error="listError"
        @clear-selection="table?.clearSelection()"
        :show-add="superAdmin"
        :show-edit="superAdmin"
        :selected-count="picked.length"
        :loading="loading"
        :show-search="showSearch"
        @add="openCreate"
        @edit="picked[0] && openEdit(picked[0])"
        @refresh="load()"
        @toggle-search="showSearch = !showSearch"
      >
        <template #left>
          <template v-if="superAdmin && picked.length">
            <ArtButton size="small" type="warning" plain @click="runBatch('FREEZE')">批量冻结</ArtButton>
            <ArtButton size="small" type="success" plain @click="runBatch('UNFREEZE')">批量解冻</ArtButton>
            <ArtButton size="small" plain @click="runBatch('REVOKE_SESSIONS')">踢下线</ArtButton>
            <ArtButton size="small" type="info" plain @click="askClosure()">核查注销资格</ArtButton>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: UserRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" :selectable="(r: UserRow) => r.status !== 'DELETED'" />
        <el-table-column v-if="visible.includes('手机号')" key="手机号" prop="phone" label="手机号" width="135">
          <template #default="{ row }"><strong>{{ row.phone || '未绑定' }}</strong></template>
        </el-table-column>
        <el-table-column label="短 ID" width="105">
          <template #default="{ row }">
            <ArtButton link type="primary" @click="openDetail(row)">{{ row.shortId }}</ArtButton>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : row.status === 'FROZEN' ? 'warning' : 'danger'" size="small">
              {{ statusLabel[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('实名')" key="实名" label="实名" width="90" align="center">
          <template #default="{ row }">{{ ageLabel[row.ageStatus] ?? row.ageStatus }}</template>
        </el-table-column>
        <el-table-column v-if="visible.includes('加店')" key="加店" prop="clubCount" label="加店" width="70" align="center" />
        <el-table-column v-if="visible.includes('在线')" key="在线" prop="activeSessions" label="在线" width="70" align="center" />
        <el-table-column v-if="visible.includes('三方登录')" key="三方登录" prop="oauthProviders" label="三方登录" min-width="100" />
        <el-table-column v-if="visible.includes('注册时间')" key="注册时间" label="注册时间" width="155">
          <template #default="{ row }">{{ row.createdAt.slice(0, 16).replace('T', ' ') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="View" @click="openDetail(row)">详情</ArtButton>
            <template v-if="superAdmin">
              <ArtButton v-if="isOrdinaryStatus(row.status)" link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
              <ArtButton v-if="row.status === 'ACTIVE'" link type="warning" size="small" @click="runBatch('FREEZE', [row])">冻结</ArtButton>
              <ArtButton v-else-if="row.status === 'FROZEN'" link type="success" size="small" @click="runBatch('UNFREEZE', [row])">解冻</ArtButton>
              <ArtButton v-if="row.status !== 'DELETED'" link type="info" size="small" @click="askClosure([row])">核查</ArtButton>
            </template>
          </template>
        </el-table-column>
      </ArtTable>

      <div v-if="!listError" class="art-pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :disabled="loading"
          :pager-count="5"
          :total="total"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @current-change="load()"
          @size-change="page = 1; load()"
        />
      </div>
    </ArtCard>

    <ArtDialog v-model="dialogOpen" @close="clearForm" :title="form.userId ? '编辑用户 · ' + form.shortId : '新增用户'" width="480px" destroy-on-close>
      <ArtForm label-width="116px" @submit.prevent="submitUser">
        <el-form-item v-if="!form.userId" label="手机号" required>
          <el-input v-model.trim="form.phone" maxlength="11" placeholder="11 位中国大陆手机号" />
        </el-form-item>
        <el-form-item v-if="!form.userId" label="短 ID（可选）">
          <el-input v-model.trim="form.shortId" maxlength="8" placeholder="7~8 位数字，留空自动生成" />
        </el-form-item>
        <el-form-item :label="form.userId ? '重置密码' : '初始密码'" :required="!form.userId">
          <el-input v-model="form.password" type="password" show-password autocomplete="new-password" placeholder="至少 8 位字符，留空不修改" />
        </el-form-item>
        <el-form-item v-if="!form.userId || form.password" label="当前管理员密码" required>
          <el-input v-model="form.currentPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="账号状态">
          <el-select v-model="form.status" style="width:100%">
            <el-option label="正常" value="ACTIVE" />
            <el-option label="已冻结" value="FROZEN" />
          </el-select>
        </el-form-item>
        <el-alert v-if="combinedChange" type="error" :closable="false" title="请分别提交状态修改和密码重置。" />
      </ArtForm>
      <template #footer>
        <ArtButton @click="clearForm">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" :disabled="combinedChange" @click="submitUser">保存</ArtButton>
      </template>
    </ArtDialog>

    <ArtDrawer v-model="detailOpen" title="用户详情" size="560px">
      <ArtLoading v-if="detailLoading" />
      <div v-else-if="detailError" class="ui-error" role="alert">
        {{ detailError }} <ArtButton type="primary" link class="ui-btn ui-btn--link" @click="selectedUser && openDetail(selectedUser)">重试</ArtButton>
      </div>
      <div v-else>
        <template v-if="detail">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="用户 ID">{{ detail.userId }}</el-descriptions-item>
            <el-descriptions-item label="短 ID">{{ detail.shortId }}</el-descriptions-item>
            <el-descriptions-item label="手机号">{{ detail.phone || '未绑定' }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusLabel[detail.status] ?? detail.status }}</el-descriptions-item>
            <el-descriptions-item label="实名">{{ ageLabel[detail.ageStatus] ?? detail.ageStatus }}</el-descriptions-item>
            <el-descriptions-item label="订单数">真实 {{ detail.realOrderCount }} / 体验 {{ detail.demoOrderCount }}</el-descriptions-item>
          </el-descriptions>

          <h4 style="margin:16px 0 8px">加入的俱乐部 ({{ detail.clubs.length }})</h4>
          <ArtTable :data="detail.clubs" border size="small">
            <el-table-column prop="clubName" label="俱乐部" />
            <el-table-column prop="nickname" label="店内昵称" />
            <el-table-column prop="wealthLevel" label="Lv" width="55" align="center" />
            <el-table-column prop="status" label="状态" width="85" align="center" />
          </ArtTable>

          <h4 v-if="detail.staffRoles.length" style="margin:16px 0 8px">员工/客服身份</h4>
          <ArtTable v-if="detail.staffRoles.length" :data="detail.staffRoles" border size="small">
            <el-table-column prop="clubName" label="俱乐部" />
            <el-table-column prop="staffName" label="昵称" />
            <el-table-column prop="staffStatus" label="状态" width="85" />
          </ArtTable>

          <h4 v-if="detail.talents.length" style="margin:16px 0 8px">达人身份</h4>
          <ArtTable v-if="detail.talents.length" :data="detail.talents" border size="small">
            <el-table-column prop="clubName" label="俱乐部" />
            <el-table-column prop="stageNickname" label="艺名" />
            <el-table-column prop="auditStatus" label="状态" width="90" />
          </ArtTable>

          <h4 style="margin:16px 0 8px">在线会话 ({{ detail.sessions.length }})</h4>
          <ArtTable :data="detail.sessions" border size="small">
            <el-table-column prop="clientType" label="端类型" />
            <el-table-column prop="loginMethod" label="登录方式" width="90" />
            <el-table-column prop="expiresAt" label="过期时间" width="165" />
          </ArtTable>
        </template>
      </div>
    </ArtDrawer>
  </div>
</template>
