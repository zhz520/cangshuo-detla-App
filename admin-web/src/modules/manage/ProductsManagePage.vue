<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDialog from '../../components/art/ArtDialog.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Edit, Folder, Refresh, Search } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { amountText, moneyText, yuanToCents } from '../../core/decimal.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import CatalogPicker from '../../features/a3b/CatalogPicker.vue'

interface ClubOpt { clubId: string; clubName: string; officialDemo: boolean | number }
interface CategoryRow { clubId: string; clubName: string; categoryId: string; name: string; sortOrder: number; active: boolean | number }
interface ProductRow {
  clubId: string; clubName: string; productId: string; categoryId: string; categoryName: string
  title: string; description: string; game: string; platform: string
  isHot: boolean | number; onSale: boolean | number; sortOrder: number; displaySales: number
  priceCents: string | number; skuId?: string; skuName: string; unit: string; androidAdmitted: boolean | number
  createdAt: string
}

const optionalColumns = ['分类', '端别', '标签', '排序']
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
const categories = shallowRef<CategoryRow[]>([])
const items = shallowRef<ProductRow[]>([])
const picked = ref<ProductRow[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const filters = reactive({ clubId: '', q: '', platform: '', onSale: '' })

const dialogOpen = ref(false)
const form = reactive({
  clubId: '1', productId: '', skuId: '', categoryId: '', coverMediaId: '', title: '', description: '',
  game: '三角洲行动', platform: '端游', priceYuan: '58', skuName: '标准规格',
  unit: '单', isHot: false, onSale: true, sortOrder: 0, approveAndroid: true,
})

const catDrawerOpen = ref(false)
const catForm = reactive({ clubId: '1', categoryId: '', name: '', sortOrder: 0, active: true })
let ctrl: AbortController | undefined

const clubCategories = computed(() => categories.value.filter(c => String(c.clubId) === String(form.clubId)))

async function loadMeta() {
  if (!session.value) return
  try {
    const [cRes, catRes] = await Promise.all([
      api.get('/ops/manage/clubs', { query: { page: 1, size: 100 }, decode: v => v as { items: ClubOpt[] } }),
      api.get('/ops/manage/categories', { query: { clubId: 0 }, decode: v => v as { items: CategoryRow[] } }),
    ])
    clubs.value = cRes.items.map(c => ({ ...c, clubId: String(c.clubId) }))
    categories.value = catRes.items.map(c => ({ ...c, clubId: String(c.clubId), categoryId: String(c.categoryId) }))
  } catch { /* ignore meta error */ }
}

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true; picked.value = []
  listError.value = ''
  items.value = []
  try {
    if (!session.value || !can('A1.read')) return
    const query: Record<string, string | number> = {
      clubId: filters.clubId || '0', q: filters.q.trim(), platform: filters.platform,
      onSale: filters.onSale, page: page.value, size: size.value,
    }
    const res = await api.get('/ops/manage/products', {
      query, decode: v => v as { items: ProductRow[]; total: number | string }, signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(r => ({
        ...r, clubId: String(r.clubId), productId: String(r.productId),
        categoryId: String(r.categoryId ?? ''),
      }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { clubId: '', q: '', platform: '', onSale: '' })
  page.value = 1; void load()
}

function openCreate() {
  const defaultClub = filters.clubId || clubs.value[0]?.clubId || '1'
  Object.assign(form, {
    clubId: defaultClub, productId: '', skuId: '', categoryId: '', coverMediaId: '', title: '', description: '',
    game: '三角洲行动', platform: '端游', priceYuan: '58', skuName: '标准规格',
    unit: '单', isHot: false, onSale: true, sortOrder: 0, approveAndroid: true,
  })
  dialogOpen.value = true
}

function openEdit(row: ProductRow) {
  Object.assign(form, {
    clubId: String(row.clubId), productId: String(row.productId), skuId: String(row.skuId ?? ''), categoryId: String(row.categoryId || ''), coverMediaId: '',
    title: row.title, description: row.description || '', game: row.game || '三角洲行动',
    platform: row.platform || '端游', priceYuan: amountText(row.priceCents),
    skuName: row.skuName || '标准规格', unit: row.unit || '单',
    isHot: Boolean(Number(row.isHot)), onSale: Boolean(Number(row.onSale)),
    sortOrder: Number(row.sortOrder || 0), approveAndroid: Boolean(Number(row.androidAdmitted)),
  })
  dialogOpen.value = true
}

async function submitProduct() {
  if (!superAdmin.value || saving.value) return
  if (!form.title.trim()) { ElMessage.warning('请填写商品标题'); return }
  if (!form.productId && !form.coverMediaId) { ElMessage.warning('请选择当前俱乐部审核通过的商品封面'); return }
  const priceCents = yuanToCents(form.priceYuan)
  if (priceCents < 1 || priceCents > 100000000) { ElMessage.warning('商品价格须在 0.01 至 1,000,000 元之间，最多两位小数'); return }
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: form.clubId, title: form.title.trim(), description: form.description.trim(),
      game: form.game.trim(), platform: form.platform, priceCents,
      skuName: form.skuName.trim(), unit: form.unit.trim(),
      isHot: form.isHot, onSale: form.onSale, sortOrder: form.sortOrder,
      approveAndroid: form.approveAndroid,
    }
    if (form.productId) body.productId = form.productId
    if (form.skuId) body.skuId = form.skuId
    if (form.categoryId) body.categoryId = form.categoryId
    if (form.coverMediaId) body.coverMediaId = form.coverMediaId
    await api.prepareWrite('POST', '/ops/manage/products/save', { body, decode: v => v }).run()
    dialogOpen.value = false
    ElMessage.success(form.productId ? '商品已更新' : '商品已新增')
    await Promise.all([loadMeta(), load()])
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function runBatch(action: 'ON_SALE' | 'OFF_SALE' | 'SET_HOT' | 'UNSET_HOT' | 'ADMIT_ANDROID', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const labels = { ON_SALE: '批量上架', OFF_SALE: '批量下架', SET_HOT: '设为爆火单', UNSET_HOT: '取消爆火单', ADMIT_ANDROID: '安卓端准入' }
  try {
    await ElMessageBox.confirm(`确认对已选 ${rows.length} 件商品执行「${labels[action]}」？`, '批量操作', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/products/batch', {
      body: { items: rows.map(r => ({ clubId: r.clubId, productId: r.productId })), action },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 条`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function runDelete(rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  try {
    await ElMessageBox.confirm(`确认下架并归档已选 ${rows.length} 件商品？`, '删除确认', { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/products/delete', {
      body: { items: rows.map(r => ({ clubId: r.clubId, productId: r.productId })) },
      decode: v => v as { affected: number },
    }).run()
    ElMessage.success(`已归档 ${res.affected} 件商品`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

async function submitCategory() {
  if (!superAdmin.value || !catForm.name.trim()) return
  saving.value = true
  try {
    const body: Record<string, unknown> = {
      clubId: catForm.clubId, name: catForm.name.trim(), sortOrder: catForm.sortOrder, active: catForm.active,
    }
    if (catForm.categoryId) body.categoryId = catForm.categoryId
    await api.prepareWrite('POST', '/ops/manage/categories/save', { body, decode: v => v }).run()
    ElMessage.success('分类已保存')
    Object.assign(catForm, { categoryId: '', name: '', sortOrder: 0, active: true })
    await loadMeta()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

async function deleteCategory(row: CategoryRow) {
  try {
    await ElMessageBox.confirm(`确认删除分类「${row.name}」？（需该分类下无在售商品）`, '删除分类', { type: 'warning' })
    await api.prepareWrite('POST', '/ops/manage/categories/delete', {
      body: { clubId: row.clubId, categoryId: row.categoryId }, decode: v => v,
    }).run()
    ElMessage.success('分类已删除')
    await loadMeta()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => {
  dialogOpen.value = false; catDrawerOpen.value = false; page.value = 1
  void loadMeta(); void load()
}, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-select v-model="filters.clubId" filterable placeholder="全部俱乐部" clearable style="width: 190px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <el-input v-model="filters.q" maxlength="64" autocomplete="off" @clear="page = 1; load()" placeholder="商品名称 / 游戏" clearable style="width: 200px" @keyup.enter="page = 1; load()" />
      <template #more>
        <el-select v-model="filters.platform" placeholder="全部端" clearable style="width: 120px" @change="page = 1; load()">
        <el-option label="端游" value="端游" />
        <el-option label="手游" value="手游" />
        <el-option label="双端" value="双端" />
      </el-select>
      <el-select v-model="filters.onSale" placeholder="上架状态" clearable style="width: 120px" @change="page = 1; load()">
        <el-option label="已上架" value="1" />
        <el-option label="已下架" value="0" />
      </el-select>
      </template>
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="page = 1; load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="resetFilters">重置</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="商品列表"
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
          <ArtButton v-if="superAdmin" size="small" :icon="Folder" @click="catDrawerOpen = true">商品分类</ArtButton>
          <template v-if="superAdmin && picked.length">
            <ArtButton size="small" type="success" plain @click="runBatch('ON_SALE')">上架</ArtButton>
            <ArtButton size="small" type="warning" plain @click="runBatch('OFF_SALE')">下架</ArtButton>
            <ArtButton size="small" type="danger" plain @click="runBatch('SET_HOT')">设爆火</ArtButton>
            <ArtButton size="small" plain @click="runBatch('ADMIT_ANDROID')">安卓准入</ArtButton>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: ProductRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column prop="clubName" label="俱乐部" min-width="140" show-overflow-tooltip />
        <el-table-column prop="title" label="商品名称" min-width="180" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('分类')" key="分类" prop="categoryName" label="分类" width="110" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('端别')" key="端别" prop="platform" label="端别" width="80" align="center" />
        <el-table-column label="价格" width="110" align="right">
          <template #default="{ row }">
            <strong>{{ moneyText(row.priceCents) }}</strong>/{{ row.unit || '单' }}
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('标签')" key="标签" label="标签" width="150" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.onSale) ? 'success' : 'info'" size="small">{{ Number(row.onSale) ? '在售' : '下架' }}</el-tag>
            <el-tag v-if="Number(row.isHot)" type="danger" size="small" style="margin-left:4px">爆火</el-tag>
            <el-tag v-if="Number(row.androidAdmitted)" type="primary" size="small" style="margin-left:4px">App</el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('排序')" key="排序" prop="sortOrder" label="排序" width="70" align="center" />
        <el-table-column v-if="superAdmin" label="操作" width="140" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="Edit" @click="openEdit(row)">编辑</ArtButton>
            <ArtButton link type="danger" size="small" :icon="Delete" @click="runDelete([row])">删除</ArtButton>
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

    <ArtDialog v-model="dialogOpen" :title="form.productId ? '编辑商品' : '新增商品'" width="560px" destroy-on-close>
      <ArtForm label-width="96px">
        <el-form-item label="所属俱乐部" required>
          <el-select v-model="form.clubId" :disabled="!!form.productId" style="width:100%" @change="form.categoryId = ''; form.coverMediaId = ''">
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品封面" :required="!form.productId">
          <CatalogPicker :key="form.clubId" v-model="form.coverMediaId" :club="form.clubId" kind="assets"
            :label="form.productId ? '选择新封面（留空保留原图）' : '选择已审核封面'" platform-only raster-only optional />
        </el-form-item>
        <el-form-item label="商品分类">
          <el-select v-model="form.categoryId" placeholder="留空自动使用默认分类" clearable style="width:100%">
            <el-option v-for="c in clubCategories" :key="c.categoryId" :label="c.name" :value="c.categoryId" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品名称" required>
          <el-input v-model="form.title" maxlength="80" />
        </el-form-item>
        <el-form-item label="价格（元）" required>
          <el-input v-model="form.priceYuan" placeholder="如 58 或 188.50" style="width:180px" />
          <el-input v-model="form.unit" placeholder="单位：单/局/小时" style="width:120px;margin-left:10px" />
        </el-form-item>
        <el-form-item label="游戏与端别">
          <el-input v-model="form.game" style="width:180px" />
          <el-select v-model="form.platform" style="width:120px;margin-left:10px">
            <el-option label="端游" value="端游" />
            <el-option label="手游" value="手游" />
            <el-option label="双端" value="双端" />
          </el-select>
        </el-form-item>
        <el-form-item :label="form.productId ? '当前显示规格' : '规格名称'">
          <el-input v-model="form.skuName" maxlength="32" />
        </el-form-item>
        <el-form-item label="商品简介">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="400" />
        </el-form-item>
        <el-form-item label="状态配置">
          <el-switch v-model="form.onSale" active-text="在售" style="margin-right:16px" />
          <el-switch v-model="form.isHot" active-text="爆火单" style="margin-right:16px" />
          <el-switch v-model="form.approveAndroid" active-text="安卓端准入" />
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
      </ArtForm>
      <template #footer>
        <ArtButton @click="dialogOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="saving" @click="submitProduct">保存</ArtButton>
      </template>
    </ArtDialog>

    <ArtDrawer v-model="catDrawerOpen" title="商品分类管理" size="520px">
      <ArtForm label-width="84px" style="margin-bottom:16px">
        <el-form-item label="俱乐部">
          <el-select v-model="catForm.clubId" style="width:100%">
            <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
          </el-select>
        </el-form-item>
        <el-form-item label="分类名">
          <el-input v-model="catForm.name" maxlength="32" placeholder="如 端游护航 / 趣味娱乐" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="catForm.sortOrder" :min="0" :max="9999" />
          <ArtButton type="primary" style="margin-left:12px" :loading="saving" @click="submitCategory">
            {{ catForm.categoryId ? '保存修改' : '新增分类' }}
          </ArtButton>
        </el-form-item>
      </ArtForm>
      <ArtTable :data="categories" border size="small">
        <el-table-column prop="clubName" label="俱乐部" min-width="110" show-overflow-tooltip />
        <el-table-column prop="name" label="分类名称" min-width="100" />
        <el-table-column prop="sortOrder" label="排序" width="60" align="center" />
        <el-table-column label="操作" width="110" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" @click="Object.assign(catForm, { clubId: row.clubId, categoryId: row.categoryId, name: row.name, sortOrder: row.sortOrder, active: Boolean(Number(row.active)) })">编辑</ArtButton>
            <ArtButton link type="danger" size="small" @click="deleteCategory(row)">删除</ArtButton>
          </template>
        </el-table-column>
      </ArtTable>
    </ArtDrawer>
  </div>
</template>
