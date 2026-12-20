<!-- Art Design Pro · cards/art-line-chart-card · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
defineProps<{ value: string; label: string; points?: string }>()
</script>
<template>
  <button type="button" class="art-card" :class="{ secondary: !points }">
    <span>{{ label }}</span>
    <strong>{{ value }}</strong>
    <svg v-if="points" aria-hidden="true" viewBox="0 0 88 26" preserveAspectRatio="none">
      <polyline :points="points" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" />
    </svg>
  </button>
</template>
<style scoped>
button { display: grid; grid-template-columns: auto 1fr; align-items: center; gap: 8px; text-align: left; font-size: 13px; color: var(--muted); }
strong { grid-column: 1/-1; font-size: clamp(17px,1.45vw,23px); color: var(--ink); font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
svg { grid-area: 1 / 2; justify-self: end; width: min(100%,84px); height: 25px; color: var(--chart); }
button:nth-child(2) svg { color: var(--ok); }
button:nth-child(3) svg { color: var(--warn); }
button:nth-child(4) svg { color: #9168dc; }
.secondary { padding: 9px 12px; display: flex; flex-wrap: wrap; justify-content: space-between; }
.secondary strong { font-size: 15px; }
[aria-pressed=true] strong { color: var(--chart); }
@media (max-width: 760px), (min-width: 901px) and (max-width: 1040px) {
  button:not(.secondary) { grid-template-columns: minmax(0,1fr); }
  svg { grid-area: 3 / 1; width: 100%; height: 18px; }
}
</style>
