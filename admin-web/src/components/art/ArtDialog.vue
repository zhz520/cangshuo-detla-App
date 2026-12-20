<!-- Art Design Pro · layouts/art-global-search · ElDialog host · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
defineOptions({ inheritAttrs: false })
</script>
<template>
  <ElDialog append-to-body class="el-dialog-border" v-bind="$attrs">
    <slot />
    <template v-if="$slots.footer" #footer><slot name="footer" /></template>
  </ElDialog>
</template>
