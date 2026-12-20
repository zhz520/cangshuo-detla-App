<!-- Art Design Pro · tables/art-table · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <div class="art-table" :class="{ 'is-empty': isEmpty }" :aria-busy="loading">
    <ElTable v-bind="mergedTableProps">
      <ElTableColumn v-for="col in shownColumns" :key="col.prop" :prop="col.prop" :label="col.label"
        :min-width="col.minWidth" :align="col.align">
        <template #default="slotScope">
          <slot :name="col.prop" :row="slotScope.row" :$index="slotScope.$index"/>
        </template>
      </ElTableColumn>
      <template #empty>
        <div v-if="loading"></div>
        <ArtEmpty v-else>{{ emptyText }}</ArtEmpty>
      </template>
    </ElTable>
    <Transition name="fade"><ArtLoading v-if="loading" mask /></Transition>
  </div>
</template>

<script setup lang="ts" generic="T extends object">
import { computed } from 'vue'
import { ElTable, ElTableColumn } from 'element-plus/es/components/table/index'
import ArtEmpty from './ArtEmpty.vue'
import ArtLoading from './ArtLoading.vue'

interface ColumnOption {
  prop: string
  label: string
  minWidth: number
  align?: 'left' | 'right' | 'center'
  optional?: boolean
}
interface ArtTableProps {
  data: readonly T[]
  columns: ColumnOption[]
  rowKey: string | ((row: T) => string)
  emptyText?: string
  loading?: boolean
  size?: 'small' | 'default' | 'large'
  stripe?: boolean
  border?: boolean
  visibleColumns?: readonly string[]
}
const props = withDefaults(defineProps<ArtTableProps>(), {
  emptyText: '暂无数据',
  loading: false,
  size: 'default',
  stripe: true,
  border: false,
})
defineSlots<Record<string, (scope:{ row:T; $index:number })=>unknown>>()
const isEmpty = computed(() => props.data.length === 0)
const shownColumns = computed(() => {
  if (!props.visibleColumns) return props.columns
  return props.columns.filter(c => !c.optional || props.visibleColumns!.includes(c.label))
})
// Keep the server's cursor and filtering semantics; never sort a partial result as a full dataset.
const mergedTableProps = computed(() => ({
  data: [...props.data],
  rowKey: props.rowKey,
  size: props.size,
  stripe: props.stripe,
  border: props.border,
  fit: true,
  showHeader: true,
  scrollbarAlwaysOn: true
}))

</script>
