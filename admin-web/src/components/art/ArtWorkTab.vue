<!-- Art Design Pro · layouts/art-work-tab · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArrowDown, Back, CircleClose, Close, Refresh, Right } from '@element-plus/icons-vue'
import type { AdminRouteId, RouteOptions } from '../../core/routes'

export interface VisitedTab {
  id: AdminRouteId
  title: string
  affix?: boolean
  options: RouteOptions
}

const props = withDefaults(defineProps<{
  tabs: readonly VisitedTab[]
  activeId: AdminRouteId | undefined
  tabStyle?: 'card' | 'google'
}>(), {
  tabStyle: 'card',
})

const emit = defineEmits<{
  (e: 'select', id: AdminRouteId): void
  (e: 'refresh', id?: AdminRouteId): void
  (e: 'close', id: AdminRouteId): void
  (e: 'close-left', id?: AdminRouteId): void
  (e: 'close-right', id?: AdminRouteId): void
  (e: 'close-others', id?: AdminRouteId): void
  (e: 'close-all'): void
}>()

const track = ref<HTMLElement>()
const menuVisible = ref(false)
const menuPos = ref({ x: 0, y: 0 })
const menuTargetId = ref<AdminRouteId | undefined>()

function capabilities(id: AdminRouteId | undefined) {
  const idx = id ? props.tabs.findIndex(t => t.id === id) : -1
  const target = idx >= 0 ? props.tabs[idx] : undefined
  return {
    canClose: Boolean(target && !target.affix),
    canCloseLeft: idx > 0 && props.tabs.slice(0, idx).some(t => !t.affix),
    canCloseRight: idx >= 0 && props.tabs.slice(idx + 1).some(t => !t.affix),
    canCloseOthers: props.tabs.some(t => !t.affix && t.id !== id),
    canCloseAll: props.tabs.some(t => !t.affix),
  }
}

const activeCaps = computed(() => capabilities(props.activeId))
const menuCaps = computed(() => capabilities(menuTargetId.value))

function scrollTabs(event: WheelEvent) {
  const el = track.value
  if (!el || event.ctrlKey || event.deltaX || !event.deltaY || el.scrollWidth <= el.clientWidth) return
  event.preventDefault()
  el.scrollLeft += event.deltaY * (event.deltaMode === 1 ? 16 : 1)
}

function openContextMenu(event: MouseEvent, tab: VisitedTab) {
  menuTargetId.value = tab.id
  const menuW = 160
  const menuH = 220
  menuPos.value = {
    x: Math.min(event.clientX, Math.max(8, window.innerWidth - menuW - 8)),
    y: Math.min(event.clientY, Math.max(8, window.innerHeight - menuH - 8)),
  }
  menuVisible.value = true
}

function closeContextMenu() {
  menuVisible.value = false
}

function runAction(cmd: string, targetId?: AdminRouteId) {
  closeContextMenu()
  const id = targetId ?? props.activeId
  if (cmd === 'refresh') emit('refresh', id)
  else if (cmd === 'close' && id) emit('close', id)
  else if (cmd === 'left') emit('close-left', id)
  else if (cmd === 'right') emit('close-right', id)
  else if (cmd === 'others') emit('close-others', id)
  else if (cmd === 'all') emit('close-all')
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && menuVisible.value) closeContextMenu()
}

watch(() => props.activeId, () => {
  closeContextMenu()
  track.value?.querySelector('.activ-tab')?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}, { flush: 'post' })

