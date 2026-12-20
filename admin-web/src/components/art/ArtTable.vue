<!-- Art Design Pro · tables/art-table · MIT · public/art-design-pro.LICENSE.txt -->
<template>
  <div class="art-table" :class="{ 'is-empty': isEmpty }" :aria-busy="loading">
    <ElTable ref="elTableRef" v-bind="mergedTableProps()">
      <template v-if="$slots.default" #default><slot /></template>

      <template #empty>
        <div v-if="loading"></div>
        <ElEmpty v-else :description="emptyText" :image-size="120" />
      </template>
    </ElTable>

    <Transition name="fade"><ArtLoading v-if="loading" mask /></Transition>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useAttrs } from 'vue'
import type { TableInstance } from 'element-plus'
import ArtLoading from './ArtLoading.vue'

defineOptions({ inheritAttrs: false })
const props = withDefaults(defineProps<{
  data: readonly unknown[]
  loading?: boolean
  emptyText?: string
  size?: 'small' | 'default' | 'large'
}>(), { emptyText: '暂无数据' })
const attrs = useAttrs()
const elTableRef = ref<TableInstance | null>(null)
const isEmpty = computed(() => props.data?.length === 0)
// useAttrs is not reactive in computed getters. Forward listeners on every render.
function mergedTableProps() {
  return { ...attrs, data: props.data as object[], size: props.size }
}
defineExpose({ elTableRef, clearSelection: () => elTableRef.value?.clearSelection() })
</script>

<style scoped>
.art-table { position: relative; width: 100%; min-width: 0; }
.art-table.is-empty :deep(.el-table__empty-block) { min-height: 155px; }
.art-table.is-empty :deep(.el-table__empty-text) { line-height: 1.6; }
.art-table :deep(.el-table__body-wrapper tbody) { animation: art-appear .25s ease-out; }
</style>
