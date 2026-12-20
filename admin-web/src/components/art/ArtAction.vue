<!-- Accessible action host for branded navigation, work lists and segmented controls. -->
<script setup lang="ts">
import { ref } from 'vue'
const button = ref<HTMLButtonElement>()
defineExpose({ focus: () => button.value?.focus() })
</script>
<template>
  <button ref="button" type="button" class="art-action"><slot /></button>
</template>
<style scoped>
:where(.art-action) {
  appearance: none; border: none; background: transparent; color: inherit;
  padding: 0; font: inherit; cursor: pointer; transition: color .2s, border-color .2s;
}
.art-action:disabled { cursor: default; }
</style>
