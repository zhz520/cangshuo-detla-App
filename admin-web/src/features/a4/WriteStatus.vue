<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
defineProps<{phase:string;label?:string;error:string;notice:string}>()
defineEmits<{send:[];cancel:[];verify:[]}>()
</script>
<template>
  <ArtCard as="section" v-if="phase !== 'idle' || error || notice" class="ui-panel" aria-label="审核或经办确认">
    <p v-if="label">{{ label }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <div v-if="phase==='confirm'" class="ui-toolbar">
      <ArtButton type="primary" native-type="button" class="ui-btn ui-btn--primary" @click="$emit('send')">核对无误，提交</ArtButton>
      <ArtButton native-type="button" class="ui-btn" @click="$emit('cancel')">取消</ArtButton>
    </div>
    <ArtLoading v-if="phase==='sending'" />
    <div v-if="phase==='retry' || phase==='verify'" class="ui-toolbar">
      <p>结果尚未确认。请核对申请状态，不要重新发起同一笔变更。</p>
      <ArtButton v-if="phase==='retry'" native-type="button" class="ui-btn" @click="$emit('send')">用原请求重试</ArtButton>
      <ArtButton native-type="button" class="ui-btn" @click="$emit('verify')">刷新记录以核对</ArtButton>
    </div>
  </ArtCard>
</template>
