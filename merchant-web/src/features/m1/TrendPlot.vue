<!-- Art Design Pro · charts/art-line-chart · MIT · exact cents labels and local ECharts canvas -->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { init, use, graphic, type EChartsType } from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { TrendDay } from './contracts.ts'

use([LineChart,GridComponent,TooltipComponent,CanvasRenderer])
const props = defineProps<{rows: TrendDay[]; metric: Exclude<keyof TrendDay,'date'>; label:string}>()
const surface = ref<HTMLDivElement>()
let chart: EChartsType | undefined
const resize = new ResizeObserver(() => chart?.resize())
const themes = new MutationObserver(draw)
const createSeriesItem = (config: {
  name?: string
  data: number[]
  color?: string
  smooth?: boolean
  symbol?: string
  symbolSize?: number
  lineWidth?: number
  areaStyle?: { color: InstanceType<typeof graphic.LinearGradient>; opacity: number }
}) => {
  return {
    showSymbol: props.rows.length===7,
    name: config.name,
    data: config.data,
    type: 'line' as const,
    color: config.color,
    smooth: config.smooth ?? false,
    symbol: config.symbol ?? 'circle',
    symbolSize: config.symbolSize ?? 6,
    lineStyle: {
      width: config.lineWidth ?? 2.5,
      color: config.color
    },
    areaStyle: config.areaStyle,
    emphasis: {
      scale: false,
      focus: 'series' as const,
      lineStyle: {
        width: (config.lineWidth ?? 2.5) + 1
      }
    }
  }
}

function draw() {
  if (!chart || !surface.value) return
  const css = getComputedStyle(surface.value)
  const color = (token: string) => css.getPropertyValue('--ui-'+token).trim()
  const accent = color('accent')
  const money = props.metric === 'gmvCents'
  const values = props.rows.map(row => BigInt(row[props.metric]))
  const max = values.reduce((a,b) => a>b?a:b,0n)
  // Only pixel coordinates use Number. All labels and tooltip values use the original integer cents.
  const step = max ? (max+3n)/4n : 1n
  const height = step*4n
  // The top tick can exceed signed BIGINT by up to three cents.
  const format = (n:bigint) => money ? '¥'+(n/100n)+'.'+String(n%100n).padStart(2,'0') : n.toString()
  chart.setOption({
    animation:false,
    grid:{top:18,bottom:14,left:6,right:12,containLabel:true},
    tooltip:{
      trigger:'axis',renderMode:'richText',confine:true,transitionDuration:0,
      backgroundColor:color('bg'),borderColor:color('line'),textStyle:{color:color('text')},
      formatter:(params: {dataIndex:number}[]) => {
        const i=params[0]?.dataIndex
        return i===undefined ? '' : props.rows[i]!.date+'\n'+props.label+'   '+format(values[i]!)
      },
    },
    xAxis:{type:'category',boundaryGap:false,data:props.rows.map(r=>r.date.slice(5)),
      axisTick:{show:false},axisLine:{lineStyle:{color:color('line')}},axisLabel:{color:color('muted'),margin:14}},
    yAxis:{type:'value',min:0,max:10000,interval:2500,splitLine:{lineStyle:{color:color('line'),type:'dashed'}},
      axisLabel:{color:color('muted'),formatter:(n:number)=>format(BigInt(n)*height/10000n)}},
    series:[createSeriesItem({
      name:props.label,
      color:accent,
      data:values.map(n=>Number(n*10000n/height)),
      areaStyle:{
        color:new graphic.LinearGradient(0,0,0,1,[{offset:0,color:accent},{offset:1,color:color('bg')}]),
        opacity:0.23
      }
    })],
  },true)
}
onMounted(() => {
  chart=init(surface.value!,undefined,{renderer:'canvas'})
  resize.observe(surface.value!)
  themes.observe(document.documentElement,{attributes:true,attributeFilter:['data-accent','data-theme']})
  draw()
})
watch(() => [props.rows,props.metric],draw)
onBeforeUnmount(() => { resize.disconnect(); themes.disconnect(); chart?.dispose(); chart=undefined })
</script>

<template>
  <div ref="surface" class="trend-plot" role="img" :aria-label="label+'趋势，数据见每日明细'"></div>
</template>
<style scoped>
.trend-plot { height:262px; width:100%; margin-top:10px; }
</style>
