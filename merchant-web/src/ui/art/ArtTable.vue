<!-- Art Design Pro · tables/art-table · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <div class="art-table" :class="{ 'is-empty': isEmpty }">
    <ElTable v-bind="mergedTableProps">
      <ElTableColumn v-for="col in columns" :key="col.prop" :prop="col.prop" :label="col.label"
        :min-width="col.minWidth" :align="col.align">
        <template #default="slotScope">
          <slot :name="col.prop" :row="slotScope.row" :$index="slotScope.$index"/>
        </template>
      </ElTableColumn>
      <template #empty><ArtEmpty>{{ emptyText }}</ArtEmpty></template>
    </ElTable>
  </div>
</template>

<script setup lang="ts" generic="T extends object">
import { computed } from 'vue'
import { ElTable, ElTableColumn } from 'element-plus/es/components/table/index'
import ArtEmpty from './ArtEmpty.vue'

interface ColumnOption {
  prop: string
  label: string
  minWidth: number
  align?: 'left' | 'right' | 'center'
}
interface ArtTableProps {
  data: readonly T[]
  columns: ColumnOption[]
  rowKey: string | ((row: T) => string)
  emptyText?: string
}
const props = withDefaults(defineProps<ArtTableProps>(), { emptyText: '暂无数据' })
defineSlots<Record<string, (scope:{ row:T; $index:number })=>unknown>>()
const isEmpty = computed(() => props.data.length === 0)
// Keep the server's cursor and filtering semantics; never sort a partial result as a full dataset.
const mergedTableProps = computed(() => ({
  data: [...props.data],
  rowKey: props.rowKey,
  fit: true,
  showHeader: true,
  scrollbarAlwaysOn: true
}))

</script>
