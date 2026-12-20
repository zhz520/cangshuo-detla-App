<!-- ArtForm input shell. The slot owns the only real input, including its DOM ref,
     name, input type, validity, password-manager binding and clearing lifecycle. -->
<script setup lang="ts">
import { Lock } from '@element-plus/icons-vue'
defineProps<{ secret?: boolean }>()
</script>
<template>
  <span class="art-control el-input">
    <span class="el-input__wrapper">
      <ElIcon v-if="secret" aria-hidden="true"><Lock /></ElIcon>
      <slot />
    </span>
  </span>
</template>
<style scoped>
.art-control { min-width: 0; width: 100%; max-width: 100%; vertical-align: middle; }
.art-control > .el-input__wrapper { gap: 8px; color: var(--muted); min-width: 0; }
.art-control:focus-within > .el-input__wrapper { box-shadow: 0 0 0 1px var(--chart) inset; }
.art-control:has(input:disabled) > .el-input__wrapper { background: var(--el-disabled-bg-color); }
.art-control:has(input:user-invalid) > .el-input__wrapper { box-shadow: 0 0 0 1px var(--danger) inset; }
.art-control :slotted(input) {
  appearance: none; width: 100%; min-width: 0; height: calc(var(--control) - 2px);
  padding: 0; margin: 0; font: inherit; color: var(--el-input-text-color); background: transparent;
  border: none; outline: none; box-shadow: none;
}
.art-control :slotted(input[type=number]) { appearance: textfield; font-variant-numeric: tabular-nums; }
.art-control :deep(input::-webkit-inner-spin-button),
.art-control :deep(input::-webkit-outer-spin-button) { appearance: none; margin: 0; }
.art-control :deep(input::-ms-reveal) { display: none; }
.art-control :deep(input::placeholder) { color: var(--el-text-color-placeholder); }
.art-control :deep(input:disabled) { color: var(--el-disabled-text-color); cursor: not-allowed; }
</style>
