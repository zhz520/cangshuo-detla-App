<!-- Native Art card container (assets/styles/core/app.scss) for slot-authored content. -->
<script setup lang="ts">
import ArtLoading from './ArtLoading.vue'
defineProps<{ as?: 'article' | 'section' | 'div'; loading?: boolean }>()
</script>
<template>
  <component :is="as ?? 'section'" class="art-card" :aria-busy="loading">
    <slot />
    <Transition name="fade"><ArtLoading v-if="loading" mask /></Transition>
  </component>
</template>
