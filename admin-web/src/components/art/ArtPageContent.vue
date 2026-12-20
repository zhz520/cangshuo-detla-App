<!-- Art Design Pro · layouts/art-page-content + base/art-back-to-top · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { ref } from 'vue'
import { ArrowUp } from '@element-plus/icons-vue'
import ArtIconButton from './ArtIconButton.vue'
defineProps<{ pageKey: string; transition: string }>()
const scrollContainer = ref<HTMLElement>()
const showButton = ref(false)
const scrollThreshold = 300
function scrollToTop() { scrollContainer.value?.scrollTo(0, 0) }
defineExpose({ scrollToTop })
</script>
<template>
  <main id="app-main" ref="scrollContainer" class="layout-content"
    @scroll="showButton = (scrollContainer?.scrollTop ?? 0) > scrollThreshold">
    <!-- Unmount on authority change. Never keep an old route in a leave transition. -->
    <Transition :key="pageKey" :name="transition" :css="transition !== 'none'" appear>
      <div :key="pageKey" class="art-page-view"><slot /></div>
    </Transition>
    <Transition name="fade">
      <ArtIconButton v-show="showButton" class="top" :icon="ArrowUp" aria-label="返回顶部" @click="scrollToTop" />
    </Transition>
  </main>
</template>
<style scoped>
.layout-content { flex: 1; padding: var(--space); min-width: 0; min-height: 0; overflow: auto; scrollbar-gutter: stable; }
.top { position: fixed; right: 24px; bottom: 32px; z-index: 100; color: var(--chart); }
@media(max-width:900px) { .layout-content { padding: 12px; scrollbar-gutter: auto; } }
</style>
