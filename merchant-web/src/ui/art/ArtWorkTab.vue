<!-- Art Design Pro · layouts/art-work-tab · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <nav class="merchant-tabs" aria-label="已打开的页面" ref="scrollRef" @wheel="onWheel">
    <ul ref="tabsRef">
      <li v-for="(item,index) in list" :key="item.id" :id="'scroll-li-'+index" class="art-card-xs tab-group"
        :class="{'activ-tab':item.id===activeTab}">
        <ArtButton class="merchant-tab" :aria-current="item.id===activeTab?'page':undefined" @click="emit('navigate',item.id)">
          {{ item.title }}
        </ArtButton>
        <ArtIconButton v-if="item.id!=='m1.home'" icon="close" :aria-label="'关闭'+item.title" @click.stop="emit('close',item.id)"/>
      </li>
    </ul>
  </nav>
</template>
<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import { nextTick, ref, watch } from 'vue'
import ArtIconButton from './ArtIconButton.vue'
import type { MerchantRouteId } from '../../core/routes.ts'
const props=defineProps<{list:{id:MerchantRouteId;title:string}[];activeTab?:MerchantRouteId}>()
const emit=defineEmits<{navigate:[id:MerchantRouteId];close:[id:MerchantRouteId]}>()
const scrollRef=ref<HTMLElement>(), tabsRef=ref<HTMLElement>()
watch(()=>props.activeTab,async()=>{
  await nextTick()
  tabsRef.value?.querySelector('[aria-current]')?.scrollIntoView({block:'nearest',inline:'nearest'})
},{immediate:true})
function onWheel(e:WheelEvent){
  const el=scrollRef.value
  if(!el || e.ctrlKey || e.deltaX || el.scrollWidth<=el.clientWidth)return
  e.preventDefault()
  el.scrollLeft+=e.deltaY
}
</script>
