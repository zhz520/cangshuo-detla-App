<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue'

const props = defineProps<{ open: boolean; title: string; width?: string }>()
const emit = defineEmits<{ close: [] }>()

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.open) emit('close')
}
watch(() => props.open, active => {
  if (active) window.addEventListener('keydown', onKey)
  else window.removeEventListener('keydown', onKey)
}, { immediate: true })
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <Teleport to="body">
    <Transition name="ui-drawer">
      <div v-if="open" class="ui-drawer-mask" @click.self="emit('close')">
        <aside class="ui-drawer-panel" :style="width ? { width } : undefined" role="dialog" aria-modal="true" :aria-label="title">
          <header class="ui-drawer-head">
            <h2>{{ title }}</h2>
            <button type="button" class="ui-btn ui-btn--quiet ui-drawer-x" aria-label="关闭" @click="emit('close')">×</button>
          </header>
          <div class="ui-drawer-body"><slot /></div>
          <footer v-if="$slots.footer" class="ui-drawer-foot"><slot name="footer" /></footer>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.ui-drawer-mask{position:fixed;inset:0;z-index:1000;background:rgba(29,33,41,.42);display:flex;justify-content:flex-end}
.ui-drawer-panel{width:min(520px,94vw);height:100vh;background:#ffffff;display:flex;flex-direction:column;box-shadow:-6px 0 24px rgba(29,33,41,.14)}
.ui-drawer-head{display:flex;align-items:center;justify-content:space-between;padding:14px 20px;border-bottom:1px solid var(--ui-line);flex:0 0 auto}
.ui-drawer-head h2{font-size:15.5px;font-weight:600;color:var(--ui-text);margin:0}
.ui-drawer-x{font-size:18px;line-height:1;min-height:28px;padding:2px 8px}
.ui-drawer-body{flex:1 1 auto;overflow-y:auto;padding:20px;display:grid;gap:14px;align-content:start}
.ui-drawer-foot{display:flex;justify-content:flex-end;gap:8px;padding:12px 20px;border-top:1px solid var(--ui-line);background:#ffffff;flex:0 0 auto}
.ui-drawer-enter-active,.ui-drawer-leave-active{transition:opacity 180ms ease}
.ui-drawer-enter-active .ui-drawer-panel,.ui-drawer-leave-active .ui-drawer-panel{transition:transform 210ms var(--ui-ease)}
.ui-drawer-enter-from,.ui-drawer-leave-to{opacity:0}
.ui-drawer-enter-from .ui-drawer-panel,.ui-drawer-leave-to .ui-drawer-panel{transform:translateX(100%)}
</style>
