<!-- Art Design Pro · layouts/art-page-content · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <div class="layout-content">
    <!-- No keep-alive: never retain business pages beyond the current route/epoch. -->
    <Transition :name="actualTransition" mode="out-in">
      <component class="art-page-view" :is="view" :key="pageKey" />
    </Transition>
    <Transition name="fade">
      <button v-if="showTop" type="button" class="back-to-top" aria-label="回到顶部" title="回到顶部" @click="scrollToTop">
        <UiIcon name="arrow-up" />
      </button>
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, type Component } from 'vue'
import UiIcon from '../UiIcon.vue'

const props = withDefaults(defineProps<{
  view: Component
  pageKey: string
  transition?: string
}>(), {
  transition: 'slide-right',
})

const isFirstLoad = ref(true)
const showTop = ref(false)
const actualTransition = computed(() => {
  if (isFirstLoad.value || props.transition === 'none') return ''
  return props.transition
})

function onScroll() {
  showTop.value = window.scrollY > 320
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

onMounted(() => {
  isFirstLoad.value = false
  window.addEventListener('scroll', onScroll, { passive: true })
  onScroll()
})
onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll)
})
</script>
