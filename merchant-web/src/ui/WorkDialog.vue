<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import UiIcon from './UiIcon.vue'

defineProps<{ label: string; busy?: boolean }>()
defineEmits<{ cancel: [] }>()
const dialog = ref<HTMLDialogElement>()
onMounted(() => dialog.value?.showModal())
onBeforeUnmount(() => dialog.value?.close())
</script>

<template>
  <dialog ref="dialog" class="ui-panel work-dialog" :aria-label="label" @cancel.prevent="!busy && $emit('cancel')">
    <header class="ui-toolbar">
      <h2>{{ label }}</h2>
      <button type="button" class="icon-action" :disabled="busy" aria-label="关闭" @click="$emit('cancel')"><UiIcon name="close"/></button>
    </header>
    <slot/>
  </dialog>
</template>

<style scoped>
.work-dialog { width:min(580px,94vw); max-height:88dvh; padding:0 var(--ui-space) var(--ui-space); overscroll-behavior:contain; }
.work-dialog > header { position:sticky; top:0; z-index:1; background:var(--ui-bg); padding:12px 0; margin-bottom:16px; border-bottom:1px solid var(--ui-line); }
.work-dialog :deep(.ui-error) { margin-block:10px; }
.work-dialog :deep(.ui-toolbar:last-child) { justify-content:flex-end; }
.work-dialog :deep(fieldset) { border:1px solid var(--ui-line); border-radius:10px; }
.work-dialog :deep(label:has(> .ui-input)) { display:grid; gap:5px; font-size:13px; color:var(--ui-text-secondary); }
.work-dialog :deep(.ui-input) { width:100%; }
</style>
