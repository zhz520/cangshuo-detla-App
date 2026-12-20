<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDialog from '../../components/art/ArtDialog.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Refresh, Search } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'

interface ClubOpt { clubId: string; clubName: string; officialDemo: boolean | number }
interface CsStaffRow {
  staffId: string; clubId: string; clubName: string; officialDemo: boolean | number
  userId: string; userShortId: string; staffName: string; isSuperManager: boolean | number
  staffStatus: string; dutyStatus: string; queueTypesJson: string; createdAt: string
}

const optionalColumns = ['运行模式', '关联短 ID', '接待队列']
const tableSize = ref<'default'|'small'|'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const visible = ref([...optionalColumns])
const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const showSearch = ref(true)
const loading = ref(false)
const listError = ref('')
const table = ref<{ clearSelection(): void }>()
const saving = ref(false)
const clubs = shallowRef<ClubOpt[]>([])
const items = shallowRef<CsStaffRow[]>([])
const picked = ref<CsStaffRow[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ mode: 'ALL', clubId: '', q: '' })

const dialogOpen = ref(false)
const form = reactive({
  clubId: '1', staffId: '', userAccount: '', staffName: '',
  queueTypes: ['PRE_SALE', 'AFTER_SALE'] as string[],
  dutyStatus: 'ON_DUTY', staffStatus: 'ACTIVE',
})
let ctrl: AbortController | undefined

function parseQueues(raw: string): string[] {
  try {
    const arr = JSON.parse(raw || '[]')
    return Array.isArray(arr) ? arr.map(String) : []
  } catch { return [] }
}

