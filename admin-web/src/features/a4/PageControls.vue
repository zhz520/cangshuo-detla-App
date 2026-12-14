<script setup lang="ts">
defineProps<{page:number;hasMore:boolean;loading:boolean}>()
defineEmits<{change:[number]}>()
</script>
<template>
  <div class="ui-toolbar" aria-label="分页" role="group">
    <button type="button" class="ui-btn" :disabled="loading || page<=1" @click="$emit('change',page-1)">上一页</button>
    <span>第 {{page}} 页</span>
    <button type="button" class="ui-btn" :disabled="loading || !hasMore" @click="$emit('change',page+1)">下一页</button>
  </div>
</template>
