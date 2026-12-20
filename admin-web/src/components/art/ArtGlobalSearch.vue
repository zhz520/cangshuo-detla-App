<!-- Art Design Pro · layouts/art-global-search · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArrowRight, Clock, Close, Search } from '@element-plus/icons-vue'
import type { AdminRoute, AdminRouteId } from '../../core/routes'

const HISTORY_KEY = 'delta_admin_search_hist'
const MAX_HISTORY = 6

const props = defineProps<{ groups: { title: string; items: AdminRoute[] }[] }>()
const emit = defineEmits<{ select: [id: AdminRouteId] }>()
const open = ref(false)
const searchResultScrollbar = ref<{ setScrollTop(top: number): void }>()
const input = ref<{ focus(): void }>()
const word = ref('')
const cursor = ref(0)
const historyIds = ref<AdminRouteId[]>(loadHistory())

function loadHistory(): AdminRouteId[] {
  try {
    const raw = localStorage.getItem(HISTORY_KEY)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed.filter((x): x is AdminRouteId => typeof x === 'string').slice(0, MAX_HISTORY) : []
  } catch {
    return []
  }
}

function saveHistory(ids: AdminRouteId[]) {
  historyIds.value = ids
  try {
    localStorage.setItem(HISTORY_KEY, JSON.stringify(ids))
  } catch {
    // ignore storage quota errors
  }
}

function recordHistory(id: AdminRouteId) {
  const next = [id, ...historyIds.value.filter(x => x !== id)].slice(0, MAX_HISTORY)
  saveHistory(next)
}

function removeHistory(id: AdminRouteId) {
  saveHistory(historyIds.value.filter(x => x !== id))
}

function clearHistory() {
  saveHistory([])
}

const allItems = computed(() =>
  props.groups.flatMap(group => group.items.map(route => ({
    group: group.title,
    id: route.id,
    name: route.navLabel ?? route.title,
    index: [group.title, route.navLabel, route.title, route.id].join(' ').toLowerCase(),
  }))),
)

const historyItems = computed(() => {
  const map = new Map(allItems.value.map(item => [item.id, item]))
  return historyIds.value.map(id => map.get(id)).filter((x): x is NonNullable<typeof x> => Boolean(x))
})

const options = computed(() => {
  const terms = word.value.trim().toLowerCase().split(/\s+/).filter(Boolean)
  if (!terms.length) return allItems.value
  return allItems.value.filter(item => terms.every(t => item.index.includes(t)))
})

