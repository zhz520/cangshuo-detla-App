<!-- Native selection only. No auto-upload, extra file copy or remote request. -->
<script setup lang="ts">
import { ref } from 'vue'
import { Upload } from '@element-plus/icons-vue'
defineOptions({ inheritAttrs: false })
const name = ref('')
const emit = defineEmits<{ change: [event: Event] }>()
function choose(event: Event) {
  name.value = (event.currentTarget as HTMLInputElement).files?.[0]?.name ?? ''
  emit('change', event)
}
</script>
<template>
  <span class="art-file-picker">
    <input type="file" v-bind="$attrs" @change="choose">
    <span class="el-button el-button--primary is-plain" aria-hidden="true">
      <ElIcon><Upload /></ElIcon><span>选择文件</span>
    </span>
    <span class="filename" :title="name" aria-live="polite">{{ name }}</span>
  </span>
</template>
<style scoped>
.art-file-picker {
  position: relative; display: flex; align-items: center; gap: 12px; min-height: var(--control);
  min-width: 0; max-width: 100%; margin-block: 6px;
}
.art-file-picker input {
  position: absolute; inset: 0; opacity: 0; margin: 0; width: 100%; height: 100%; cursor: pointer;
}
.art-file-picker input::file-selector-button { cursor: pointer; }
.art-file-picker .el-button { pointer-events: none; flex: none; }
.art-file-picker:focus-within .el-button { outline: 2px solid var(--chart); outline-offset: 2px; }
.art-file-picker:has(:disabled) { opacity: .55; }
.art-file-picker:has(:user-invalid) .el-button { border-color: var(--danger); }
.filename { font-size: 13px; color: var(--ink-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
