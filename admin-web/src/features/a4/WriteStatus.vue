<script setup lang="ts">
defineProps<{phase:string;label?:string;error:string;notice:string}>()
defineEmits<{send:[];cancel:[];verify:[]}>()
</script>
<template>
  <section v-if="phase !== 'idle' || error || notice" class="ui-panel" aria-label="审核或经办确认">
    <p v-if="label">{{ label }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <div v-if="phase==='confirm'" class="ui-toolbar">
      <button type="button" class="ui-btn ui-btn--primary" @click="$emit('send')">核对无误，提交</button>
      <button type="button" class="ui-btn" @click="$emit('cancel')">取消</button>
    </div>
    <p v-if="phase==='sending'" role="status">正在等候服务端回执，请勿重复提交。</p>
    <div v-if="phase==='retry' || phase==='verify'" class="ui-toolbar">
      <p>结果尚未确认。请核对服务端申请状态，不要重新发起同一笔变更。</p>
      <button v-if="phase==='retry'" type="button" class="ui-btn" @click="$emit('send')">用原请求重试</button>
      <button type="button" class="ui-btn" @click="$emit('verify')">刷新记录以核对</button>
    </div>
  </section>
</template>
