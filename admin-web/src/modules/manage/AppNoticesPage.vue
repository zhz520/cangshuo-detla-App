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
import { platformClubScope } from '../../core/decimal.ts'
import { readableError } from '../../core/api.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'

interface ClubOpt { clubId: string; clubName: string }
interface NoticeRow {
  noticeId: string; clubId: string; clubName: string; displayType: string
  title: string; summary: string; body: string; pinned: boolean | number
  enabled: boolean | number; sortOrder: number; updatedAt: string
}

const optionalColumns = ['形式', '更新时间']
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
const items = shallowRef<NoticeRow[]>([])
const picked = ref<NoticeRow[]>([])
const filterClubId = ref('-1')
const dialogOpen = ref(false)
const form = reactive({
  noticeId: '', clubId: '0', displayType: 'TICKER', title: '', summary: '', body: '',
  pinned: false, enabled: true, sortOrder: 0,
})
let ctrl: AbortController | undefined

const displayLabels: Record<string, string> = { TICKER: '首页跑马灯', POPUP: '启动弹窗', FEED: '公告列表' }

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
    if (!session.value || !can('A10.read')) return
    const res = await api.get('/ops/manage/app/notices', {
      query: { clubId: filterClubId.value },
      decode: v => v as { items: NoticeRow[] },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({ ...r, noticeId: String(r.noticeId), clubId: String(r.clubId) }))
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function openCreate() {
  Object.assign(form, {
    noticeId: '', clubId: filterClubId.value === '-1' ? '0' : filterClubId.value,
    displayType: 'TICKER', title: '', summary: '', body: '', pinned: false, enabled: true, sortOrder: 0,
  })
  dialogOpen.value = true
}

function openEdit(row: NoticeRow) {
  Object.assign(form, {
    noticeId: row.noticeId, clubId: row.clubId, displayType: row.displayType || 'TICKER',
    title: row.title, summary: row.summary || '', body: row.body || '',
    pinned: Boolean(Number(row.pinned)), enabled: Boolean(Number(row.enabled)), sortOrder: Number(row.sortOrder || 0),
  })
  dialogOpen.value = true
}

async function submitNotice() {
  if (!superAdmin.value || saving.value) return
  if (!form.title.trim() || !form.body.trim()) { ElMessage.warning('请填写公告标题与正文'); return }
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: platformClubScope(form.clubId), displayType: form.displayType, title: form.title.trim(),
      summary: form.summary.trim(), body: form.body.trim(),
      pinned: form.pinned, enabled: form.enabled, sortOrder: form.sortOrder,
    }
    if (form.noticeId) body.noticeId = form.noticeId
    await api.prepareWrite('POST', '/ops/manage/app/notices/save', { body, decode: v => v }).run()
    dialogOpen.value = false
    ElMessage.success(form.noticeId ? '公告已更新' : '公告已发布')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'ENABLE' | 'DISABLE' | 'DELETE', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const labels = { ENABLE: '启用', DISABLE: '停用', DELETE: '删除' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${rows.length} 条公告执行「${labels[action]}」？`, '批量操作', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/app/notices/batch', {
      body: { ids: rows.map(r => r.noticeId), action },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => { dialogOpen.value = false; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-select v-model="filterClubId" filterable style="width:200px" @change="load()">
        <el-option label="全部范围" value="-1" />
        <el-option label="全平台公告" value="0" />
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="filterClubId = '-1'; load()">重置</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="公告列表"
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
        @delete="runBatch('DELETE')"
        @refresh="load()"
        @toggle-search="showSearch = !showSearch"
      >
        <template #left>
          <template v-if="superAdmin && picked.length">
            <ArtButton size="small" type="success" plain @click="runBatch('ENABLE')">启用</ArtButton>
            <ArtButton size="small" type="warning" plain @click="runBatch('DISABLE')">停用</ArtButton>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: NoticeRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column prop="clubName" label="范围" width="140" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('形式')" key="形式" label="形式" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small">{{ displayLabels[row.displayType] ?? row.displayType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="130" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.enabled) ? 'success' : 'info'" size="small">{{ Number(row.enabled) ? '启用' : '停用' }}</el-tag>
            <el-tag v-if="Number(row.pinned)" type="danger" size="small" style="margin-left:4px">置顶</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('更新时间')" key="更新时间" prop="updatedAt" label="更新时间" width="170" />
        <el-table-column v-if="superAdmin" label="操作" width="130" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
            <ArtButton link type="danger" size="small" :icon="Delete" @click="runBatch('DELETE', [row])">删除</ArtButton>
          </template>
        </el-table-column>
      </ArtTable>
    </ArtCard>

    <ArtDialog v-model="dialogOpen" :title="form.noticeId ? '编辑公告' : '发布公告'" width="560px" destroy-on-close>
      <ArtForm label-width="90px">
        <el-form-item label="生效范围" required>
          <el-select v-model="form.clubId" :disabled="!!form.noticeId" style="width:100%">
            <el-option label="全平台公告" value="0" />
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item label="展示位置" required>
          <el-radio-group v-model="form.displayType">
            <el-radio value="TICKER">首页跑马灯</el-radio>
            <el-radio value="POPUP">启动弹窗</el-radio>
            <el-radio value="FEED">公告列表</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="公告标题" required>
          <el-input v-model="form.title" maxlength="100" />
        </el-form-item>
        <el-form-item label="摘要">
          <el-input v-model="form.summary" maxlength="240" />
        </el-form-item>
        <el-form-item label="正文" required>
          <el-input v-model="form.body" type="textarea" :rows="5" maxlength="4000" />
        </el-form-item>
        <el-form-item label="选项">
          <el-switch v-model="form.pinned" active-text="置顶" style="margin-right:16px" />
          <el-switch v-model="form.enabled" active-text="启用" style="margin-right:16px" />
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" size="small" />
        </el-form-item>
      </ArtForm>
      <template #footer>
        <ArtButton @click="dialogOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" @click="submitNotice">保存</ArtButton>
      </template>
    </ArtDialog>
  </div>
</template>
