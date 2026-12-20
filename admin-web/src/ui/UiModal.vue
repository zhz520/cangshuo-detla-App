<script setup lang="ts">
import ArtDialog from '../components/art/ArtDialog.vue'
import ArtButton from '../components/art/ArtButton.vue'
defineProps<{
  open: boolean
  title: string
  message: string
  confirmText?: string
  danger?: boolean
  busy?: boolean
}>()
const emit = defineEmits<{ confirm: []; cancel: [] }>()
</script>

<template>
  <ArtDialog :model-value="open" :title="title" width="420px" destroy-on-close
    :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy"
    @update:model-value="!$event && !busy && emit('cancel')">
    <div style="white-space: pre-line">{{ message }}</div>
    <template #footer>
      <ArtButton :disabled="busy" @click="emit('cancel')">取消</ArtButton>
      <ArtButton :type="danger ? 'danger' : 'primary'" :loading="busy" @click="emit('confirm')">
        {{ confirmText || '确认' }}
      </ArtButton>
    </template>
  </ArtDialog>
</template>
