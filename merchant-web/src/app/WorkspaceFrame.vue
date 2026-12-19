<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import type { MerchantSessionView } from '../core/context.ts'
import { allowed, type MerchantRouteId, type ModuleKey } from '../core/routes.ts'
import UiIcon from '../ui/UiIcon.vue'
import BrandMark from '../ui/BrandMark.vue'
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
const closed = ref(new Set<ModuleKey>(modules.slice(1).map(m => m.key)))
const collapsed = ref(false), mobileOpen = ref(false)
const screen = window.matchMedia('(max-width: 900px)')
const mobile = ref(screen.matches)
function resize() { mobile.value = screen.matches; mobileOpen.value = false }
function toggleGroup(key: ModuleKey) {
  if (collapsed.value && !mobile.value) { collapsed.value=false; closed.value.delete(key); return }
  if (closed.value.has(key)) closed.value.delete(key)
  else closed.value.add(key)
}
function go(id: MerchantRouteId) {
  mobileOpen.value = false
  panel.value?.close()
  emit('navigate', id)
}
function closeTab(id: MerchantRouteId) {
  const index = opened.value.indexOf(id)
  if (index < 1) return
  if (active.value?.id === id) go(opened.value[index-1]!)
  opened.value.splice(index, 1)
}
const rail = ref<HTMLElement>(), sidebar = ref<HTMLElement>(), menuButton = ref<HTMLButtonElement>()
watch(mobileOpen,async show=>{
  await nextTick()
  if(show)sidebar.value?.querySelector<HTMLButtonElement>('.merchant-brand button')?.focus()
  else menuButton.value?.focus({preventScroll:true})
})
watch(() => props.current, async () => {
  const page = active.value
  mobileOpen.value=false
  if (!page) return
  closed.value.delete(page.group.key)
  if (!opened.value.includes(page.id)) opened.value.push(page.id)
  await nextTick()
  sidebar.value?.querySelector('[aria-current]')?.scrollIntoView({block:'nearest'})
  rail.value?.querySelector('[aria-current]')?.scrollIntoView({block:'nearest',inline:'nearest'})
}, {immediate:true})

const root = document.documentElement
const dark = ref(root.dataset.theme === 'dark'), tight = ref(root.dataset.density === 'compact')
const palette = {blue:'钴蓝',violet:'紫罗兰',jade:'青碧'}
const accent = ref(root.dataset.accent ?? 'blue')
watch(dark, v => { root.dataset.theme = v ? 'dark' : 'light' })
watch(tight, v => { root.dataset.density = v ? 'compact' : 'normal' })
watch(accent, v => { root.dataset.accent = v })
const panel = ref<HTMLDialogElement>(), mode = ref<'search'|'theme'>('search')
const search = ref(''), cursor = ref(0), input = ref<HTMLInputElement>()
const matches = computed(() => links.value.filter(l =>
  [l.title, l.group.name, keywords[l.id]].join(' ').toLowerCase().includes(search.value.trim().toLowerCase())))
watch(search, () => { cursor.value = 0 })
async function open(which:'search'|'theme') {
  mobileOpen.value = false
  mode.value = which
  search.value = ''
  cursor.value = 0
  await nextTick()
  panel.value?.showModal()
  input.value?.focus()
}
async function keydown(e: KeyboardEvent) {
  if (e.isComposing) return
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    if (document.querySelector('dialog[open]') && !panel.value?.open) return
    e.preventDefault()
    void open('search')
  } else if (e.key === 'Escape') mobileOpen.value = false
  else if (e.target === input.value && matches.value.length) {
    if (e.key === 'Enter') { e.preventDefault(); go(matches.value[cursor.value]!.id); return }
    if (!['ArrowDown','ArrowUp'].includes(e.key)) return
    e.preventDefault()
    const n = matches.value.length
    cursor.value = (cursor.value + n + (e.key === 'ArrowDown' ? 1 : -1)) % n
    await nextTick()
    panel.value?.querySelector('[aria-selected=true]')?.scrollIntoView({block:'nearest'})
  }
}
onMounted(() => { window.addEventListener('keydown',keydown); screen.addEventListener('change',resize) })
onUnmounted(() => { window.removeEventListener('keydown',keydown); screen.removeEventListener('change',resize) })
</script>

