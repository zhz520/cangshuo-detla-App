<!-- Art Design Pro · layouts/art-menus/art-sidebar-menu, art-header-bar, art-breadcrumb, art-settings-panel · MIT -->
<script setup lang="ts">
import ArtButton from '../ui/art/ArtButton.vue'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import type { MerchantSessionView } from '../core/context.ts'
import { allowed, type MerchantRouteId } from '../core/routes.ts'
import UiIcon from '../ui/UiIcon.vue'
import BrandMark from '../ui/BrandMark.vue'
import { ElMenu, ElSubMenu, ElMenuItem } from 'element-plus/es/components/menu/index'
import { ElScrollbar } from 'element-plus/es/components/scrollbar/index'
import { ElSwitch } from 'element-plus/es/components/switch/index'
import ArtWorkTab from '../ui/art/ArtWorkTab.vue'
import ArtGlobalSearch from '../ui/art/ArtGlobalSearch.vue'
import ArtIconButton from '../ui/art/ArtIconButton.vue'
import SettingDrawer from '../ui/art/SettingDrawer.vue'
import { modules, routes } from './registry.ts'

const props = defineProps<{actor: MerchantSessionView; current?: MerchantRouteId}>()
const emit = defineEmits<{navigate: [id: MerchantRouteId]}>()
const labels: Partial<Record<MerchantRouteId, string>> = {
  'm1.home':'经营概览', 'm2.orders':'全部订单', 'm4.catalog':'商品与分类',
}
const keywords: Partial<Record<MerchantRouteId, string>> = {
  'm1.home':'趋势 GMV 仪表盘 排行', 'm1.reports':'导出 报表', 'm1.invites':'招募 渠道 转化率',
  'm2.queue':'派单 指派', 'm2.refunds':'售后 退佣', 'm3.locks':'5小时 老板',
  'm4.catalog':'SKU 规格 加购 改价 上架 下架', 'm4.players':'在岗 审核 休息 冻结', 'm4.terms':'绩效 接单',
  'm5.staff':'角色 权限 班次', 'm5.settings':'停单 通知 免打扰', 'm5.finance':'分账 追偿 抵扣金 发票 开票',
  'm1.store':'门头 公告 图片 轮播 执照', 'm2.proxy':'下单 建单 SKU', 'm3.conversations':'转接 老板 未读',
}
const links = computed(() => routes.filter(r => {
  if (!allowed(r.access, props.actor) || r.path.includes(':')) return false
  if (props.actor.official && (r.id.startsWith('m2.') || r.id.startsWith('m4.'))) return false
  if (r.id === 'm2.orders') return props.actor.permissions.includes('orders.read')
  if (r.id === 'm4.catalog') return props.actor.permissions.includes('catalog.read')
  return true
}).map(r => ({ id:r.id, title:labels[r.id] ?? r.title, group:modules.find(g => r.id.startsWith(g.key+'.'))! })))
const groups = computed(() => modules.map(g => ({...g, links:links.value.filter(l => l.group.key === g.key)})).filter(g => g.links.length))
const active = computed(() => links.value.find(l => l.id === (props.current === 'm2.detail' ? 'm2.orders' : props.current)))
const opened = ref<MerchantRouteId[]>(['m1.home'])
const tabs = computed(() => opened.value.flatMap(id => links.value.filter(l => l.id === id)))
const collapsed = ref(false), mobileOpen = ref(false)
const screen = window.matchMedia('(max-width: 900px)')
const mobile = ref(screen.matches)
function resize() { mobile.value = screen.matches; mobileOpen.value = false }
function go(id: MerchantRouteId) {
  mobileOpen.value = false
  searchOpen.value=false
  emit('navigate', id)
}
function closeTab(id: MerchantRouteId) {
  const index = opened.value.indexOf(id)
  if (index < 1) return
  if (active.value?.id === id) go(opened.value[index-1]!)
  opened.value.splice(index, 1)
}
const sidebar = ref<HTMLElement>(), menuButton = ref<InstanceType<typeof ArtIconButton>>()
watch(mobileOpen,async show=>{
  await nextTick()
  if(show)sidebar.value?.querySelector<HTMLButtonElement>('.merchant-brand button')?.focus()
  else menuButton.value?.$el.focus({preventScroll:true})
})
watch(() => props.current, async () => {
  const page = active.value
  mobileOpen.value=false
  if (!page) return
  if (!opened.value.includes(page.id)) opened.value.push(page.id)
  await nextTick()
  sidebar.value?.querySelector('[aria-current]')?.scrollIntoView({block:'nearest'})
}, {immediate:true})

