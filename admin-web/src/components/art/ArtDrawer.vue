<!-- Art Design Pro · layouts/art-settings-panel/widget/SettingDrawer.vue · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
defineOptions({ inheritAttrs: false })
</script>
<template>
  <ElDrawer append-to-body :lock-scroll="true" v-bind="$attrs">
    <div class="drawer-con"><slot /></div>
    <template v-if="$slots.footer" #footer><slot name="footer" /></template>
  </ElDrawer>
</template>
