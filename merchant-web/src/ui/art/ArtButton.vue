<!-- Project adapter: Art form actions with the shared four-dot loading slot. -->
<script setup lang="ts">
import { ElButton } from 'element-plus/es/components/button/index'
import ArtLoading from './ArtLoading.vue'
defineOptions({ inheritAttrs: false })
</script>
<template>
  <ElButton v-bind="$attrs">
    <template #loading><ArtLoading inline /></template>
    <template v-if="$slots.default" #default><slot /></template>
    <template v-if="$slots.icon" #icon><slot name="icon" /></template>
  </ElButton>
</template>
