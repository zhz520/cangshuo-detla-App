<!-- Adapted from Art Design Pro @ f3aaf58eec1a0e988f162352c33862327a484f95 · MIT · see public/art-design-pro.LICENSE.txt -->
<!-- 统计卡片 -->
<template>
  <button type="button" class="art-card ui-panel">
    <div class="flex-1">
      <p class="stat-name" v-if="title">
        {{ title }}
      </p>
      <strong class="stat-amount" v-if="count !== undefined">{{ count }}</strong>
      <p
        class="stat-description" v-if="description">{{ description }}</p>
    </div>
    <div v-if="showArrow" aria-hidden="true">
      <ElIcon><TopRight /></ElIcon>
    </div>
  </button>
</template>

<script setup lang="ts">
  import { TopRight } from '@element-plus/icons-vue'
  defineOptions({ name: 'ArtStatsCard' })

  interface StatsCardProps {
    /** 标题 */
    title?: string
    /** 数值 */
    count?: string
    /** 描述 */
    description: string
    /** 是否显示箭头 */
    showArrow?: boolean
  }

  defineProps<StatsCardProps>()
</script>

<style scoped>
.art-card { display: flex; justify-content: space-between; gap: 8px; align-items: center; text-align: left; padding: var(--space); cursor: pointer; }
.flex-1 { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.art-card:not(:disabled):hover { background: var(--accent-soft); border-color: var(--chart); }
.art-card:disabled { cursor: default; }
.stat-name, .stat-description { font-size: 13px; color: var(--ui-muted); margin: 0; }
.stat-amount { display: block; margin: 6px 0; font-size: clamp(19px,1.8vw,26px); color: var(--ui-text); font-weight: 600; letter-spacing: -.02em; line-height: 1.25; font-variant-numeric: tabular-nums; }
.stat-description { font-size: 12px; }
.el-icon { color: var(--chart); }
.art-card:disabled .el-icon { visibility: hidden; }
</style>
