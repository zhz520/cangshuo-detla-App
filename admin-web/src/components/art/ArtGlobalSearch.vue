<!-- Art Design Pro · layouts/art-global-search · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArrowRight, Search } from '@element-plus/icons-vue'
import type { AdminRoute, AdminRouteId } from '../../core/routes'

const props = defineProps<{ groups: { title: string; items: AdminRoute[] }[] }>()
const emit = defineEmits<{ select: [id: AdminRouteId] }>()
const open = ref(false)
const searchResultScrollbar = ref<{ setScrollTop(top: number): void }>()
const input = ref<{ focus(): void }>()
const word = ref('')
const cursor = ref(0)
const options = computed(() => {
  const terms = word.value.trim().toLowerCase().split(/\s+/)
  return props.groups.flatMap(group => group.items.map(route => ({
    group: group.title, id: route.id, name: route.navLabel,
    index: [group.title, route.navLabel, route.title, route.id].join(' ').toLowerCase(),
  }))).filter(item => terms.every(t => item.index.includes(t)))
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
function choose(i: number) {
  const route = options.value[i]
  if (!route) return
  open.value = false
  emit('select', route.id)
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
      <ElInput ref="input" v-model="word" :prefix-icon="Search" class="command-input"
        autocomplete="off" maxlength="50" placeholder="搜索菜单" aria-label="搜索菜单"
        role="combobox" aria-controls="commands" aria-expanded="true"
        :aria-activedescendant="options.length ? 'command-' + cursor : undefined"
        @keydown.down.prevent="arrow(1)" @keydown.up.prevent="arrow(-1)"
        @keydown.enter.prevent="!$event.isComposing && choose(cursor)" />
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
.command-trigger:hover { color: var(--chart); }
kbd { margin-left: 36px; font: inherit; font-size: 11px; line-height: 18px; padding: 0 5px; border: 1px solid var(--line); border-radius: 5px; }
.layout-search { display: contents; }
.command-input { width: 100%; min-height: 42px; }
#commands { padding: 10px 10px 0 0; }
#commands button { width: 100%; padding: 13px; color: var(--ink); border-radius: 9px; }
#commands button:hover, #commands .highlighted { color: var(--chart); background: var(--accent-soft); }
#commands small { margin-left: auto; color: var(--muted); }
@media(max-width:1000px) {
  .command-trigger span, kbd { display: none; }
  .command-trigger { border: 0; padding: 6px; min-width: 32px; justify-content: center; }
}
</style>
