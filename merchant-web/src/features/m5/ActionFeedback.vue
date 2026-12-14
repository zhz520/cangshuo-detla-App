<script setup lang="ts">
defineProps<{error:string;note:string;canRetry:boolean}>()
defineEmits<{retry:[];clear:[]}>()
</script>
<template>
  <p v-if="note" role="status" class="ui-status">{{ note }}</p>
  <div v-if="error" role="alert" class="ui-error">
    <span>{{ error }}</span>
    <button v-if="canRetry" class="ui-btn" type="button" @click="$emit('retry')">重试同一请求</button>
    <button v-if="canRetry" class="ui-btn" type="button" @click="$emit('clear')">放弃重试</button>
  </div>
</template>
