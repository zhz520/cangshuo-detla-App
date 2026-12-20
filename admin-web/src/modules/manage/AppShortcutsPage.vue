<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { adminId, platformClubScope } from '../../core/decimal.ts'
import { readableError } from '../../core/api.ts'

interface ClubOpt { clubId: string; clubName: string }
interface ShortcutSlot {
  slotNo: number; title: string; iconKey: string; actionType: string; actionTarget: string; sortOrder: number; enabled: boolean
}

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true && can('A10.write'))
const tableSize = ref<'default' | 'small' | 'large'>('default')
const tableStripe = ref(false)
const tableBorder = ref(true)
const tableFullscreen = ref(false)
const loading = ref(false)
const saving = ref(false)
const clubs = shallowRef<ClubOpt[]>([])
const clubId = ref('0')
const slots = ref<ShortcutSlot[]>([])
let ctrl: AbortController | undefined

const iconOptions = [
  { label: '价目表图标 (PRICE)', value: 'PRICE' },
  { label: '下单图标 (ORDER)', value: 'ORDER' },
  { label: '排行榜图标 (RANK)', value: 'RANK' },
  { label: '售前客服 (PRESALE)', value: 'PRESALE' },
  { label: '售后客服 (AFTERSALE)', value: 'AFTERSALE' },
  { label: '达人图标 (TALENT)', value: 'TALENT' },
  { label: '邀请图标 (INVITE)', value: 'INVITE' },
  { label: '公告图标 (NOTICE)', value: 'NOTICE' },
]

const actionOptions = [
  { label: '价目表', value: 'PRICE_SHEET' },
  { label: '自助下单（分类页）', value: 'CATEGORY' },
  { label: '排行榜', value: 'RANKING' },
  { label: '售前客服', value: 'PRESALE_CS' },
  { label: '售后客服', value: 'AFTERSALE_CS' },
  { label: '达人列表', value: 'TALENTS' },
  { label: '绑定邀请码', value: 'INVITE' },
  { label: '公告中心', value: 'NOTICE' },
  { label: '指定商品', value: 'PRODUCT' },
  { label: '俱乐部主页', value: 'CLUB_HOME' },
]

const preview = computed(() => slots.value.filter(slot => slot.enabled)
  .sort((a,b) => a.sortOrder - b.sortOrder || a.slotNo - b.slotNo))
const inherited = ref(false)
const ready = ref(false)
let lookup: AbortController | undefined

function addSlot() {
  const n = [1,2,3,4,5].find(n => !slots.value.some(slot => slot.slotNo === n))
  if (!n || !superAdmin.value || !ready.value) return
  slots.value.push({ slotNo: n, title: '', iconKey: '', actionType: '', actionTarget: '', sortOrder: n, enabled: false })
}

