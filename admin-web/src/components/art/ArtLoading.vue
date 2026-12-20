<!-- Art Design Pro · assets/svg/loading.ts · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
defineProps<{ full?: boolean; mask?: boolean; inline?: boolean }>()
</script>

<template>
  <span class="art-loading" :class="{ full, mask, inline }" role="status" aria-label="加载中">
    <svg class="art-loading-svg" aria-hidden="true" width="40" height="40" viewBox="0 0 40 40">
      <g class="art-spinner">
        <circle class="art-dot" cx="20" cy="8" r="4"/>
        <circle class="art-dot" cx="32" cy="20" r="4"/>
        <circle class="art-dot" cx="20" cy="32" r="4"/>
        <circle class="art-dot" cx="8" cy="20" r="4"/>
      </g>
    </svg>
  </span>
</template>
