<!-- Art Design Pro · layouts/art-page-content · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <div class="layout-content">
    <!-- No keep-alive: never retain business pages beyond the current route/epoch. -->
    <Transition :name="actualTransition" mode="out-in">
      <component class="art-page-view" :is="view" :key="pageKey" />
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, type Component } from 'vue'
defineProps<{ view: Component; pageKey: string }>()
const isFirstLoad = ref(true)
const actualTransition = computed(() => isFirstLoad.value ? '' : 'slide-right')
onMounted(() => { isFirstLoad.value = false })
</script>