async function loadClubs(q = '') {
  lookup?.abort()
  if (!session.value || !can('A3.read')) return
  const signal = (lookup = new AbortController()).signal
  try {
    const res = await api.get('/ops/manage/clubs', {
      query: { page: 1, size: 100, q: q.trim().slice(0,64), status: 'ACTIVE' },
      decode: v => v as { items: ClubOpt[] }, signal,
    })
    if (!signal.aborted) clubs.value = res.items.map(c => ({ clubId: adminId(String(c.clubId)), clubName: c.clubName }))
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
}

async function load() {
  ready.value = false; inherited.value = false; slots.value = []
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true
  try {
    if (!session.value || !can('A10.read')) return
    const res = await api.get('/ops/manage/app/shortcuts', {
      query: { clubId: clubId.value },
      decode: v => v as { items: Array<Record<string, unknown>> },
      signal,
    })
    if (!signal.aborted) {
      const bySlot = new Map<number, ShortcutSlot>()
      for (const it of res.items) {
        const sn = Number(it.slotNo)
        if (sn >= 1 && sn <= 5) {
          bySlot.set(sn, {
            slotNo: sn,
            title: String(it.title || ''),
            iconKey: String(it.iconKey),
            actionType: String(it.actionType),
            actionTarget: String(it.actionTarget || ''),
            sortOrder: Number(it.sortOrder ?? sn),
            enabled: Number(it.enabled) === 1,
          })
        }
      }
      inherited.value = clubId.value !== '0' && res.items.some(it => String(it.clubId) === '0')
      slots.value = Array.from(bySlot.values()).sort((a,b) => a.slotNo - b.slotNo)
      ready.value = true
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function save() {
  if (!superAdmin.value || !ready.value || !slots.value.length || saving.value) return
  for (const s of slots.value) {
    if (!s.title.trim() || !s.iconKey || !s.actionType || !Number.isInteger(s.sortOrder)) {
      ElMessage.warning('请补全槽位 ' + s.slotNo + ' 的名称、图标、跳转功能和排序'); return
    }
    if (s.actionType === 'PRODUCT' || s.actionTarget.trim()) {
      try { adminId(s.actionTarget.trim()) }
      catch { ElMessage.warning('请检查槽位 ' + s.slotNo + ' 的跳转 ID'); return }
    }
  }
  saving.value = true
  try {
    await api.prepareWrite('POST', '/ops/manage/app/shortcuts/save', {
      body: { clubId: platformClubScope(clubId.value), items: slots.value.map(s => ({ ...s, title: s.title.trim(), actionTarget: s.actionTarget.trim() })) },
      decode: v => v,
    }).run()
    ElMessage.success('首页五宫格配置已保存并生效')
    await load()
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { saving.value = false }
}

watch(() => session.value?.epoch, () => { clubId.value = '0'; clubs.value = []; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => { ctrl?.abort(); lookup?.abort() })
</script>

<template>
  <div class="art-page">
    <ArtSearchBar class="art-search-card">
      <el-select v-model="clubId" filterable remote :remote-method="loadClubs" :disabled="saving" style="width:260px" @change="load()">
        <el-option label="全局默认" value="0" />
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName + ' · ' + c.clubId" :value="c.clubId" />
      </el-select>
      <template #actions>
        <ArtButton :icon="Refresh" :loading="loading" :disabled="saving" @click="load()">刷新</ArtButton>
      <ArtButton v-if="superAdmin && ready && slots.length < 5" :disabled="saving" @click="addSlot">新增入口</ArtButton>
      <ArtButton v-if="superAdmin" :disabled="!ready || !slots.length" type="primary" :icon="Check" :loading="saving" @click="save">{{ clubId === '0' ? '保存全局配置' : '保存门店配置' }}</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="section" v-if="ready" class="art-table-card">
      <strong>{{ inherited ? '当前继承全局 · 保存后门店独立配置' : '首页入口预览' }}</strong>
      <ol v-if="preview.length" class="shortcut-preview">
        <li v-for="item in preview" :key="item.slotNo">
          <b>{{ item.title || '未命名' }}</b>
          <span>{{ actionOptions.find(o => o.value === item.actionType)?.label }} {{ item.actionTarget }}</span>
        </li>
      </ol>
      <el-empty v-else description="未启用入口" :image-size="48" />
    </ArtCard>
    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="五宫格配置"
        :show-add="false"
        :searchable="false"
        :loading="loading"
        @refresh="load()"
      />
      <ArtTable :loading="loading" :data="slots" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
        <el-table-column prop="slotNo" label="槽位" width="70" align="center" />
        <el-table-column label="显示名称" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.title" maxlength="16" :disabled="!superAdmin || saving" />
          </template>
        </el-table-column>
        <el-table-column label="图标标识" min-width="180">
          <template #default="{ row }">
            <el-select v-model="row.iconKey" style="width:100%" :disabled="!superAdmin || saving">
              <el-option v-for="o in iconOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="跳转功能" min-width="180">
          <template #default="{ row }">
            <el-select v-model="row.actionType" @change="row.actionTarget = ''" style="width:100%" :disabled="!superAdmin || saving">
              <el-option v-for="o in actionOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="跳转 ID" min-width="140">
          <template #default="{ row }">
            <el-input v-if="row.actionType === 'PRODUCT' || row.actionType === 'NOTICE'" v-model="row.actionTarget" maxlength="19" :placeholder="row.actionType === 'PRODUCT' ? '必填商品 ID' : '可选公告 ID'" :disabled="!superAdmin || saving" />
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="110" align="center">
          <template #default="{ row }">
            <el-input-number v-model="row.sortOrder" :min="0" :max="99" size="small" controls-position="right" style="width:80px" :disabled="!superAdmin || saving" />
          </template>
        </el-table-column>
        <el-table-column label="显示" width="84" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" :disabled="!superAdmin || saving" />
          </template>
        </el-table-column>
      </ArtTable>
    </ArtCard>
  </div>
</template>

<style scoped>
.shortcut-preview { display: flex; gap: 12px; flex-wrap: wrap; margin: 16px 0 0; padding: 0; list-style: none; text-align: center; }
.shortcut-preview li { flex: 1 1 112px; border-top: 2px solid var(--accent); padding: 14px 6px 4px; overflow-wrap: anywhere; }
.shortcut-preview span { display: block; font-size: 12px; margin-top: 6px; color: var(--muted); }
</style>
