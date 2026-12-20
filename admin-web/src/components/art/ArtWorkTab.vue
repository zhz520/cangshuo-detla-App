<!-- Art Design Pro · layouts/art-work-tab · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArrowDown, Close } from '@element-plus/icons-vue'
import type { AdminRouteId, RouteOptions } from '../../core/routes'

export interface VisitedTab {
  id: AdminRouteId
  title: string
  affix?: boolean
  options: RouteOptions
}

const props = defineProps<{
  tabs: readonly VisitedTab[]
  activeId: AdminRouteId | undefined
}>()

const track = ref<HTMLElement>()
const canCloseOthers = computed(() => props.tabs.some(t => !t.affix && t.id !== props.activeId))
function scrollTabs(event: WheelEvent) {
  const el = track.value
  if (!el || event.ctrlKey || event.deltaX || !event.deltaY || el.scrollWidth <= el.clientWidth) return
  event.preventDefault()
  el.scrollLeft += event.deltaY * (event.deltaMode === 1 ? 16 : 1)
}
watch(() => props.activeId, () => {
  track.value?.querySelector('.activ-tab')?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}, { flush: 'post' })

const emit = defineEmits<{
  (e: 'select', id: AdminRouteId): void
  (e: 'close', id: AdminRouteId): void
  (e: 'close-others'): void
  (e: 'close-all'): void
}>()
</script>

<template>
  <nav v-if="tabs.length" class="art-work-tab tab-card" aria-label="已打开页面">
    <div ref="track" class="tags-view-wrapper" @wheel="scrollTabs">
      <ul class="tabs-list">
      <li
        v-for="tab in tabs"
        :key="tab.id"
        class="art-card-xs tags-view-item"
        :class="{ 'activ-tab': tab.id === activeId }"
        @auxclick.middle.prevent="!tab.affix && emit('close', tab.id)"
      >
        <button class="tags-title" :aria-current="tab.id === activeId ? 'page' : undefined" @click="emit('select', tab.id)">
          <span v-if="tab.id === activeId" class="tags-dot" />{{ tab.title }}
        </button>
        <button v-if="!tab.affix" class="tags-close" :aria-label="'关闭' + tab.title" @click="emit('close', tab.id)">
          <el-icon :size="13"><Close /></el-icon>
        </button>
      </li>
      </ul>
    </div>
    <el-dropdown trigger="click" size="small" @command="(cmd: string) => cmd === 'others' ? emit('close-others') : emit('close-all')">
      <button class="tags-more">标签操作<el-icon><ArrowDown /></el-icon></button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="others" :disabled="!canCloseOthers">关闭其他标签</el-dropdown-item>
          <el-dropdown-item command="all" :disabled="!tabs.some(t => !t.affix)">关闭全部标签</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </nav>
</template>

<style scoped>
.tabs-list { display: flex; gap: 6px; padding: 0; margin: 0; list-style: none; }

.art-work-tab, .tags-view-wrapper, .tags-view-item, button { display: flex; align-items: center; gap: 7px; }
.art-work-tab { flex: none; min-height: 46px; padding: 0 var(--space); border-bottom: 1px solid var(--line); background: var(--surface); }
.tags-view-wrapper { min-width: 0; overflow-x: auto; padding: 4px 0; flex: 1; scrollbar-width: thin; }
.tags-view-item { transition: border-color .2s, color .2s; flex: none; border-radius: 8px; border: 1px solid var(--line); color: var(--muted); font-size: 13px; white-space: nowrap; gap: 0; }
.tags-view-item.activ-tab { color: var(--chart); background: var(--accent-soft); border-color: transparent; }
button { cursor: pointer; font: inherit; color: inherit; background: none; border: 0; padding: 0 10px; height: 32px; }
button:hover, .tags-more:hover { color: var(--chart); }
.tags-dot { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.tags-close { padding-left: 0; }
.tags-close:hover { color: var(--danger); }
.tags-more { padding: 0 0 0 6px; gap: 4px; cursor: pointer; white-space: nowrap; font-size: 12px; color: var(--muted); }
:global(html[data-density="compact"] .art-work-tab) { min-height: 40px; }
@media(max-width:700px) { .art-work-tab { padding: 0 12px; } }
</style>
