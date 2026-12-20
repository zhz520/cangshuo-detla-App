<!-- Art Design Pro · forms/art-search-bar · MIT · public/art-design-pro.LICENSE.txt -->
<template>
  <section class="art-search-bar art-card-xs" :class="{ 'is-expanded': isExpanded }">
    <ElForm role="search" label-position="top" @submit.prevent>
      <ElRow :gutter="0" class="art-search-fields">
        <slot />
        <div v-if="$slots.actions" class="action-buttons-wrapper">
          <div class="form-buttons"><slot name="actions" /></div>
          <ArtButton v-if="$slots.more" class="filter-toggle" link type="primary"
            :aria-expanded="isExpanded" @click="isExpanded = !isExpanded">
            {{ isExpanded ? '收起' : '展开' }}
            <ElIcon><ArrowUpBold v-if="isExpanded" /><ArrowDownBold v-else /></ElIcon>
          </ArtButton>
        </div>
      </ElRow>
      <ElRow v-if="$slots.more" v-show="isExpanded" class="art-search-fields advanced"><slot name="more" /></ElRow>
    </ElForm>
  </section>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import { ArrowDownBold, ArrowUpBold } from '@element-plus/icons-vue'
import ArtButton from './ArtButton.vue'
const isExpanded = ref(true)
</script>
<style scoped>
.art-search-bar { animation: art-appear .25s ease-out; }
.art-search-fields, .action-buttons-wrapper, .form-buttons { align-items: center; display: flex; flex-wrap: wrap; gap: 10px; }
.action-buttons-wrapper { margin-left: auto; }
.advanced { margin-top: 12px; }
</style>
