<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
defineProps<{page:number;hasMore:boolean;loading:boolean}>()
defineEmits<{change:[number]}>()
</script>
<template>
  <div class="ui-toolbar" aria-label="分页" role="group">
    <ArtButton native-type="button" class="ui-btn" :disabled="loading || page<=1" @click="$emit('change',page-1)">上一页</ArtButton>
    <span>第 {{page}} 页</span>
    <ArtButton native-type="button" class="ui-btn" :disabled="loading || !hasMore" @click="$emit('change',page+1)">下一页</ArtButton>
  </div>
</template>
