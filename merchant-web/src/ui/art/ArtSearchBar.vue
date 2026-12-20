<!-- Art Design Pro · forms/art-search-bar · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <ArtForm class="art-search-bar art-card-xs" :class="{ 'is-expanded': isExpanded }"
    :items="visibleFormItems" :model-value="modelValue">
    <template v-for="item in visibleFormItems" :key="item.key" #[item.key]>
      <slot :name="item.key" :item="item" :model-value="modelValue"/>
    </template>
    <slot/>
    <ArtButton v-if="canExpand" link type="primary" :aria-expanded="isExpanded" @click="isExpanded=!isExpanded">
      {{ isExpanded ? '收起' : '更多筛选' }}
    </ArtButton>
  </ArtForm>
</template>
<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import { computed, ref } from 'vue'
import ArtForm, { type FormItem } from './ArtForm.vue'
const props=defineProps<{ items?:FormItem[];modelValue?:Record<string,unknown> }>()
const isExpanded=ref(true)
const formItems=computed(()=>props.items?.filter(item=>!item.hidden) ?? [])
const canExpand=computed(()=>formItems.value.length>4)
const visibleFormItems=computed(()=>isExpanded.value?formItems.value:formItems.value.slice(0,4))
</script>
