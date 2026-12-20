<script setup lang="ts">
import ArtDrawer from '../components/art/ArtDrawer.vue'
defineProps<{ open: boolean; title: string; subtitle?: string; width?: string }>()
const emit = defineEmits<{ close: [] }>()
</script>
<template>
  <ArtDrawer :model-value="open" :title="title" :size="width ?? '520px'" destroy-on-close
    @update:model-value="!$event && emit('close')">
    <div class="ui-drawer-body">
      <div v-if="subtitle" class="ui-muted">{{ subtitle }}</div>
      <slot />
    </div>
    <template v-if="$slots.footer" #footer><slot name="footer" /></template>
  </ArtDrawer>
</template>
<style scoped>
.ui-drawer-body { display: grid; grid-template-columns: minmax(0, 1fr); gap: 14px; align-content: start; }
</style>
