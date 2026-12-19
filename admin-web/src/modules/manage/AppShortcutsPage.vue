<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { platformClubScope } from '../../core/decimal.ts'
import { readableError } from '../../core/api.ts'

interface ClubOpt { clubId: string; clubName: string }
interface ShortcutSlot {
  slotNo: number; title: string; iconKey: string; actionType: string; actionTarget: string; sortOrder: number; enabled: boolean
}

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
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

const defaults: ShortcutSlot[] = [
  { slotNo: 1, title: '价目表', iconKey: 'PRICE', actionType: 'PRICE_SHEET', actionTarget: '', sortOrder: 1, enabled: true },
  { slotNo: 2, title: '自助下单', iconKey: 'ORDER', actionType: 'CATEGORY', actionTarget: '', sortOrder: 2, enabled: true },
  { slotNo: 3, title: '排行榜', iconKey: 'RANK', actionType: 'RANKING', actionTarget: '', sortOrder: 3, enabled: true },
  { slotNo: 4, title: '售前客服', iconKey: 'PRESALE', actionType: 'PRESALE_CS', actionTarget: '', sortOrder: 4, enabled: true },
  { slotNo: 5, title: '售后客服', iconKey: 'AFTERSALE', actionType: 'AFTERSALE_CS', actionTarget: '', sortOrder: 5, enabled: true },
]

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
            iconKey: String(it.iconKey || 'PRICE'),
            actionType: String(it.actionType || 'PRICE_SHEET'),
            actionTarget: String(it.actionTarget || ''),
            sortOrder: Number(it.sortOrder ?? sn),
            enabled: Boolean(Number(it.enabled ?? 1)),
          })
        }
      }
      slots.value = defaults.map(d => bySlot.get(d.slotNo) ?? { ...d })
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

async function save() {
  if (!superAdmin.value || saving.value) return
  if (slots.value.some(s => !s.title.trim())) { ElMessage.warning('每个功能槽位均需填写名称'); return }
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

watch(() => session.value?.epoch, () => { void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="eladmin-page">
    <div class="eladmin-search-card">
      <el-select v-model="clubId" style="width:220px" @change="load()">
        <el-option label="全局默认配置（所有俱乐部）" value="0" />
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName + '（专属覆盖）'" :value="c.clubId" />
      </el-select>
      <el-button :icon="Refresh" :loading="loading" @click="load()">刷新</el-button>
      <el-button v-if="superAdmin" type="primary" :icon="Check" :loading="saving" @click="save">保存五宫格</el-button>
    </div>

    <div class="eladmin-table-card">
      <el-table v-loading="loading" :data="slots" border>
        <el-table-column prop="slotNo" label="槽位" width="70" align="center" />
        <el-table-column label="显示名称" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.title" maxlength="16" :disabled="!superAdmin" />
          </template>
        </el-table-column>
        <el-table-column label="图标标识" min-width="180">
          <template #default="{ row }">
            <el-select v-model="row.iconKey" style="width:100%" :disabled="!superAdmin">
              <el-option v-for="o in iconOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="跳转功能" min-width="180">
          <template #default="{ row }">
            <el-select v-model="row.actionType" style="width:100%" :disabled="!superAdmin">
              <el-option v-for="o in actionOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="附加参数（可选）" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.actionTarget" maxlength="128" placeholder="商品 ID / 参数" :disabled="!superAdmin" />
          </template>
        </el-table-column>
        <el-table-column label="排序" width="110" align="center">
          <template #default="{ row }">
            <el-input-number v-model="row.sortOrder" :min="0" :max="99" size="small" controls-position="right" style="width:80px" :disabled="!superAdmin" />
          </template>
        </el-table-column>
        <el-table-column label="显示" width="84" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.enabled" :disabled="!superAdmin" />
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>