async function loadClubs() {
  if (!session.value) return
  try {
    const res = await api.get('/ops/manage/clubs', { query: { page: 1, size: 100 }, decode: v => v as { items: ClubOpt[] } })
    clubs.value = res.items.map(c => ({ ...c, clubId: String(c.clubId) }))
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
    const res = await api.get('/ops/manage/cs/staff', {
      query: { mode: filters.mode, clubId: filters.clubId || '0', q: filters.q.trim(), page: page.value, size: size.value },
      decode: v => v as { items: CsStaffRow[]; total: number | string },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({ ...r, clubId: String(r.clubId), staffId: String(r.staffId) }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { mode: 'ALL', clubId: '', q: '' })
  page.value = 1; void load()
}

function openCreate() {
  Object.assign(form, {
    clubId: filters.clubId || '1', staffId: '', userAccount: '', staffName: '',
    queueTypes: ['PRE_SALE', 'AFTER_SALE'], dutyStatus: 'ON_DUTY', staffStatus: 'ACTIVE',
  })
  dialogOpen.value = true
}

function openEdit(row: CsStaffRow) {
  Object.assign(form, {
    clubId: String(row.clubId), staffId: String(row.staffId), userAccount: row.userShortId || '',
    staffName: row.staffName, queueTypes: parseQueues(row.queueTypesJson),
    dutyStatus: row.dutyStatus || 'ON_DUTY', staffStatus: row.staffStatus || 'ACTIVE',
  })
  dialogOpen.value = true
}

async function submitStaff() {
  if (!superAdmin.value || saving.value) return
  if (!form.staffName.trim()) { ElMessage.warning('请填写客服昵称'); return }
  if (!form.staffId && !form.userAccount.trim()) { ElMessage.warning('请填写关联用户的手机号或短 ID'); return }
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: form.clubId, staffName: form.staffName.trim(),
      queueTypes: form.queueTypes, dutyStatus: form.dutyStatus, staffStatus: form.staffStatus,
    }
    if (form.staffId) body.staffId = form.staffId
    else body.userAccount = form.userAccount.trim()
    await api.prepareWrite('POST', '/ops/manage/cs/staff/save', { body, decode: v => v }).run()
    dialogOpen.value = false
    ElMessage.success(form.staffId ? '客服资料已更新' : '客服账号已创建')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'ON_DUTY' | 'OFF_DUTY' | 'ENABLE' | 'DISABLE', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const labels = { ON_DUTY: '批量上岗', OFF_DUTY: '批量离岗', ENABLE: '批量启用', DISABLE: '批量停用' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${rows.length} 位客服执行「${labels[action]}」？`, '批量操作', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/cs/staff/batch', {
      body: { items: rows.map(r => ({ clubId: r.clubId, staffId: r.staffId })), action },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function runDelete(rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  try {
    await ElMessageBox.confirm(`确认停用已选 ${rows.length} 位客服账号？`, '停用确认', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/cs/staff/delete', {
      body: { items: rows.map(r => ({ clubId: r.clubId, staffId: r.staffId })) },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已停用 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => { dialogOpen.value = false; page.value = 1; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-radio-group v-model="filters.mode" @change="page = 1; load()">
        <el-radio-button value="ALL">全部模式</el-radio-button>
        <el-radio-button value="OFFICIAL_DEMO">官方体验站客服</el-radio-button>
        <el-radio-button value="PRIVATE_CLUB">私域俱乐部客服</el-radio-button>
      </el-radio-group>
      <el-select v-model="filters.clubId" filterable placeholder="指定俱乐部" clearable style="width:180px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <el-input v-model="filters.q" autocomplete="off" @clear="page = 1; load()" placeholder="客服昵称 / 短 ID" clearable style="width:180px" @keyup.enter="page = 1; load()" />
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="page = 1; load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="resetFilters">重置</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="客服账号"
        :error="listError"
        @clear-selection="table?.clearSelection()"
        :show-add="superAdmin"
        :show-edit="superAdmin"
        :show-delete="superAdmin"
        :selected-count="picked.length"
        :loading="loading"
        :show-search="showSearch"
        @add="openCreate"
        @edit="picked[0] && openEdit(picked[0])"
        @delete="runDelete()"
        @refresh="load()"
        @toggle-search="showSearch = !showSearch"
      >
        <template #left>
          <template v-if="superAdmin && picked.length">
            <ArtButton size="small" type="success" plain @click="runBatch('ON_DUTY')">上岗</ArtButton>
            <ArtButton size="small" type="warning" plain @click="runBatch('OFF_DUTY')">离岗</ArtButton>
            <ArtButton size="small" plain @click="runBatch('ENABLE')">启用</ArtButton>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: CsStaffRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column v-if="visible.includes('运行模式')" key="运行模式" label="运行模式" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.officialDemo) ? 'primary' : 'success'" size="small">
              {{ Number(row.officialDemo) ? '官方体验' : '私域门店' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="clubName" label="所属俱乐部" min-width="140" show-overflow-tooltip />
        <el-table-column prop="staffName" label="客服昵称" min-width="120" />
        <el-table-column v-if="visible.includes('关联短 ID')" key="关联短 ID" prop="userShortId" label="关联短 ID" width="110" />
        <el-table-column v-if="visible.includes('接待队列')" key="接待队列" label="接待队列" width="140">
          <template #default="{ row }">
            <el-tag v-for="q in parseQueues(row.queueTypesJson)" :key="q" size="small" style="margin-right:4px">
              {{ q === 'PRE_SALE' ? '售前' : '售后' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="值班/状态" width="140" align="center">
          <template #default="{ row }">
            <el-tag :type="row.dutyStatus === 'ON_DUTY' ? 'success' : 'info'" size="small">
              {{ row.dutyStatus === 'ON_DUTY' ? '在岗' : '离岗' }}
            </el-tag>
            <el-tag :type="row.staffStatus === 'ACTIVE' ? 'primary' : 'danger'" size="small" style="margin-left:4px">
              {{ row.staffStatus === 'ACTIVE' ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="superAdmin" label="操作" width="140" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
            <ArtButton v-if="!Number(row.isSuperManager)" link type="danger" size="small" :icon="Delete" @click="runDelete([row])">停用</ArtButton>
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

    <ArtDialog v-model="dialogOpen" :title="form.staffId ? '编辑客服' : '新增客服'" width="500px" destroy-on-close>
      <ArtForm label-width="96px">
        <el-form-item label="所属俱乐部" required>
          <el-select v-model="form.clubId" :disabled="!!form.staffId" style="width:100%">
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName + (Number(c.officialDemo) ? '（官方）' : '')" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!form.staffId" label="关联用户" required>
          <el-input v-model="form.userAccount" placeholder="手机号或 7-8 位短 ID" />
        </el-form-item>
        <el-form-item label="客服昵称" required>
          <el-input v-model="form.staffName" maxlength="64" />
        </el-form-item>
        <el-form-item label="接待队列">
          <el-checkbox-group v-model="form.queueTypes">
            <el-checkbox value="PRE_SALE">售前客服</el-checkbox>
            <el-checkbox value="AFTER_SALE">售后客服</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="值班状态">
          <el-radio-group v-model="form.dutyStatus">
            <el-radio value="ON_DUTY">在岗</el-radio>
            <el-radio value="OFF_DUTY">离岗</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="账号状态">
          <el-radio-group v-model="form.staffStatus">
            <el-radio value="ACTIVE">正常</el-radio>
            <el-radio value="DISABLED">停用</el-radio>
          </el-radio-group>
        </el-form-item>
      </ArtForm>
      <template #footer>
        <ArtButton @click="dialogOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" @click="submitStaff">保存</ArtButton>
      </template>
    </ArtDialog>
  </div>
</template>
