<!-- Art Design Pro · src/views/system/role/modules/role-edit-dialog.vue · MIT -->
<script setup lang="ts">
import { ElDialog } from 'element-plus/es/components/dialog/index'
defineProps<{ label: string; busy?: boolean }>()
defineEmits<{ cancel: [] }>()
</script>

<template>
  <ElDialog :model-value="true" :title="label" width="min(580px,94vw)" align-center
    class="work-dialog ui-panel" :close-on-click-modal="false" :close-on-press-escape="!busy"
    :show-close="!busy" :before-close="() => { if (!busy) $emit('cancel') }">
    <slot/>
  </ElDialog>
</template>

<style scoped>
.work-dialog { padding:0 var(--ui-space) var(--ui-space); }
.work-dialog :deep(.el-dialog__body) { max-height:calc(88dvh - 68px); overflow:auto; overscroll-behavior:contain; padding:14px 3px 3px; }
.work-dialog :deep(.el-dialog__header) { padding:16px 42px 16px 0; border-bottom:1px solid var(--ui-line); }
.work-dialog :deep(.el-dialog__headerbtn) { top:6px; right:8px; }
.work-dialog :deep(.ui-error) { margin-block:10px; }
.work-dialog :deep(.ui-toolbar:last-child) { justify-content:flex-end; }
.work-dialog :deep(fieldset) { border:1px solid var(--ui-line); border-radius:10px; }
.work-dialog :deep(label:has(> :is(.art-input,.art-select))) { display:grid; gap:5px; font-size:13px; color:var(--ui-text-secondary); }
.work-dialog :deep(:is(.art-input,.art-select)) { width:100%; }
</style>
