<script setup lang="ts">
defineProps<{state:string;error:string}>()
defineEmits<{reload:[]}>()
</script>
<template>
  <div v-if="state==='loading'" class="ui-skeleton" role="status" aria-label="正在加载"></div>
  <div v-else-if="state==='error'" class="ui-error" role="alert">
    <span>{{ error }}</span><button class="ui-btn" type="button" @click="$emit('reload')">重试</button>
  </div>
</template>
