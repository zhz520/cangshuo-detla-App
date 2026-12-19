<script setup lang="ts">
import { Close } from '@element-plus/icons-vue'
import type { AdminRouteId } from '../../core/routes'

export interface VisitedTab {
  id: AdminRouteId
  title: string
  affix?: boolean
}

defineProps<{
  tabs: readonly VisitedTab[]
  activeId: AdminRouteId | undefined
}>()

const emit = defineEmits<{
  (e: 'select', id: AdminRouteId): void
  (e: 'close', id: AdminRouteId): void
  (e: 'close-others'): void
  (e: 'close-all'): void
}>()
</script>

<template>
  <div class="tags-view-container">
    <div class="tags-view-wrapper">
      <div
        v-for="tab in tabs"
        :key="tab.id"
        class="tags-view-item"
        :class="{ active: tab.id === activeId }"
        @click="emit('select', tab.id)"
      >
        <span v-if="tab.id === activeId" class="tags-dot" />
        <span class="tags-title">{{ tab.title }}</span>
        <el-icon
          v-if="!tab.affix"
          class="tags-close"
          :size="12"
          @click.stop="emit('close', tab.id)"
        >
          <Close />
        </el-icon>
      </div>
    </div>
    <el-dropdown trigger="click" size="small" @command="(cmd: string) => cmd === 'others' ? emit('close-others') : emit('close-all')">
      <span class="tags-more">标签操作</span>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="others">关闭其他标签</el-dropdown-item>
          <el-dropdown-item command="all">关闭全部标签</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</template>

<style scoped>
.tags-view-container {
  height: 36px;
  width: 100%;
  background: #ffffff;
  border-bottom: 1px solid #d8dce5;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 14px;
  flex-shrink: 0;
}
.tags-view-wrapper {
  display: flex;
  align-items: center;
  gap: 6px;
  overflow-x: auto;
  scrollbar-width: none;
  flex: 1;
}
.tags-view-wrapper::-webkit-scrollbar { display: none; }
.tags-view-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 26px;
  padding: 0 10px;
  border: 1px solid #d8dce5;
  border-radius: 3px;
  background: #ffffff;
  color: #495060;
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
  user-select: none;
  transition: border-color 0.15s, color 0.15s, background-color 0.15s;
}
.tags-view-item:hover { border-color: #409eff; color: #409eff; }
.tags-view-item.active {
  background: #409eff;
  border-color: #409eff;
  color: #ffffff;
}
.tags-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #ffffff;
}
.tags-close {
  border-radius: 50%;
  padding: 1px;
}
.tags-close:hover { background: rgba(0, 0, 0, 0.16); }
.tags-more {
  font-size: 12px;
  color: #606266;
  cursor: pointer;
  padding-left: 10px;
  white-space: nowrap;
}
.tags-more:hover { color: #409eff; }
</style>
