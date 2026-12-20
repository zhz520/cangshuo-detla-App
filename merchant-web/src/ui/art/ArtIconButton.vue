<!-- Art Design Pro · widget/art-icon-button · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <ArtButton class="icon-action">
    <UiIcon :name="icon"/>
    <slot/>
  </ArtButton>
</template>
<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import UiIcon from '../UiIcon.vue'
defineProps<{ icon: InstanceType<typeof UiIcon>['$props']['name'] }>()
</script>
