<!-- Art Design Pro · layouts/art-breadcrumb · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
defineProps<{ items: string[] }>()
</script>
<template>
  <nav class="art-breadcrumb" aria-label="面包屑">
    <ul>
      <li v-for="(item, index) in items" :key="index">
        <span :aria-current="index === items.length - 1 ? 'page' : undefined">{{ item }}</span>
        <span v-if="index !== items.length - 1" aria-hidden="true">/</span>
      </li>
    </ul>
  </nav>
</template>
<style scoped>
nav, ul, li, span { min-width: 0; }
ul, li { display: flex; align-items: center; gap: 12px; padding: 0; margin: 0; }
span { max-width: 184px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--muted); }
[aria-current] { color: var(--ink); }
@media(max-width:900px) { li:not(:last-child) { display: none; } }
</style>
