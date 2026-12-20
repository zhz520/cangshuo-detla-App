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
import { amountText, yuanToCents } from '../../core/decimal.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import CatalogPicker from '../../features/a3b/CatalogPicker.vue'

interface ClubOpt { clubId: string; clubName: string; officialDemo: boolean | number }
interface TalentRow {
  clubId: string; clubName: string; talentId: string; userId: string; userShortId: string
  stageNickname: string; game: string; groupName: string; specialty: string; bio: string
  priceCents: string | number; designationBps: number; commissionShareBps: number
  status: string; dutyStatus: string; orderCount: number; isDemo: boolean | number
}

const optionalColumns = ['分组/头衔', '专长', '接单数']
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
const items = shallowRef<TalentRow[]>([])
const picked = ref<TalentRow[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ clubId: '', q: '', status: '' })
const statusLabels: Record<string, string> = {
  PUBLISHED: '已上架', OFFLINE: '已下架', APPROVED: '已通过', PENDING: '待审核',
  REJECTED: '已驳回', FROZEN: '已冻结', TERMINATED: '已终止',
}

const dialogOpen = ref(false)
const form = reactive({
  clubId: '1', talentId: '', userAccount: '', avatarMediaId: '', stageNickname: '', game: '三角洲行动',
  groupName: '', specialty: '', bio: '', priceYuan: '0',
  designationBps: 0, commissionShareBps: 8000, dutyStatus: 'ON_DUTY', status: 'PUBLISHED',
})
let ctrl: AbortController | undefined

