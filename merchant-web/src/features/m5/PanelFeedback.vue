<script setup lang="ts">
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import { ElAlert } from 'element-plus/es/components/alert/index'
defineProps<{state:string;error:string}>()
defineEmits<{reload:[]}>()
</script>
<template>
  <ArtLoading v-if="state==='loading'"/>
  <ElAlert v-else-if="state==='error'" class="ui-error" type="error" :closable="false"><template #title>
    <span>{{ error }}</span><ArtButton class="ui-btn" @click="$emit('reload')">重试</ArtButton>
  </template></ElAlert>
</template>
