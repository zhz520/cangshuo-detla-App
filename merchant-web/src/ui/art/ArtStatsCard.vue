<!-- Art Design Pro · cards/art-stats-card · MIT · see public/art-design-pro.LICENSE.txt -->
<template>
  <component :is="interactive ? ArtButton : 'article'" class="art-card ui-panel art-stats-card">
    <UiIcon v-if="icon" :name="icon"/>
    <span class="stat-body">
      <span v-if="title">{{ title }}</span>
      <!-- Exact display values, no numeric interpolation of cents. -->
      <strong v-if="count !== undefined">{{ count }}</strong>
      <small v-if="description">{{ description }}</small>
    </span>
    <UiIcon v-if="showArrow" name="chevron-right"/>
  </component>
</template>
<script setup lang="ts">
import ArtButton from './ArtButton.vue'
import UiIcon from '../UiIcon.vue'
interface StatsCardProps {
  icon?: InstanceType<typeof UiIcon>['$props']['name']
  title: string
  count: string | number
  description?: string
  showArrow?: boolean
  interactive?: boolean
}
defineProps<StatsCardProps>()
</script>
<style scoped>
.art-stats-card { display:flex; gap:12px; align-items:center; text-align:left; padding:clamp(12px,1.4vw,var(--ui-space)); }
button.art-stats-card:hover, .art-stats-card[aria-pressed=true] { border-color:var(--ui-accent); }
.art-stats-card[aria-pressed=true] { background:linear-gradient(115deg,var(--ui-accent-soft),var(--ui-bg)); }
.art-stats-card[aria-pressed=true] strong, .ui-icon { color:var(--ui-accent); }
.ui-icon { width:22px; height:22px; }
.stat-body { flex:1; min-width:0; display:grid; gap:6px; color:var(--ui-text-secondary); font-variant-numeric:tabular-nums; }
.stat-body strong { font-size:clamp(20px,1.8vw,28px); line-height:1.35; color:var(--ui-text); }
@media(max-width:1300px){ .art-stats-card { align-items:start; position:relative; } .ui-icon { position:absolute; right:12px; top:14px; width:16px; height:16px; } .stat-body > span { padding-right:18px; } }
</style>