function show() {
  // Element Plus keeps closed overlays mounted with v-show.
  if (open.value || Array.from(document.querySelectorAll('[aria-modal="true"], dialog[open]'))
    .some(el => el.getClientRects().length > 0)) return
  word.value = ''
  cursor.value = 0
  open.value = true
}
function hotkey(e: KeyboardEvent) {
  if (e.isComposing || e.altKey || !(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'k') return
  e.preventDefault()
  if (!e.repeat) show()
}
function pickRoute(id: AdminRouteId) {
  recordHistory(id)
  open.value = false
  emit('select', id)
}
function choose(i: number) {
  const route = options.value[i]
  if (!route) return
  pickRoute(route.id)
}
function arrow(delta: number) {
  const n = options.value.length
  if (n) cursor.value = (cursor.value + n + delta) % n
}
watch(word, () => {
  cursor.value = 0
  searchResultScrollbar.value?.setScrollTop(0)
})
watch(cursor, async i => {
  await nextTick()
  document.getElementById('command-' + i)?.scrollIntoView({ block: 'nearest' })
})
onMounted(() => window.addEventListener('keydown', hotkey))
onBeforeUnmount(() => window.removeEventListener('keydown', hotkey))
</script>

<template>
  <button class="command-trigger" aria-label="搜索菜单 Ctrl+K" aria-keyshortcuts="Control+k Meta+k" @click="show">
    <el-icon :size="18"><Search /></el-icon><span>搜索菜单</span><kbd>Ctrl K</kbd>
  </button>
  <div class="layout-search">
    <ElDialog v-model="open" width="600px" append-to-body modal-class="search-modal" title="搜索菜单"
      destroy-on-close @open-auto-focus="input?.focus()" @closed="word = ''">
      <ElInput ref="input" v-model="word" :prefix-icon="Search" clearable class="command-input"
        autocomplete="off" maxlength="50" placeholder="输入页面名称或分组关键词" aria-label="搜索菜单"
        role="combobox" aria-controls="commands" aria-expanded="true"
        :aria-activedescendant="options.length ? 'command-' + cursor : undefined"
        @keydown.down.prevent="arrow(1)" @keydown.up.prevent="arrow(-1)"
        @keydown.enter.prevent="!$event.isComposing && choose(cursor)" />
      <div v-if="!word.trim() && historyItems.length" class="history-section">
        <div class="history-head">
          <span class="history-label"><ElIcon :size="13"><Clock /></ElIcon>最近访问</span>
          <button type="button" class="history-clear" @click="clearHistory">清空</button>
        </div>
        <div class="history-chips">
          <span v-for="item in historyItems" :key="item.id" class="history-chip">
            <button type="button" class="history-open" @click="pickRoute(item.id)">{{ item.name }}</button>
            <button type="button" class="history-del" :aria-label="'移除' + item.name" @click="removeHistory(item.id)">
              <ElIcon :size="11"><Close /></ElIcon>
            </button>
          </span>
        </div>
      </div>
      <ElScrollbar max-height="min(370px, 46dvh)" ref="searchResultScrollbar" always>
        <div id="commands" class="result" role="listbox">
          <button v-for="(item, i) in options" :id="'command-' + i" :key="item.id" role="option" tabindex="-1"
            :class="{ highlighted: cursor === i }" :aria-selected="cursor === i" @click="choose(i)">
            <span>{{ item.name }}</span><small>{{ item.group }}</small>
            <ElIcon><ArrowRight /></ElIcon>
          </button>
          <ElEmpty v-if="!options.length" :image-size="90" description="未找到匹配页面" />
        </div>
      </ElScrollbar>
      <template #footer><small>↑ ↓ 选择　Enter 打开　Esc 关闭</small></template>
    </ElDialog>
  </div>
</template>

<style scoped>
.command-trigger, #commands button { display: flex; align-items: center; gap: 10px; cursor: pointer; color: var(--muted); font-size: 13px; border: 0; background: none; }
.command-trigger { white-space: nowrap; height: 34px; padding: 0 10px; border: 1px solid var(--line); border-radius: 9px; }
.command-trigger:hover { color: var(--chart); border-color: var(--chart); }
kbd { margin-left: 36px; font: inherit; font-size: 11px; line-height: 18px; padding: 0 5px; border: 1px solid var(--line); border-radius: 5px; }
.layout-search { display: contents; }
.command-input { width: 100%; min-height: 42px; }
.history-section { margin-top: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--line); }
.history-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; font-size: 12px; color: var(--muted); }
.history-label { display: inline-flex; align-items: center; gap: 4px; }
.history-clear { border: 0; background: transparent; color: var(--muted); font-size: 12px; cursor: pointer; padding: 0; }
.history-clear:hover { color: var(--chart); }
.history-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.history-chip { display: inline-flex; align-items: center; border: 1px solid var(--line); border-radius: 7px; background: var(--surface-subtle); font-size: 12px; }
.history-open { border: 0; background: transparent; color: var(--ink); padding: 4px 8px; font: inherit; cursor: pointer; }
.history-open:hover { color: var(--chart); }
.history-del { display: inline-flex; align-items: center; border: 0; background: transparent; color: var(--muted); padding: 4px 6px 4px 0; cursor: pointer; }
.history-del:hover { color: var(--danger); }
#commands { padding: 10px 10px 0 0; }
#commands button { width: 100%; padding: 13px; color: var(--ink); border-radius: 9px; }
#commands button:hover, #commands .highlighted { color: var(--chart); background: var(--accent-soft); }
#commands small { margin-left: auto; color: var(--muted); }
@media(max-width:1000px) {
  .command-trigger span, kbd { display: none; }
  .command-trigger { border: 0; padding: 6px; min-width: 32px; justify-content: center; }
}
</style>
