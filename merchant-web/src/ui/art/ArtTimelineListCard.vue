<!-- Adapted from Art Design Pro @ f3aaf58eec1a0e988f162352c33862327a484f95 · MIT · see public/art-design-pro.LICENSE.txt -->
<!-- 时间轴列表卡片 -->
<template>
  <div class="art-card">
    <div class="art-card-head">
      <h2>{{ title }}</h2>
      <p v-if="subtitle" class="ui-caption">{{ subtitle }}</p>
    </div>
    <ElScrollbar :max-height="maxHeight">
      <ElTimeline class="art-events">
        <ElTimelineItem
          v-for="item in list"
          :key="item.id"
          :timestamp="item.time"
          :placement="TIMELINE_PLACEMENT"
          :color="item.status"
          :center="true"
        >
          <span class="event-title">{{ item.content }}</span>
        </ElTimelineItem>
      </ElTimeline>
    </ElScrollbar>
  </div>
</template>

<script setup lang="ts">
  import { computed } from 'vue'
  import { ElTimeline, ElTimelineItem } from 'element-plus/es/components/timeline/index'
  import { ElScrollbar } from 'element-plus/es/components/scrollbar/index'
  import 'element-plus/theme-chalk/el-timeline.css'
  import 'element-plus/theme-chalk/el-timeline-item.css'
  import 'element-plus/theme-chalk/el-scrollbar.css'

  defineOptions({ name: 'ArtTimelineListCard' })

  // 常量配置
  const ITEM_HEIGHT = 65
  const TIMELINE_PLACEMENT = 'top'
  const DEFAULT_MAX_COUNT = 5

  interface TimelineItem {
    id: string
    /** 时间 */
    time: string
    /** 状态颜色 */
    status: string
    /** 内容 */
    content: string
  }

  interface Props {
    /** 时间轴列表数据 */
    list: TimelineItem[]
    /** 标题 */
    title: string
    /** 副标题 */
    subtitle?: string
    /** 最大显示数量 */
    maxCount?: number
  }

  // Props 定义和验证
  const props = withDefaults(defineProps<Props>(), {
    title: '',
    subtitle: '',
    maxCount: DEFAULT_MAX_COUNT
  })

  // 计算最大高度
  const maxHeight = computed(() => `${ITEM_HEIGHT * props.maxCount}px`)
</script>

<style scoped>
.art-events { padding: 6px 0 0 3px; margin: 0; }
.art-events :deep(.el-timeline-item__timestamp) { color: var(--ui-muted); font-variant-numeric: tabular-nums; }
.art-events :deep(.el-timeline-item__tail) { border-color: var(--ui-line-strong); }
.event-title { font-size: 14px; color: var(--ui-text); }
.art-card-head { margin-bottom: 12px; }
</style>
