<script setup lang="ts">
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElAlert } from 'element-plus/es/components/alert/index'
defineProps<{error:string;note:string;canRetry:boolean}>()
defineEmits<{retry:[];clear:[]}>()
</script>
<template>
  <p v-if="note" role="status" class="ui-status">{{ note }}</p>
  <ElAlert v-if="error" role="alert" class="ui-error" type="error" :closable="false"><template #title>
    <span>{{ error }}</span>
    <ArtButton v-if="canRetry" class="ui-btn" @click="$emit('retry')">重试</ArtButton>
    <ArtButton v-if="canRetry" class="ui-btn" @click="$emit('clear')">放弃重试</ArtButton>
  </template></ElAlert>
</template>
