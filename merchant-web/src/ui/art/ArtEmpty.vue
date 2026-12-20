<!-- Art Design Pro · tables/art-table · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <ElEmpty class="art-card ui-empty" :image-size="84">
    <template #description><slot/></template>
  </ElEmpty>
</template>
<script setup lang="ts">
import { ElEmpty } from 'element-plus/es/components/empty/index'
</script>
