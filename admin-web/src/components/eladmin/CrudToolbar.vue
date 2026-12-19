<script setup lang="ts">
import { Delete, Edit, Plus, Refresh, Search } from '@element-plus/icons-vue'

withDefaults(defineProps<{
  showAdd?: boolean
  showEdit?: boolean
  showDelete?: boolean
  selectedCount?: number
  loading?: boolean
  showSearch?: boolean
}>(), {
  showAdd: true,
  showEdit: false,
  showDelete: false,
  selectedCount: 0,
  loading: false,
  showSearch: true,
})

const emit = defineEmits<{
  (e: 'add'): void
  (e: 'edit'): void
  (e: 'delete'): void
  (e: 'refresh'): void
  (e: 'toggle-search'): void
}>()
</script>

<template>
  <div class="eladmin-crud-opts">
    <div class="eladmin-crud-left">
      <el-button v-if="showAdd" type="primary" size="small" :icon="Plus" @click="emit('add')">新增</el-button>
      <el-button
        v-if="showEdit"
        type="success"
        size="small"
        :icon="Edit"
        :disabled="selectedCount !== 1"
        @click="emit('edit')"
      >
        修改
      </el-button>
      <el-button
        v-if="showDelete"
        type="danger"
        size="small"
        :icon="Delete"
        :disabled="selectedCount === 0"
        @click="emit('delete')"
      >
        删除{{ selectedCount > 0 ? ` (${selectedCount})` : '' }}
      </el-button>
      <slot name="left" />
    </div>
    <div class="eladmin-crud-right">
      <slot name="right" />
      <el-tooltip :content="showSearch ? '隐藏搜索' : '显示搜索'" placement="top">
        <el-button size="small" :icon="Search" @click="emit('toggle-search')" />
      </el-tooltip>
      <el-tooltip content="刷新" placement="top">
        <el-button size="small" :icon="Refresh" :loading="loading" @click="emit('refresh')" />
      </el-tooltip>
    </div>
  </div>
</template>
