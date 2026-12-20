<!-- ArtForm checkbox shell. Native checked/required and array v-model stay on the input. -->
<script setup lang="ts">
import { Check } from '@element-plus/icons-vue'
</script>
<template>
  <span class="art-check">
    <slot />
    <span class="tick" aria-hidden="true"><ElIcon><Check /></ElIcon></span>
  </span>
</template>
<style scoped>
.art-check {
  position: relative; display: inline-grid; place-items: center; vertical-align: middle;
  width: 22px; height: 22px; flex: none; margin-inline-end: 3px;
}
.art-check :slotted(input[type=checkbox]) {
  opacity: 0; position: absolute; inset: 0; width: 100%; height: 100%; margin: 0; cursor: pointer;
}
.tick {
  width: 16px; height: 16px; border: 1px solid var(--el-border-color);
  border-radius: 4px; background: var(--surface); pointer-events: none;
  display: grid; place-items: center; color: white; font-size: 13px;
  transition: border-color .2s, background-color .2s;
}
.tick .el-icon { visibility: hidden; }
.art-check:has(:checked) .tick { border-color: var(--accent); background: var(--accent); }
.art-check:has(:checked) .el-icon { visibility: visible; }
.art-check:hover .tick { border-color: var(--chart); }
.art-check:has(:focus-visible) .tick { outline: 2px solid var(--chart); outline-offset: 2px; }
.art-check:has(:user-invalid) .tick { border-color: var(--danger); }
.art-check:has(:disabled) { opacity: .55; }
.art-check :deep(input:disabled) { cursor: not-allowed; }
@media (forced-colors: active) { .tick { border-color: ButtonText; color: ButtonText; } }
</style>
