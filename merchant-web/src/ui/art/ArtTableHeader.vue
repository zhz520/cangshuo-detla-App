<!-- Adapted from Art Design Pro · tables/art-table-header · MIT · see public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue'
import { ElDropdown, ElDropdownMenu, ElDropdownItem } from 'element-plus/es/components/dropdown/index'
import { ElPopover } from 'element-plus/es/components/popover/index'
import { ElCheckboxGroup, ElCheckbox } from 'element-plus/es/components/checkbox/index'
import { ElTooltip } from 'element-plus/es/components/tooltip/index'
import ArtButton from './ArtButton.vue'
import ArtIconButton from './ArtIconButton.vue'

const tableSizeOptions = [
  { value: 'small', label: '紧凑' },
  { value: 'default', label: '常规' },
  { value: 'large', label: '宽松' },
] as const
type TableSize = (typeof tableSizeOptions)[number]['value']

const tableSize = defineModel<TableSize>('tableSize', { default: 'default' })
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
  loading?: boolean
  showSearch?: boolean
  searchable?: boolean
  showStripe?: boolean
  showBorder?: boolean
  showFullscreen?: boolean
  showRefresh?: boolean
}>(), {
  loading: false,
  showSearch: true,
  searchable: false,
  showStripe: true,
  showBorder: true,
  showFullscreen: true,
  showRefresh: true,
})

const emit = defineEmits<{
  refresh: []
  'toggle-search': []
}>()
</script>

<template>
  <div class="art-table-header-opts">
    <div class="art-table-header-left">
      <h2 v-if="title">{{ title }}</h2>
      <slot name="left" />
    </div>
    <div class="art-table-header-right">
      <slot name="right" />
      <ElDropdown trigger="click" @command="(cmd: string) => tableSize = cmd as TableSize">
        <span>
          <ArtIconButton icon="density" aria-label="表格密度" title="表格密度" />
        </span>
        <template #dropdown>
          <ElDropdownMenu>
            <ElDropdownItem
              v-for="item in tableSizeOptions"
              :key="item.value"
              :command="item.value"
              :disabled="tableSize === item.value"
            >
              {{ item.label }}
            </ElDropdownItem>
          </ElDropdownMenu>
        </template>
      </ElDropdown>
      <ElTooltip v-if="showStripe" :content="stripe ? '关闭斑马纹' : '开启斑马纹'" placement="top">
        <ArtIconButton icon="stripe" aria-label="斑马纹" :aria-pressed="stripe" @click="stripe = !stripe" />
      </ElTooltip>
      <ElTooltip v-if="showBorder" :content="border ? '隐藏边框' : '显示边框'" placement="top">
        <ArtIconButton icon="border" aria-label="表格边框" :aria-pressed="border" @click="border = !border" />
      </ElTooltip>
      <ElPopover v-if="optionalColumns?.length" trigger="click" placement="bottom-end" :width="196">
        <template #reference>
          <span>
            <ArtIconButton icon="columns" aria-label="显示列" title="显示列" />
          </span>
        </template>
        <div class="art-columns-caption">
          <strong>显示列</strong>
          <ArtButton type="primary" link size="small" @click="visible = [...optionalColumns]">恢复默认</ArtButton>
        </div>
        <ElCheckboxGroup v-model="visible" class="art-columns-list" aria-label="可选列">
          <ElCheckbox v-for="field in optionalColumns" :key="field" :value="field">{{ field }}</ElCheckbox>
        </ElCheckboxGroup>
      </ElPopover>
      <ElTooltip v-if="searchable" :content="showSearch ? '隐藏搜索' : '显示搜索'" placement="top">
        <ArtIconButton icon="search" :aria-label="showSearch ? '隐藏搜索' : '显示搜索'" :aria-pressed="showSearch" @click="emit('toggle-search')" />
      </ElTooltip>
      <ElTooltip v-if="showFullscreen" :content="fullscreen ? '退出表格全屏 (Esc)' : '表格全屏'" placement="top">
        <ArtIconButton
          :icon="fullscreen ? 'exit-fullscreen' : 'fullscreen'"
          :aria-label="fullscreen ? '退出表格全屏' : '表格全屏'"
          :aria-pressed="fullscreen"
          @click="fullscreen = !fullscreen"
        />
      </ElTooltip>
      <ElTooltip v-if="showRefresh" content="刷新" placement="top">
        <ArtIconButton icon="refresh" aria-label="刷新列表" :disabled="loading" @click="emit('refresh')" />
      </ElTooltip>
    </div>
  </div>
</template>