onMounted(() => {
  window.addEventListener('click', closeContextMenu)
  window.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  window.removeEventListener('click', closeContextMenu)
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <nav v-if="tabs.length" class="art-work-tab" :class="'tab-' + tabStyle" aria-label="已打开页面">
    <div ref="track" class="tags-view-wrapper" @wheel="scrollTabs">
      <ul class="tabs-list">
      <li
        v-for="tab in tabs"
        :key="tab.id"
        class="art-card-xs tags-view-item"
        :class="{ 'activ-tab': tab.id === activeId }"
        @auxclick.middle.prevent="!tab.affix && emit('close', tab.id)"
        @contextmenu.prevent="openContextMenu($event, tab)"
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
    <el-dropdown trigger="click" size="small" @command="(cmd: string) => runAction(cmd)">
      <button class="tags-more">标签操作<el-icon><ArrowDown /></el-icon></button>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item command="refresh" :icon="Refresh">刷新当前页</el-dropdown-item>
          <el-dropdown-item divided command="left" :icon="Back" :disabled="!activeCaps.canCloseLeft">关闭左侧标签</el-dropdown-item>
          <el-dropdown-item command="right" :icon="Right" :disabled="!activeCaps.canCloseRight">关闭右侧标签</el-dropdown-item>
          <el-dropdown-item command="others" :icon="Close" :disabled="!activeCaps.canCloseOthers">关闭其他标签</el-dropdown-item>
          <el-dropdown-item command="all" :icon="CircleClose" :disabled="!activeCaps.canCloseAll">关闭全部标签</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
    <Teleport to="body">
      <div
        v-if="menuVisible"
        class="tab-context-menu"
        role="menu"
        :style="{ left: menuPos.x + 'px', top: menuPos.y + 'px' }"
        @click.stop
      >
        <button type="button" role="menuitem" @click="runAction('refresh', menuTargetId)">
          <ElIcon :size="14"><Refresh /></ElIcon>刷新页面
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canClose" @click="runAction('close', menuTargetId)">
          <ElIcon :size="14"><Close /></ElIcon>关闭当前
        </button>
        <div class="tab-context-divider" />
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseLeft" @click="runAction('left', menuTargetId)">
          <ElIcon :size="14"><Back /></ElIcon>关闭左侧
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseRight" @click="runAction('right', menuTargetId)">
          <ElIcon :size="14"><Right /></ElIcon>关闭右侧
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseOthers" @click="runAction('others', menuTargetId)">
          <ElIcon :size="14"><Close /></ElIcon>关闭其他
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseAll" @click="runAction('all', menuTargetId)">
          <ElIcon :size="14"><CircleClose /></ElIcon>关闭全部
        </button>
      </div>
    </Teleport>
  </nav>
</template>

<style scoped>
.tabs-list { display: flex; gap: 6px; padding: 0; margin: 0; list-style: none; }

.art-work-tab, .tags-view-wrapper, .tags-view-item, button { display: flex; align-items: center; gap: 7px; }
.art-work-tab { flex: none; min-height: 46px; padding: 0 var(--space); border-bottom: 1px solid var(--line); background: var(--surface); }
.tags-view-wrapper { min-width: 0; overflow-x: auto; padding: 4px 0; flex: 1; scrollbar-width: thin; }
.tags-view-item { transition: border-color .2s, color .2s, background-color .2s; flex: none; border-radius: 8px; border: 1px solid var(--line); color: var(--muted); font-size: 13px; white-space: nowrap; gap: 0; }
.tags-view-item.activ-tab { color: var(--chart); background: var(--accent-soft); border-color: transparent; }
.tab-google { align-items: flex-end; }
.tab-google .tags-view-wrapper { padding: 6px 0 0; }
.tab-google .tags-view-item { border-radius: 10px 10px 0 0; border-bottom: 0; border-color: transparent; }
.tab-google .tags-view-item:hover { background: var(--surface-subtle); }
.tab-google .tags-view-item.activ-tab { background: var(--accent-soft); color: var(--chart); }
button { cursor: pointer; font: inherit; color: inherit; background: none; border: 0; padding: 0 10px; height: 32px; }
button:hover, .tags-more:hover { color: var(--chart); }
.tags-dot { width: 6px; height: 6px; border-radius: 50%; background: currentColor; }
.tags-close { padding-left: 0; }
.tags-close:hover { color: var(--danger); }
.tags-more { padding: 0 0 0 6px; gap: 4px; cursor: pointer; white-space: nowrap; font-size: 12px; color: var(--muted); align-self: center; }
:global(html[data-density="compact"] .art-work-tab) { min-height: 40px; }
.tab-context-menu {
  position: fixed;
  z-index: 2500;
  min-width: 148px;
  padding: 6px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: var(--surface);
  box-shadow: 0 8px 24px rgb(0 0 0 / 12%);
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.tab-context-menu button {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  height: 32px;
  padding: 0 10px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--ink);
  font-size: 13px;
  cursor: pointer;
}
.tab-context-menu button:hover:not(:disabled) {
  background: var(--accent-soft);
  color: var(--chart);
}
.tab-context-menu button:disabled {
  color: var(--muted);
  opacity: .5;
  cursor: not-allowed;
}
.tab-context-divider {
  height: 1px;
  margin: 4px 6px;
  background: var(--line);
}
@media(max-width:700px) { .art-work-tab { padding: 0 12px; } }
</style>