<template>
  <div class="merchant-shell" :class="{ folded:collapsed && !mobile, 'nav-open': mobileOpen }">
    <div v-if="mobileOpen" class="nav-mask" @click="mobileOpen=false"></div>
    <nav ref="sidebar" class="merchant-nav" aria-label="模块" :inert="mobile && !mobileOpen">
      <div class="merchant-brand"><BrandMark/><span>商家工作台</span>
        <button v-if="mobile" class="icon-action" aria-label="关闭导航" @click="mobileOpen=false"><UiIcon name="close"/></button>
      </div>
      <section v-for="g in groups" :key="g.key">
        <button class="merchant-nav-item" :title="g.name" :aria-label="g.name"
          :aria-expanded="!closed.has(g.key) && (!collapsed || mobile)" :class="{active: active?.group.key === g.key}" @click="toggleGroup(g.key)">
          <UiIcon :name="g.icon"/><span>{{ g.name }}</span><UiIcon :name="closed.has(g.key)?'chevron-right':'chevron-down'"/>
        </button>
        <div v-if="!closed.has(g.key) && (!collapsed || mobile)" class="nav-children">
          <button v-for="l in g.links" :key="l.id" :aria-current="l.id===active?.id?'page':undefined" @click="go(l.id)">{{ l.title }}</button>
        </div>
      </section>
    </nav>
    <div class="workspace" :inert="mobileOpen">
      <div class="workspace-head">
        <header class="merchant-top">
          <button ref="menuButton" class="icon-action" aria-label="展开或收起导航" :aria-expanded="mobile?mobileOpen:!collapsed" @click="mobile ? mobileOpen=true : collapsed=!collapsed"><UiIcon :name="mobile || collapsed?'menu':'fold'"/></button>
          <div v-if="active" class="merchant-top-crumb">{{ active.group.name }} <UiIcon name="chevron-right"/><strong>{{ current==='m2.detail'?'订单详情':active.title }}</strong></div>
          <div class="merchant-top-actions">
            <button class="icon-action command" aria-label="搜索菜单" aria-keyshortcuts="Control+k Meta+k" @click="open('search')"><UiIcon name="search"/><span>搜索菜单</span><kbd>Ctrl K</kbd></button>
            <button class="icon-action" aria-label="紧凑密度" :aria-pressed="tight" title="紧凑密度" @click="tight=!tight"><UiIcon name="density"/></button>
            <button class="icon-action" aria-label="暗色模式" :aria-pressed="dark" title="暗色模式" @click="dark=!dark"><UiIcon :name="dark?'sun':'moon'"/></button>
            <button class="icon-action" aria-label="主题色板" title="主题色板" @click="open('theme')"><UiIcon name="settings"/></button>
            <slot name="account"/>
          </div>
        </header>
        <nav class="merchant-tabs" ref="rail" aria-label="已打开的页面">
          <span class="tab-group" v-for="l in tabs" :key="l.id" :class="{active:l.id===active?.id}">
            <button class="merchant-tab" :aria-current="l.id===active?.id?'page':undefined" @click="go(l.id)">{{ l.title }}</button>
            <button v-if="l.id!=='m1.home'" class="icon-action" :aria-label="'关闭'+l.title" @click="closeTab(l.id)"><UiIcon name="close"/></button>
          </span>
        </nav>
      </div>
      <main class="merchant-main"><slot/></main>
    </div>
    <dialog class="ui-panel command-panel" ref="panel" :aria-label="mode==='theme'?'主题色板':'搜索菜单'" @click.self="panel?.close()">
      <section v-if="mode==='theme'">
        <header class="ui-page-head"><h2>主题色板</h2><button class="icon-action" aria-label="关闭" @click="panel?.close()"><UiIcon name="close"/></button></header>
        <div class="ui-toolbar">
          <button v-for="(name,key) in palette" :key="key" class="ui-btn" :data-accent="key" :aria-pressed="key===accent" @click="accent=key"><i class="swatch"/>{{ name }}</button>
        </div>
      </section>
      <section v-else>
        <div class="command-input"><UiIcon name="search"/><input v-model="search" ref="input" placeholder="搜索页面或功能" aria-label="搜索页面或功能" maxlength="64" autocomplete="off" role="combobox" aria-controls="matches" aria-expanded="true" :aria-activedescendant="matches.length?'cmd-'+cursor:undefined">
          <button class="icon-action" aria-label="关闭" @click="panel?.close()"><UiIcon name="close"/></button>
        </div>
        <div class="command-list" id="matches" role="listbox">
          <button v-for="(l,i) in matches" :key="l.id" :id="'cmd-'+i" role="option" :aria-selected="cursor===i" @click="go(l.id)">
            <UiIcon :name="l.group.icon"/>{{ l.title }}<small>{{ l.group.name }}</small>
          </button>
          <p v-if="!matches.length" class="ui-empty">没有匹配的页面</p>
        </div>
      </section>
    </dialog>
  </div>
</template>
