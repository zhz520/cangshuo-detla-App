<!-- Adapted from Art Design Pro @ f3aaf58eec1a0e988f162352c33862327a484f95 · MIT · see public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue'
import ArtButton from './ArtButton.vue'
import { Delete, Edit, FullScreen, Grid, Menu, Operation, Plus, Refresh, Search, Sort } from '@element-plus/icons-vue'

const tableSizeOptions = [
  { value: 'small', label: '紧凑' },
  { value: 'default', label: '常规' },
  { value: 'large', label: '宽松' },
] as const
type TableSize = (typeof tableSizeOptions)[number]['value']
const tableSize = defineModel<TableSize>('tableSize', { default: 'default' })
function handleTableSizeChange(command: TableSize) {
  tableSize.value = command
}

const visible = defineModel<string[]>('visible', { default: () => [] })
const stripe = defineModel<boolean>('stripe', { default: true })
const border = defineModel<boolean>('border', { default: false })
const fullscreen = defineModel<boolean>('fullscreen', { default: false })

function onEsc(e: KeyboardEvent) {
  if (e.key === 'Escape' && fullscreen.value) fullscreen.value = false
}

watch(fullscreen, active => {
  if (active) window.addEventListener('keydown', onEsc)
  else window.removeEventListener('keydown', onEsc)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onEsc)
})

withDefaults(defineProps<{
  title?: string
  optionalColumns?: readonly string[]
  error?: string
  showAdd?: boolean
  showEdit?: boolean
  showDelete?: boolean
  selectedCount?: number
  loading?: boolean
  showSearch?: boolean
  searchable?: boolean
  showStripe?: boolean
  showBorder?: boolean
  showFullscreen?: boolean
}>(), {
  showAdd: true,
  showEdit: false,
  showDelete: false,
  selectedCount: 0,
  loading: false,
  showSearch: true,
  searchable: true,
  showStripe: true,
  showBorder: true,
  showFullscreen: true,
})

const emit = defineEmits<{
  (e: 'add'): void
  (e: 'edit'): void
  (e: 'delete'): void
  (e: 'refresh'): void
  (e: 'toggle-search'): void
  (e: 'clear-selection'): void
}>()
</script>

<template>
  <div class="art-table-header-opts">
    <div class="art-table-header-left">
      <h2 v-if="title">{{ title }}</h2>
      <button v-if="selectedCount" class="selection" type="button" aria-label="清除选择" @click="emit('clear-selection')">
        已选 {{ selectedCount }} 条 <span aria-hidden="true">×</span>
      </button>
      <ArtButton v-if="showAdd" type="primary" size="small" :icon="Plus" @click="emit('add')">新增</ArtButton>
      <ArtButton
        v-if="showEdit"
        type="success"
        size="small"
        :icon="Edit"
        :disabled="selectedCount !== 1"
        @click="emit('edit')"
      >
        修改
      </ArtButton>
      <ArtButton
        v-if="showDelete"
        type="danger"
        size="small"
        :icon="Delete"
        :disabled="selectedCount === 0"
        @click="emit('delete')"
      >
        删除{{ selectedCount > 0 ? ` (${selectedCount})` : '' }}
      </ArtButton>
      <slot name="left" />
    </div>
    <div class="art-table-header-right">
      <slot name="right" />
      <ElDropdown trigger="click" @command="handleTableSizeChange">
        <ArtButton size="small" aria-label="表格密度" title="表格密度" link :icon="Sort" />
        <template #dropdown>
          <ElDropdownMenu>
            <ElDropdownItem v-for="item in tableSizeOptions"
                :key="item.value"
                :command="item.value"
                :disabled="tableSize === item.value"
              >
                {{ item.label }}
            </ElDropdownItem>
          </ElDropdownMenu>
        </template>
      </ElDropdown>
      <el-tooltip v-if="showStripe" :content="stripe ? '关闭斑马纹' : '开启斑马纹'" placement="top">
        <ArtButton size="small" aria-label="斑马纹" :aria-pressed="stripe" link :icon="Menu" @click="stripe = !stripe" />
      </el-tooltip>
      <el-tooltip v-if="showBorder" :content="border ? '隐藏边框' : '显示边框'" placement="top">
        <ArtButton size="small" aria-label="表格边框" :aria-pressed="border" link :icon="Grid" @click="border = !border" />
      </el-tooltip>
      <el-popover v-if="optionalColumns?.length" trigger="click" placement="bottom-end" :width="196">
        <template #reference>
          <ArtButton size="small" aria-label="显示列" title="显示列" link :icon="Operation" />
        </template>
        <div class="columns-caption">
          <strong>显示列</strong>
          <ArtButton type="primary" link @click="visible = [...optionalColumns]">恢复默认</ArtButton>
        </div>
        <el-checkbox-group v-model="visible" class="columns" aria-label="可选列">
          <el-checkbox v-for="field in optionalColumns" :key="field" :value="field">{{ field }}</el-checkbox>
        </el-checkbox-group>
      </el-popover>
      <el-tooltip v-if="searchable" :content="showSearch ? '隐藏搜索' : '显示搜索'" placement="top">
        <ArtButton size="small" :aria-label="showSearch ? '隐藏搜索' : '显示搜索'" :aria-pressed="showSearch" link :icon="Search" @click="emit('toggle-search')" />
      </el-tooltip>
      <el-tooltip v-if="showFullscreen" :content="fullscreen ? '退出表格全屏 (Esc)' : '表格全屏'" placement="top">
        <ArtButton size="small" :aria-label="fullscreen ? '退出表格全屏' : '表格全屏'" :aria-pressed="fullscreen" link :icon="FullScreen" @click="fullscreen = !fullscreen" />
      </el-tooltip>
      <el-tooltip content="刷新" placement="top">
        <ArtButton size="small" aria-label="刷新列表" link :icon="Refresh" :loading="loading" @click="emit('refresh')" />
      </el-tooltip>
    </div>
  </div>
  <div v-if="error" class="ui-error" role="alert">
    {{ error }}
    <ArtButton type="primary" link @click="emit('refresh')">重新加载</ArtButton>
  </div>
</template>

<style scoped>
.columns-caption { display: flex; align-items: center; justify-content: space-between; margin-bottom: 6px; }
.columns { display: grid; }
h2 { margin: 0 6px 0 0; font-size: 16px; font-weight: 600; }
.selection { border: 0; color: var(--chart); font-size: 13px; padding: 3px 8px; background: var(--accent-soft); border-radius: 7px; cursor: pointer; }
.selection span { font-size: 16px; margin-left: 4px; }
.art-table-header-right :deep(.el-button.is-link) { min-width: 30px; height: 32px; font-size: 17px; color: var(--muted); }
.art-table-header-right :deep(.el-button.is-link:hover),
.art-table-header-right :deep([aria-pressed=true]) { color: var(--chart); }
.ui-error { margin-bottom: 12px; }
</style>
