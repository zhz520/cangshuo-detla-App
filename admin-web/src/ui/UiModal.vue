<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue'

const props = defineProps<{
  open: boolean
  title: string
  message: string
  confirmText?: string
  danger?: boolean
  busy?: boolean
}>()
const emit = defineEmits<{ confirm: []; cancel: [] }>()

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.open && !props.busy) emit('cancel')
}
watch(() => props.open, active => {
  if (active) window.addEventListener('keydown', onKey)
  else window.removeEventListener('keydown', onKey)
}, { immediate: true })
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))
</script>

<template>
  <Teleport to="body">
    <Transition name="ui-modal">
      <div v-if="open" class="ui-modal-mask" @click.self="!busy && emit('cancel')">
        <section class="ui-modal-box" role="alertdialog" aria-modal="true" :aria-label="title">
          <header class="ui-modal-head">
            <h3>{{ title }}</h3>
            <button type="button" class="ui-btn ui-btn--quiet" :disabled="busy" aria-label="关闭" @click="emit('cancel')">×</button>
          </header>
          <p class="ui-modal-msg">{{ message }}</p>
          <footer class="ui-modal-foot">
            <button type="button" class="ui-btn" :disabled="busy" @click="emit('cancel')">取消</button>
            <button type="button" class="ui-btn" :class="danger ? 'ui-btn--danger-solid' : 'ui-btn--primary'" :disabled="busy" @click="emit('confirm')">
              {{ busy ? '处理中…' : (confirmText || '确认') }}
            </button>
          </footer>
        </section>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.ui-modal-mask{position:fixed;inset:0;z-index:1100;background:rgba(29,33,41,.45);display:grid;place-items:center;padding:16px}
.ui-modal-box{width:min(420px,100%);max-height:90dvh;overflow:auto;background:var(--surface);border-radius:var(--radius);border:1px solid var(--ui-line);box-shadow:var(--ui-shadow-md);padding:20px;display:grid;gap:14px}
.ui-modal-head{display:flex;align-items:center;justify-content:space-between;gap:8px}
.ui-modal-head h3{font-size:15.5px;font-weight:600;color:var(--ui-text);margin:0}
.ui-modal-msg{margin:0;font-size:13.5px;color:var(--ui-text-secondary);line-height:1.6;white-space:pre-line}
.ui-modal-foot{display:flex;flex-wrap:wrap;justify-content:flex-end;gap:8px;margin-top:4px}
.ui-modal-enter-active,.ui-modal-leave-active{transition:opacity 150ms ease}
.ui-modal-enter-from,.ui-modal-leave-to{opacity:0}
</style>