const isDemoClub = computed(() => form.clubId === '1')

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
    const res = await api.get('/ops/manage/talents', {
      query: { clubId: filters.clubId || '0', q: filters.q.trim(), status: filters.status, page: page.value, size: size.value },
      decode: v => v as { items: TalentRow[]; total: number | string },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({
        ...r, clubId: String(r.clubId), talentId: String(r.talentId),
      }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { clubId: '', q: '', status: '' })
  page.value = 1; void load()
}

function openCreate() {
  const cid = filters.clubId || '1'
  Object.assign(form, {
    clubId: cid, talentId: '', userAccount: '', avatarMediaId: '', stageNickname: '', game: '三角洲行动',
    groupName: '', specialty: '', bio: '', priceYuan: '0',
    designationBps: 0, commissionShareBps: 8000, dutyStatus: 'ON_DUTY',
    status: cid === '1' ? 'PUBLISHED' : 'APPROVED',
  })
  dialogOpen.value = true
}

function openEdit(row: TalentRow) {
  Object.assign(form, {
    clubId: String(row.clubId), talentId: String(row.talentId), userAccount: row.userShortId || '', avatarMediaId: '',
    stageNickname: row.stageNickname, game: row.game || '三角洲行动',
    groupName: row.groupName || '', specialty: row.specialty || '', bio: row.bio || '',
    priceYuan: amountText(row.priceCents),
    designationBps: Number(row.designationBps || 0), commissionShareBps: Number(row.commissionShareBps ?? 8000),
    dutyStatus: row.dutyStatus || 'ON_DUTY', status: row.status || 'APPROVED',
  })
  dialogOpen.value = true
}

async function submitTalent() {
  if (!superAdmin.value || saving.value) return
  if (!form.stageNickname.trim()) { ElMessage.warning('请填写达人艺名'); return }
  if (!isDemoClub.value && !form.talentId && !form.userAccount.trim()) {
    ElMessage.warning('私域打手需填写关联用户的手机号或短 ID'); return
  }
  if (!isDemoClub.value && !form.talentId && !form.avatarMediaId) { ElMessage.warning('请选择当前俱乐部审核通过的达人头像'); return }
  const priceCents = yuanToCents(isDemoClub.value && !form.priceYuan ? '0' : form.priceYuan)
  if (priceCents < 0 || (!isDemoClub.value && priceCents > 10000000)) { ElMessage.warning('参考价须在 0 至 100,000 元之间，最多两位小数'); return }
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: form.clubId, stageNickname: form.stageNickname.trim(), game: form.game.trim(),
      groupName: form.groupName.trim(), specialty: form.specialty.trim(), bio: form.bio.trim(),
      priceCents, designationBps: form.designationBps, commissionShareBps: form.commissionShareBps,
      dutyStatus: form.dutyStatus, status: form.status,
    }
    if (form.talentId) body.talentId = form.talentId
    if (form.avatarMediaId) body.avatarMediaId = form.avatarMediaId
    if (!isDemoClub.value && !form.talentId) body.userAccount = form.userAccount.trim()
    await api.prepareWrite('POST', '/ops/manage/talents/save', { body, decode: v => v }).run()
    dialogOpen.value = false
    ElMessage.success(form.talentId ? '达人资料已更新' : '达人已新增')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'APPROVE' | 'ONLINE' | 'OFFLINE' | 'FREEZE' | 'UNFREEZE', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const labels = { APPROVE: '审核通过', ONLINE: '批量上线', OFFLINE: '批量下线', FREEZE: '批量冻结', UNFREEZE: '批量解冻' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${rows.length} 位达人执行「${labels[action]}」？`, '批量操作', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/talents/batch', {
      body: { items: rows.map(r => ({ clubId: r.clubId, talentId: r.talentId })), action },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function runDelete(rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  try {
    await ElMessageBox.confirm(`确认归档/停用已选 ${rows.length} 位达人？`, '删除确认', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/talents/delete', {
      body: { items: rows.map(r => ({ clubId: r.clubId, talentId: r.talentId })) },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已处理 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => { dialogOpen.value = false; page.value = 1; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-select v-model="filters.clubId" filterable placeholder="全部俱乐部" clearable style="width:190px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <el-select v-model="filters.status" clearable placeholder="达人状态" style="width:140px" @change="page = 1; load()">
        <el-option v-for="(text, code) in statusLabels" :key="code" :label="text" :value="code" />
      </el-select>
      <el-input v-model="filters.q" maxlength="64" autocomplete="off" @clear="page = 1; load()" placeholder="艺名 / 游戏 / 短 ID" clearable style="width:200px" @keyup.enter="page = 1; load()" />
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="page = 1; load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="resetFilters">重置</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="达人列表"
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
            <ArtButton size="small" type="success" plain @click="runBatch('APPROVE')">通过/上架</ArtButton>
            <ArtButton size="small" plain @click="runBatch('ONLINE')">设为在线</ArtButton>
            <ArtButton size="small" type="warning" plain @click="runBatch('OFFLINE')">设为离线</ArtButton>
            <ArtButton size="small" type="danger" plain @click="runBatch('FREEZE')">冻结</ArtButton>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: TalentRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column prop="clubName" label="俱乐部" min-width="140" show-overflow-tooltip />
        <el-table-column prop="stageNickname" label="达人艺名" min-width="140" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('分组/头衔')" key="分组/头衔" prop="groupName" label="分组/头衔" width="110" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('专长')" key="专长" prop="specialty" label="专长" width="120" show-overflow-tooltip />
        <el-table-column label="状态" width="140" align="center">
          <template #default="{ row }">
            <el-tag :type="row.dutyStatus === 'ON_DUTY' ? 'success' : 'info'" size="small">
              {{ row.dutyStatus === 'ON_DUTY' ? '在线' : '离线' }}
            </el-tag>
            <el-tag :type="row.status === 'PUBLISHED' || row.status === 'APPROVED' ? 'primary' : 'warning'" size="small" style="margin-left:4px">
              {{ statusLabels[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('接单数')" key="接单数" prop="orderCount" label="接单数" width="80" align="center" />
        <el-table-column v-if="superAdmin" label="操作" width="140" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
            <ArtButton link type="danger" size="small" :icon="Delete" @click="runDelete([row])">停用</ArtButton>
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

    <ArtDialog v-model="dialogOpen" :title="form.talentId ? '编辑达人' : '新增达人'" width="540px" destroy-on-close>
      <ArtForm label-width="100px">
        <el-form-item label="所属俱乐部" required>
          <el-select v-model="form.clubId" :disabled="!!form.talentId" style="width:100%" @change="form.status = form.clubId === '1' ? 'PUBLISHED' : 'APPROVED'; form.avatarMediaId = ''">
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!isDemoClub && !form.talentId" label="关联用户" required>
          <el-input v-model="form.userAccount" placeholder="已加入该俱乐部的手机号或 7-8 位短 ID" />
        </el-form-item>
        <el-form-item label="达人头像" :required="!isDemoClub && !form.talentId">
          <CatalogPicker :key="form.clubId" v-model="form.avatarMediaId" :club="form.clubId" kind="assets"
            :label="form.talentId ? '选择新头像（留空保留原图）' : '选择已审核头像'" platform-only raster-only optional />
        </el-form-item>
        <el-form-item label="艺名" required>
          <el-input v-model="form.stageNickname" maxlength="40" />
        </el-form-item>
        <el-form-item label="分组 / 专长">
          <el-input v-model="form.groupName" placeholder="分组/段位" style="width:48%" />
          <el-input v-model="form.specialty" placeholder="擅长位置" style="width:48%;margin-left:4%" />
        </el-form-item>
        <el-form-item label="个人简介">
          <el-input v-model="form.bio" type="textarea" :rows="2" maxlength="200" />
        </el-form-item>
        <el-form-item v-if="!isDemoClub" label="参考价（元）">
          <el-input v-model="form.priceYuan" style="width:160px" />
        </el-form-item>
        <el-form-item label="在线与状态">
          <el-select v-model="form.dutyStatus" style="width:140px">
            <el-option label="在线可约" value="ON_DUTY" />
            <el-option label="离线休息" value="OFF_DUTY" />
          </el-select>
          <el-select v-model="form.status" style="width:160px;margin-left:10px">
            <template v-if="isDemoClub">
              <el-option label="已发布" value="PUBLISHED" />
              <el-option label="已下线" value="OFFLINE" />
              <el-option label="已冻结" value="FROZEN" />
            </template>
            <template v-else>
              <el-option label="已通过" value="APPROVED" />
              <el-option label="待审核" value="PENDING" />
              <el-option label="已冻结" value="FROZEN" />
            </template>
          </el-select>
        </el-form-item>
      </ArtForm>
      <template #footer>
        <ArtButton @click="dialogOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" @click="submitTalent">保存</ArtButton>
      </template>
    </ArtDialog>
  </div>
</template>
