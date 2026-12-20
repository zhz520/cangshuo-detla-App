<!-- Art Design Pro · widget/art-icon-button · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import type { Component } from 'vue'
defineProps<{ icon: Component }>()
</script>
<template>
  <button type="button" class="art-icon-button">
    <ElIcon :size="19"><component :is="icon" /></ElIcon>
    <slot />
  </button>
</template>
<style scoped>
.art-icon-button {
  display: inline-flex; align-items: center; justify-content: center;
  color: var(--ink-secondary); width: 34px; height: 34px; padding: 0;
  border: none; background: transparent; transition: color .25s;
}
.art-icon-button:hover, .art-icon-button[aria-pressed=true] { color: var(--theme-color); }
</style>
