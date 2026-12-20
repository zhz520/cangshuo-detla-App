<!-- Art Design Pro · layouts/art-work-tab · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <nav class="merchant-tabs" :class="'tab-' + tabStyle" aria-label="已打开的页面">
    <div class="merchant-tabs-track" ref="scrollRef" @wheel="onWheel">
      <ul ref="tabsRef">
        <li
          v-for="(item,index) in list"
          :key="item.id"
          :id="'scroll-li-'+index"
          class="art-card-xs tab-group"
          :class="{'activ-tab':item.id===activeTab}"
          @auxclick.middle.prevent="item.id!=='m1.home' && emit('close',item.id)"
          @contextmenu.prevent="openContextMenu($event, item.id)"
        >
          <ArtButton class="merchant-tab" :aria-current="item.id===activeTab?'page':undefined" @click="emit('navigate',item.id)">
            <span v-if="item.id===activeTab" class="tab-dot" />{{ item.title }}
          </ArtButton>
          <ArtIconButton v-if="item.id!=='m1.home'" icon="close" :aria-label="'关闭'+item.title" @click.stop="emit('close',item.id)"/>
        </li>
      </ul>
    </div>
    <ElDropdown trigger="click" size="small" @command="(cmd: string) => runAction(cmd)">
      <button type="button" class="tabs-more" aria-label="标签操作">
        <span>标签操作</span><UiIcon name="chevron-down"/>
      </button>
      <template #dropdown>
        <ElDropdownMenu>
          <ElDropdownItem command="refresh">刷新当前页</ElDropdownItem>
          <ElDropdownItem divided command="left" :disabled="!activeCaps.canCloseLeft">关闭左侧标签</ElDropdownItem>
          <ElDropdownItem command="right" :disabled="!activeCaps.canCloseRight">关闭右侧标签</ElDropdownItem>
          <ElDropdownItem command="others" :disabled="!activeCaps.canCloseOthers">关闭其他标签</ElDropdownItem>
          <ElDropdownItem command="all" :disabled="!activeCaps.canCloseAll">关闭全部标签</ElDropdownItem>
        </ElDropdownMenu>
      </template>
    </ElDropdown>
    <Teleport to="body">
      <div
        v-if="menuVisible"
        class="tab-context-menu"
        role="menu"
        :style="{ left: menuPos.x + 'px', top: menuPos.y + 'px' }"
        @click.stop
      >
        <button type="button" role="menuitem" @click="runAction('refresh', menuTargetId)">
          <UiIcon name="refresh"/>刷新页面
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canClose" @click="runAction('close', menuTargetId)">
          <UiIcon name="close"/>关闭当前
        </button>
        <div class="tab-context-divider"/>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseLeft" @click="runAction('left', menuTargetId)">
          <UiIcon name="chevron-left"/>关闭左侧
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseRight" @click="runAction('right', menuTargetId)">
          <UiIcon name="chevron-right"/>关闭右侧
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseOthers" @click="runAction('others', menuTargetId)">
          <UiIcon name="close"/>关闭其他
        </button>
        <button type="button" role="menuitem" :disabled="!menuCaps.canCloseAll" @click="runAction('all', menuTargetId)">
          <UiIcon name="close-circle"/>关闭全部
        </button>
      </div>
    </Teleport>
  </nav>
</template>
<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElDropdown, ElDropdownMenu, ElDropdownItem } from 'element-plus/es/components/dropdown/index'
import ArtIconButton from './ArtIconButton.vue'
import UiIcon from '../UiIcon.vue'
import type { MerchantRouteId } from '../../core/routes.ts'

const props = withDefaults(defineProps<{
  list: { id: MerchantRouteId; title: string }[]
  activeTab?: MerchantRouteId
  tabStyle?: 'card' | 'google'
}>(), {
  tabStyle: 'card',
})

const emit = defineEmits<{
  navigate: [id: MerchantRouteId]
  refresh: [id?: MerchantRouteId]
  close: [id: MerchantRouteId]
  'close-left': [id?: MerchantRouteId]
  'close-right': [id?: MerchantRouteId]
  'close-others': [id?: MerchantRouteId]
  'close-all': []
}>()

const scrollRef = ref<HTMLElement>(), tabsRef = ref<HTMLElement>()
const menuVisible = ref(false)
const menuPos = ref({ x: 0, y: 0 })
const menuTargetId = ref<MerchantRouteId | undefined>()

function capabilities(id?: MerchantRouteId) {
  const idx = id ? props.list.findIndex(t => t.id === id) : -1
  const target = idx >= 0 ? props.list[idx] : undefined
  return {
    canClose: Boolean(target && target.id !== 'm1.home'),
    canCloseLeft: idx > 0 && props.list.slice(0, idx).some(t => t.id !== 'm1.home'),
    canCloseRight: idx >= 0 && props.list.slice(idx + 1).some(t => t.id !== 'm1.home'),
    canCloseOthers: props.list.some(t => t.id !== 'm1.home' && t.id !== id),
    canCloseAll: props.list.some(t => t.id !== 'm1.home'),
  }
}

const activeCaps = computed(() => capabilities(props.activeTab))
const menuCaps = computed(() => capabilities(menuTargetId.value))

function openContextMenu(event: MouseEvent, id: MerchantRouteId) {
  menuTargetId.value = id
  const menuW = 156, menuH = 220
  menuPos.value = {
    x: Math.min(event.clientX, Math.max(8, window.innerWidth - menuW - 8)),
    y: Math.min(event.clientY, Math.max(8, window.innerHeight - menuH - 8)),
  }
  menuVisible.value = true
}

function closeContextMenu() { menuVisible.value = false }

function runAction(cmd: string, targetId?: MerchantRouteId) {
  closeContextMenu()
  const id = targetId ?? props.activeTab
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

watch(() => props.activeTab, async () => {
  closeContextMenu()
  await nextTick()
  tabsRef.value?.querySelector('[aria-current]')?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}, { immediate: true })

function onWheel(e: WheelEvent) {
  const el = scrollRef.value
  if (!el || e.ctrlKey || e.deltaX || el.scrollWidth <= el.clientWidth) return
  e.preventDefault()
  el.scrollLeft += e.deltaY
}

onMounted(() => {
  window.addEventListener('click', closeContextMenu)
  window.addEventListener('keydown', onKeydown)
})
onBeforeUnmount(() => {
  window.removeEventListener('click', closeContextMenu)
  window.removeEventListener('keydown', onKeydown)
})
</script>
