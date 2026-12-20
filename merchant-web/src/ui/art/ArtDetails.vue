
<script setup lang="ts">
import { ref, useId } from 'vue'
import ArtButton from './ArtButton.vue'
import UiIcon from '../UiIcon.vue'
const open=ref(false)
const bodyId=useId()
</script>
<template>
  <div class="art-details">
    <ArtButton link :aria-expanded="open" :aria-controls="bodyId" @click="open=!open">
      <UiIcon :name="open?'chevron-down':'chevron-right'"/><slot name="title"/>
    </ArtButton>
    <Transition name="fade">
      <div v-show="open" :id="bodyId" class="details-content"><slot/></div>
    </Transition>
  </div>
</template>
<style scoped>
.art-details .el-button { color:var(--ui-text); font-weight:600; white-space:normal; height:auto; min-height:32px; }
.art-details .el-button:hover { color:var(--ui-accent); }
.details-content { padding-top:10px; }
</style>
