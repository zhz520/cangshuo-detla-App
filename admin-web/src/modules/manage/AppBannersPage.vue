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
import { adminId, platformClubScope } from '../../core/decimal.ts'
import { readableError } from '../../core/api.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import CatalogPicker from '../../features/a3b/CatalogPicker.vue'

interface ClubOpt { clubId: string; clubName: string }
interface BannerRow {
  bannerId: string; clubId: string; clubName: string; title: string; imageUrl: string
  targetType: string; targetValue: string; sortOrder: number; enabled: boolean | number; updatedAt: string
}

const optionalColumns = ['图片地址', '跳转动作', '排序']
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
const items = shallowRef<BannerRow[]>([])
const picked = ref<BannerRow[]>([])
const filterClubId = ref('-1')
const dialogOpen = ref(false)
const form = reactive({
  bannerId: '', clubId: '0', title: '', imageUrl: '', mediaId: '', targetType: 'NONE', targetValue: '', sortOrder: 0, enabled: true,
})
let ctrl: AbortController | undefined

const targetLabels: Record<string, string> = { NONE: '仅展示', PRODUCT: '商品详情', NOTICE: '公告详情', ROUTE: '页面路由', INVITE: '邀请码页' }
const destinations = { CATEGORY: '分类', RANKING: '排行', TALENTS: '达人', CLUB_HOME: '俱乐部首页' }
function bannerImage(club: string): string {
  if (form.mediaId && club !== '0') return '/api/v1/club/media/' + club + '/' + adminId(form.mediaId)
  const raw = form.imageUrl.trim()
  const publicOrigin = 'https://club.idcgov.cn'
  const relative = raw.startsWith(publicOrigin + '/') ? raw.slice(publicOrigin.length) : raw
  if ((club === '0' || club === '1') && /^\/media\/public\/[a-f0-9]{64}\.(jpg|png)$/.test(relative)) return relative
  const owned = /^\/api\/v1\/club\/media\/([1-9][0-9]{0,18})\/([1-9][0-9]{0,18})$/.exec(relative)
  if (club !== '0' && owned?.[1] === club && owned[2]) {
    adminId(owned[2]); return relative
  }
  return ''
}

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
    const res = await api.get('/ops/manage/app/banners', {
      query: { clubId: filterClubId.value },
      decode: v => v as { items: BannerRow[] },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({ ...r, bannerId: String(r.bannerId), clubId: String(r.clubId) }))
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function openCreate() {
  Object.assign(form, {
    bannerId: '', clubId: filterClubId.value === '-1' ? '0' : filterClubId.value,
    title: '', imageUrl: '', mediaId: '', targetType: 'NONE', targetValue: '', sortOrder: 0, enabled: true,
  })
  dialogOpen.value = true
}

function openEdit(row: BannerRow) {
  Object.assign(form, {
    bannerId: row.bannerId, clubId: row.clubId, title: row.title, imageUrl: row.imageUrl, mediaId: '',
    targetType: row.targetType || 'NONE', targetValue: row.targetValue || '',
    sortOrder: Number(row.sortOrder || 0), enabled: Boolean(Number(row.enabled)),
  })
  dialogOpen.value = true
}

async function submitBanner() {
  if (!superAdmin.value || saving.value) return
  if (!form.title.trim()) { ElMessage.warning('请填写轮播标题'); return }
  saving.value = true
  try {
      const clubId = platformClubScope(form.clubId)
      const imageUrl = bannerImage(clubId)
      if (!imageUrl) { ElMessage.warning('请选择本俱乐部已审核图片；全局只支持官方公开图片'); return }
      let targetValue = ''
      if (form.targetType === 'ROUTE') {
        if (!Object.hasOwn(destinations,form.targetValue)) { ElMessage.warning('请选择合规的 App 页面'); return }
        targetValue = form.targetValue
      } else if (form.targetType === 'PRODUCT' || form.targetType === 'NOTICE') {
        if (!/^[1-9][0-9]{0,18}$/.test(form.targetValue.trim())) { ElMessage.warning('请输入对应范围的有效记录 ID'); return }
        targetValue = adminId(form.targetValue.trim())
      }
      const body: Record<string, unknown> = {
        clubId, title: form.title.trim(), imageUrl,
        targetType: form.targetType, targetValue,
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
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-select v-model="filterClubId" filterable style="width:200px" @change="load()">
        <el-option label="全部范围" value="-1" />
        <el-option label="全局生效（所有俱乐部）" value="0" />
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
        title="轮播图列表"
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
        @selection-change="(v: BannerRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column prop="clubName" label="生效范围" width="150" show-overflow-tooltip />
        <el-table-column prop="title" label="标题" min-width="150" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('图片地址')" key="图片地址" prop="imageUrl" label="图片地址" min-width="220" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('跳转动作')" key="跳转动作" label="跳转动作" width="110" align="center">
          <template #default="{ row }">{{ targetLabels[row.targetType] ?? row.targetType }}</template>
        </el-table-column>
        <el-table-column v-if="visible.includes('排序')" key="排序" prop="sortOrder" label="排序" width="70" align="center" />
        <el-table-column label="状态" width="84" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.enabled) ? 'success' : 'info'" size="small">{{ Number(row.enabled) ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="superAdmin" label="操作" width="130" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
            <ArtButton link type="danger" size="small" :icon="Delete" @click="runBatch('DELETE', [row])">删除</ArtButton>
          </template>
        </el-table-column>
      </ArtTable>
    </ArtCard>

    <ArtDialog v-model="dialogOpen" :title="form.bannerId ? '编辑轮播图' : '新增轮播图'" width="540px" destroy-on-close>
      <ArtForm label-width="96px">
        <el-form-item label="生效范围" required>
          <el-select v-model="form.clubId" :disabled="!!form.bannerId" style="width:100%" @change="form.imageUrl = ''; form.mediaId = ''; form.targetType = 'NONE'; form.targetValue = ''">
            <el-option label="全局生效（clubId = 0）" value="0" />
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item label="轮播标题" required>
          <el-input v-model="form.title" maxlength="80" />
        </el-form-item>
        <el-form-item label="图片地址" required>
          <el-input v-if="form.clubId === '0' || form.clubId === '1'" v-model="form.imageUrl" maxlength="512"
            placeholder="官方公开图片：/media/public/<SHA-256>.jpg 或 .png" />
          <CatalogPicker v-if="form.clubId !== '0'" :key="form.clubId" v-model="form.mediaId" :club="form.clubId"
            kind="assets" :label="form.bannerId ? '选择替换图片（留空保留合规原图）' : '选择本俱乐部图片'"
            platform-only raster-only optional />
        </el-form-item>
        <el-form-item label="点击跳转">
          <el-select v-model="form.targetType" style="width:160px" @change="form.targetValue = ''">
            <el-option v-for="(label, val) in targetLabels" :key="val" :label="label" :value="val"
              :disabled="val === 'PRODUCT' && form.clubId === '0'" />
          </el-select>
          <el-select v-if="form.targetType === 'ROUTE'" v-model="form.targetValue" placeholder="选择 App 页面" style="width:220px;margin-left:10px">
            <el-option v-for="(label, val) in destinations" :key="val" :label="label" :value="val" />
          </el-select>
          <el-input v-if="form.targetType === 'PRODUCT' || form.targetType === 'NOTICE'" v-model="form.targetValue"
            placeholder="同范围记录 ID" maxlength="19" style="width:220px;margin-left:10px" />
        </el-form-item>
        <el-form-item label="排序与开关">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
          <el-switch v-model="form.enabled" active-text="启用" style="margin-left:16px" />
        </el-form-item>
      </ArtForm>
      <template #footer>
        <ArtButton @click="dialogOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" @click="submitBanner">保存</ArtButton>
      </template>
    </ArtDialog>
  </div>
</template>
