<!-- Credential prompts stay in the browser top layer. Never cache submitted forms in a leaving overlay. -->
<script setup lang="ts">
import { ref } from 'vue'
const host = ref<HTMLDialogElement>()
defineExpose({
  showModal: () => host.value?.showModal(),
  close: () => host.value?.close(),
  resetForm: () => host.value?.querySelector('form')?.reset(),
})
</script>
<template>
  <dialog ref="host" class="art-secure-dialog"><slot /></dialog>
</template>
<style scoped>
.art-secure-dialog { border-radius: var(--radius); background: var(--surface); box-shadow: var(--ui-shadow-md); }
.art-secure-dialog[open] { animation: art-appear .25s ease-out; }
</style>