const root = document.documentElement
const dark = ref(root.dataset.theme === 'dark'), tight = ref(root.dataset.density === 'compact')
const palette = {blue:'钴蓝',violet:'紫罗兰',jade:'青碧'}
const accent = ref(root.dataset.accent ?? 'blue')
watch(dark, v => { root.dataset.theme = v ? 'dark' : 'light'; root.classList.toggle('dark',v) })
watch(tight, v => { root.dataset.density = v ? 'compact' : 'normal' })
watch(accent, v => { root.dataset.accent = v })
const searchOpen=ref(false), settingsOpen=ref(false)
function keydown(e: KeyboardEvent) {
  if (e.isComposing) return
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    // Closed dialogs may remain mounted. Never open search over an active review.
    if (!searchOpen.value && Array.from(document.querySelectorAll<HTMLElement>('.el-overlay')).some(el=>el.getClientRects().length)) return
    e.preventDefault()
    mobileOpen.value=false
    searchOpen.value=true
  } else if (e.key === 'Escape') mobileOpen.value=false
}
onMounted(() => { window.addEventListener('keydown',keydown); screen.addEventListener('change',resize) })
onUnmounted(() => { window.removeEventListener('keydown',keydown); screen.removeEventListener('change',resize) })
</script>

<template>
  <div class="merchant-shell" :class="{ folded:collapsed && !mobile, 'nav-open': mobileOpen }">
    <div v-if="mobileOpen" class="nav-mask" @click="mobileOpen=false"></div>
    <nav ref="sidebar" class="merchant-nav menu-left" aria-label="模块" :inert="mobile && !mobileOpen">
      <div class="merchant-brand"><BrandMark/><span>商家工作台</span>
        <ArtIconButton v-if="mobile" icon="close" aria-label="关闭导航" @click="mobileOpen=false"/>
      </div>
      <ElScrollbar>
        <ElMenu :collapse="collapsed && !mobile" :collapse-transition="false"
          :default-active="active?.id" :default-openeds="active ? [active.group.key] : []"
          popper-class="menu-left-popper" :show-timeout="50" :hide-timeout="50">
          <ElSubMenu v-for="item in groups" :key="item.key" :index="item.key" :title="item.name">
            <template #title>
              <div class="menu-icon"><UiIcon :name="item.icon"/></div>
              <span class="menu-name">{{ item.name }}</span>
            </template>
            <ElMenuItem v-for="link in item.links" :key="link.id" :index="link.id"
              :aria-current="link.id===active?.id?'page':undefined" @click="go(link.id)">
              <template #title><span class="menu-name">{{ link.title }}</span></template>
            </ElMenuItem>
          </ElSubMenu>
        </ElMenu>
      </ElScrollbar>
    </nav>
    <div class="workspace" :inert="mobileOpen">
      <div class="workspace-head">
        <header class="merchant-top">
          <ArtIconButton ref="menuButton" :icon="mobile || collapsed?'menu':'fold'" aria-label="展开或收起导航"
            :aria-expanded="mobile?mobileOpen:!collapsed" @click="mobile ? mobileOpen=true : collapsed=!collapsed"/>
          <nav v-if="active" class="merchant-top-crumb" aria-label="面包屑">
            <span>{{ active.group.name }}</span><span aria-hidden="true">/</span>
            <strong aria-current="page">{{ current==='m2.detail'?'订单详情':active.title }}</strong>
          </nav>
          <div class="merchant-top-actions">
            <ArtIconButton icon="search" class="command" aria-label="搜索菜单" aria-keyshortcuts="Control+k Meta+k" @click="searchOpen=true">
              <span>搜索菜单</span><kbd>Ctrl K</kbd>
            </ArtIconButton>
            <ArtIconButton icon="density" aria-label="紧凑密度" :aria-pressed="tight" title="紧凑密度" @click="tight=!tight"/>
            <ArtIconButton :icon="dark?'sun':'moon'" aria-label="暗色模式" :aria-pressed="dark" title="暗色模式" @click="dark=!dark"/>
            <ArtIconButton icon="settings" aria-label="主题色板" title="主题色板" @click="settingsOpen=true"/>
            <slot name="account"/>
          </div>
        </header>
        <ArtWorkTab :list="tabs" :active-tab="active?.id" @navigate="go" @close="closeTab"/>
      </div>
      <main class="merchant-main"><slot/></main>
    </div>
    <ArtGlobalSearch v-model="searchOpen" :links="links" :keywords="keywords" @navigate="go"/>
    <SettingDrawer v-model="settingsOpen">
      <header class="ui-page-head"><h2>界面设置</h2><ArtIconButton icon="close" aria-label="关闭" @click="settingsOpen=false"/></header>
      <p class="setting-title">主题色板</p>
      <div class="ui-toolbar">
        <ArtButton v-for="(name,key) in palette" :key="key" class="swatch" :data-accent="key"
          :title="name" :aria-label="name" :aria-pressed="key===accent" @click="accent=key">
          <UiIcon name="check" v-show="key===accent"/>
        </ArtButton>
      </div>
      <p class="setting-title">显示</p>
      <div class="setting-item">暗色模式<ElSwitch v-model="dark" aria-label="暗色模式"/></div>
      <div class="setting-item">紧凑密度<ElSwitch v-model="tight" aria-label="紧凑密度"/></div>
    </SettingDrawer>
  </div>
</template>
