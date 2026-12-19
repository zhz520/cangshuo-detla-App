<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Refresh, Search } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import CrudToolbar from '../../components/eladmin/CrudToolbar.vue'

interface ClubOpt { clubId: string; clubName: string }
interface BannerRow {
  bannerId: string; clubId: string; clubName: string; title: string; imageUrl: string
  targetType: string; targetValue: string; sortOrder: number; enabled: boolean | number; updatedAt: string
}

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const showSearch = ref(true)
const loading = ref(false)
const saving = ref(false)
const clubs = shallowRef<ClubOpt[]>([])
const items = shallowRef<BannerRow[]>([])
const picked = ref<BannerRow[]>([])
const filterClubId = ref('-1')
const dialogOpen = ref(false)
const form = reactive({
  bannerId: '', clubId: '0', title: '', imageUrl: '', targetType: 'NONE', targetValue: '', sortOrder: 0, enabled: true,
})
let ctrl: AbortController | undefined

const targetLabels: Record<string, string> = { NONE: '仅展示', PRODUCT: '商品详情', NOTICE: '公告详情', ROUTE: '页面路由', INVITE: '邀请码页' }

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
  try {
    if (!session.value || !can('A10.read')) return
    const res = await api.get('/ops/manage/app/banners', {
      query: { clubId: filterClubId.value },
      decode: v => v as { items: BannerRow[] },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({ ...r, bannerId: String(r.bannerId), clubId: String(r.clubId) }))
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

function openCreate() {
  Object.assign(form, {
    bannerId: '', clubId: filterClubId.value === '-1' ? '0' : filterClubId.value,
    title: '', imageUrl: '', targetType: 'NONE', targetValue: '', sortOrder: 0, enabled: true,
  })
  dialogOpen.value = true
}

function openEdit(row: BannerRow) {
  Object.assign(form, {
    bannerId: row.bannerId, clubId: row.clubId, title: row.title, imageUrl: row.imageUrl,
    targetType: row.targetType || 'NONE', targetValue: row.targetValue || '',
    sortOrder: Number(row.sortOrder || 0), enabled: Boolean(Number(row.enabled)),
  })
  dialogOpen.value = true
}

async function submitBanner() {
  if (!superAdmin.value || saving.value) return
  if (!form.title.trim() || !form.imageUrl.trim()) { ElMessage.warning('请填写标题与图片地址'); return }
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: Number(form.clubId), title: form.title.trim(), imageUrl: form.imageUrl.trim(),
      targetType: form.targetType, targetValue: form.targetValue.trim(),
      sortOrder: form.sortOrder, enabled: form.enabled,
    }
    if (form.bannerId) body.bannerId = form.bannerId
    await api.prepareWrite('POST', '/ops/manage/app/banners/save', { body, decode: v => v }).run()
    dialogOpen.value = false
    ElMessage.success(form.bannerId ? '轮播图已更新' : '轮播图已新增')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'ENABLE' | 'DISABLE' | 'DELETE', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const labels = { ENABLE: '启用', DISABLE: '停用', DELETE: '删除' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${rows.length} 条轮播图执行「${labels[action]}」？`, '批量操作', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/app/banners/batch', {
      body: { ids: rows.map(r => r.bannerId), action },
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
  <div class="eladmin-page">
    <div v-if="showSearch" class="eladmin-search-card">
      <el-select v-model="filterClubId" style="width:200px" @change="load()">
        <el-option label="全部范围" value="-1" />
        <el-option label="全局生效（所有俱乐部）" value="0" />
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <el-button type="primary" :icon="Search" @click="load()">搜索</el-button>
      <el-button :icon="Refresh" @click="filterClubId = '-1'; load()">重置</el-button>
    </div>

    <div class="eladmin-table-card">
      <CrudToolbar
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
            <el-button size="small" type="success" plain @click="runBatch('ENABLE')">启用</el-button>
            <el-button size="small" type="warning" plain @click="runBatch('DISABLE')">停用</el-button>
          </template>
        </template>
      </CrudToolbar>

      <el-table v-loading="loading" :data="items" border stripe @selection-change="(v: BannerRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column prop="clubName" label="生效范围" width="150" show-overflow-tooltip />
        <el-table-column prop="title" label="标题" min-width="150" show-overflow-tooltip />
        <el-table-column prop="imageUrl" label="图片地址" min-width="220" show-overflow-tooltip />
        <el-table-column label="跳转动作" width="110" align="center">
          <template #default="{ row }">{{ targetLabels[row.targetType] ?? row.targetType }}</template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="70" align="center" />
        <el-table-column label="状态" width="84" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.enabled) ? 'success' : 'info'" size="small">{{ Number(row.enabled) ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="superAdmin" label="操作" width="130" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" :icon="Delete" @click="runBatch('DELETE', [row])">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogOpen" :title="form.bannerId ? '编辑轮播图' : '新增轮播图'" width="540px" destroy-on-close>
      <el-form label-width="96px">
        <el-form-item label="生效范围" required>
          <el-select v-model="form.clubId" style="width:100%">
            <el-option label="全局生效（clubId = 0）" value="0" />
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item label="轮播标题" required>
          <el-input v-model="form.title" maxlength="80" />
        </el-form-item>
        <el-form-item label="图片地址" required>
          <el-input v-model="form.imageUrl" maxlength="512" placeholder="如 /media/public/... 或完整图片地址" />
        </el-form-item>
        <el-form-item label="点击跳转">
          <el-select v-model="form.targetType" style="width:160px">
            <el-option v-for="(label, val) in targetLabels" :key="val" :label="label" :value="val" />
          </el-select>
          <el-input v-if="form.targetType !== 'NONE'" v-model="form.targetValue" placeholder="商品 ID / 路由标识" style="width:220px;margin-left:10px" />
        </el-form-item>
        <el-form-item label="排序与开关">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
          <el-switch v-model="form.enabled" active-text="启用" style="margin-left:16px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitBanner">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
