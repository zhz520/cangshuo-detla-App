<!-- Art Design Pro · layouts/art-global-search · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <div class="layout-search">
    <ElDialog v-model="showSearchDialog" width="min(600px,94vw)" title="搜索菜单" :show-close="false"
      modal-class="search-modal" @open-auto-focus="searchInput?.focus()" @closed="reset">
      <ElInput v-model="searchVal" placeholder="搜索页面或功能" aria-label="搜索页面或功能" ref="searchInput"
        maxlength="64" autocomplete="off" role="combobox" aria-controls="matches" aria-expanded="true"
        :aria-activedescendant="searchResult.length ? 'cmd-'+cursor : undefined" @keydown="onKey">
        <template #prefix><UiIcon name="search"/></template>
        <template #suffix><ArtIconButton icon="close" aria-label="关闭" @click="showSearchDialog=false"/></template>
      </ElInput>
      <div v-if="!searchVal.trim() && historyItems.length" class="search-history">
        <div class="search-history-head">
          <span><UiIcon name="clock"/>最近访问</span>
          <ArtButton link size="small" @click="clearHistory">清空</ArtButton>
        </div>
        <div class="search-history-chips">
          <span v-for="item in historyItems" :key="item.id" class="history-chip">
            <ArtButton link size="small" @click="searchGoPage(item)">{{ item.title }}</ArtButton>
            <ArtIconButton icon="close" :aria-label="'移除'+item.title" @click="removeHistory(item.id)"/>
          </span>
        </div>
      </div>
      <ElScrollbar max-height="min(370px,52vh)" always>
        <div id="matches" class="result command-list" role="listbox" ref="list">
          <ArtButton v-for="(item,index) in searchResult" :key="item.id" :id="'cmd-'+index"
            role="option" :aria-selected="cursor===index" :class="{highlighted:cursor===index}"
            @click="searchGoPage(item)" @mouseenter="cursor=index">
            <UiIcon :name="item.group.icon"/>{{ item.title }}<small>{{ item.group.name }}</small>
          </ArtButton>
          <ArtEmpty v-if="!searchResult.length">没有匹配的页面</ArtEmpty>
        </div>
      </ElScrollbar>
      <template #footer>
        <div class="dialog-footer"><kbd>↑ ↓</kbd> 切换　<kbd>Enter</kbd> 打开　<kbd>Esc</kbd> 关闭</div>
      </template>
    </ElDialog>
  </div>
</template>

<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import { computed, nextTick, ref, watch } from 'vue'
import { ElDialog } from 'element-plus/es/components/dialog/index'
import { ElScrollbar } from 'element-plus/es/components/scrollbar/index'
import { ElInput } from 'element-plus/es/components/input/index'
import ArtEmpty from './ArtEmpty.vue'
import ArtIconButton from './ArtIconButton.vue'
import UiIcon from '../UiIcon.vue'
import type { MerchantRouteId } from '../../core/routes.ts'
import type { modules } from '../../app/registry.ts'

const HISTORY_KEY = 'delta_merchant_search_hist'
const MAX_HISTORY = 6

interface SearchItem { id:MerchantRouteId; title:string; group:typeof modules[number] }
const props=defineProps<{links:SearchItem[]; keywords:Partial<Record<MerchantRouteId,string>>}>()
const emit=defineEmits<{navigate:[id:MerchantRouteId]}>()
const showSearchDialog=defineModel<boolean>({required:true})
const searchVal=ref(''), cursor=ref(0)
const searchInput=ref<InstanceType<typeof ElInput>>()
const list=ref<HTMLElement>()
const historyIds=ref<MerchantRouteId[]>(loadHistory())

function loadHistory(): MerchantRouteId[] {
  try {
    const raw = localStorage.getItem(HISTORY_KEY)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed.filter((x): x is MerchantRouteId => typeof x === 'string').slice(0, MAX_HISTORY) : []
  } catch { return [] }
}
function saveHistory(ids: MerchantRouteId[]) {
  historyIds.value = ids
  try { localStorage.setItem(HISTORY_KEY, JSON.stringify(ids)) } catch { /* ignore */ }
}
function recordHistory(id: MerchantRouteId) {
  saveHistory([id, ...historyIds.value.filter(x => x !== id)].slice(0, MAX_HISTORY))
}
function removeHistory(id: MerchantRouteId) {
  saveHistory(historyIds.value.filter(x => x !== id))
}
function clearHistory() {
  saveHistory([])
}

const historyItems = computed(() => {
  const map = new Map(props.links.map(l => [l.id, l]))
  return historyIds.value.map(id => map.get(id)).filter((x): x is SearchItem => Boolean(x))
})

const searchResult=computed(() => props.links.filter(l =>
  [l.title,l.group.name,props.keywords[l.id]].join(' ').toLowerCase().includes(searchVal.value.trim().toLowerCase())))
watch(searchResult,()=>{ cursor.value=0; if(showSearchDialog.value) void followCursor() })
function reset(){ searchVal.value=''; cursor.value=0 }
function searchGoPage(item:SearchItem){
  recordHistory(item.id)
  showSearchDialog.value=false
  emit('navigate',item.id)
}
async function followCursor(){
  await nextTick()
  list.value?.querySelector('[aria-selected=true]')?.scrollIntoView({block:'nearest'})
}
function onKey(e:Event){
  if(!(e instanceof KeyboardEvent))return
  const n=searchResult.value.length
  if(e.isComposing || !n || !['Enter','ArrowUp','ArrowDown'].includes(e.key))return
  e.preventDefault()
  if(e.key==='Enter'){ searchGoPage(searchResult.value[cursor.value]!);return }
  cursor.value=(cursor.value+n+(e.key==='ArrowDown'?1:-1))%n
  void followCursor()
}
</script>
