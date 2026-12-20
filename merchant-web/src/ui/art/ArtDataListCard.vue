<!-- Art Design Pro · cards/art-data-list-card · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <article class="art-card ui-panel ranking">
    <h2>{{ title }} <small>{{ subtitle }}</small></h2>
    <ElScrollbar v-if="list.length" :max-height="maxHeight">
      <div v-for="(item,index) in list" :key="index" class="rank-item">
        <strong>{{ String(index+1).padStart(2,'0') }}</strong>
        <div><span :title="item.title">{{ item.title }}</span><small>{{ item.status }}</small></div>
        <b>{{ item.time }}</b>
      </div>
    </ElScrollbar>
    <ArtEmpty v-else>本期暂无付款商品</ArtEmpty>
  </article>
</template>
<script setup lang="ts">
  import { computed } from 'vue'
  import { ElScrollbar } from 'element-plus/es/components/scrollbar/index'
  import ArtEmpty from './ArtEmpty.vue'
  defineOptions({ name: 'ArtDataListCard' })

  interface Props {
    /** 数据列表 */
    list: Activity[]
    /** 标题 */
    title: string
    /** 副标题 */
    subtitle?: string
    /** 最大显示数量 */
    maxCount?: number
  }

  interface Activity {
    /** 标题 */
    title: string
    /** 状态 */
    status: string
    /** 时间 */
    time: string
  }

  const ITEM_HEIGHT = 66
  const DEFAULT_MAX_COUNT = 5

  const props = withDefaults(defineProps<Props>(), {
    maxCount: DEFAULT_MAX_COUNT
  })

  const maxHeight = computed(() => `${ITEM_HEIGHT * props.maxCount}px`)

</script>
<style scoped>
.rank-item { display:flex; gap:12px; align-items:center; padding:8px 3px; font-variant-numeric:tabular-nums; }
strong, small { color:var(--ui-muted); font-weight:400; }
strong { font-size:15px; }
.rank-item:nth-child(-n+3) strong { color:var(--ui-accent); }
span { display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
b { margin-left:auto; max-width:48%; font-weight:550; }
</style>
