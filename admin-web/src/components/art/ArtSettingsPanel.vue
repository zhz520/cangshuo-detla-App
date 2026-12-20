<!-- Art Design Pro · layouts/art-settings-panel + widget/ColorSettings.vue · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { Check, RefreshLeft } from '@element-plus/icons-vue'
import ArtButton from './ArtButton.vue'
import SettingDrawer from './SettingDrawer.vue'

const visible = defineModel<boolean>({ required: true })
const palette = defineModel<string>('palette', { required: true })
const dark = defineModel<boolean>('dark', { required: true })
const compact = defineModel<boolean>('compact', { required: true })
const shadow = defineModel<boolean>('shadow', { required: true })
const transition = defineModel<string>('transition', { required: true })
const showWorkTab = defineModel<boolean>('showWorkTab', { default: true })
const showBreadcrumb = defineModel<boolean>('showBreadcrumb', { default: true })
const uniqueOpened = defineModel<boolean>('uniqueOpened', { default: false })
const tabStyle = defineModel<'card' | 'google'>('tabStyle', { default: 'card' })

const emit = defineEmits<{ reset: [] }>()

const mainColors = [
  { key: 'blue', color: '#365cf5', name: '星蓝' },
  { key: 'teal', color: '#007c79', name: '青碧' },
  { key: 'violet', color: '#7047d9', name: '紫罗兰' },
]
</script>
<template>
  <SettingDrawer v-model="visible">
    <h3>主题色</h3>
    <div class="color-settings">
      <button v-for="color in mainColors" :key="color.key" type="button" class="swatch-btn"
        :aria-pressed="color.key === palette" :aria-label="color.name" :title="color.name"
        :style="{ background: color.color }" @click="palette = color.key">
        <ElIcon v-show="color.key === palette"><Check /></ElIcon>
      </button>
    </div>
    <h3>界面外观</h3>
    <label>暗色主题 <ElSwitch v-model="dark" /></label>
    <label>紧凑密度 <ElSwitch v-model="compact" /></label>
    <label>卡片阴影 <ElSwitch v-model="shadow" /></label>
    <label>切换动效
      <ElSelect v-model="transition" style="width: 112px">
        <ElOption label="横移" value="slide-right" />
        <ElOption label="淡入" value="fade" />
        <ElOption label="无" value="none" />
      </ElSelect>
    </label>
    <h3>导航与标签</h3>
    <label>多标签栏 <ElSwitch v-model="showWorkTab" /></label>
    <label>标签风格
      <ElSelect v-model="tabStyle" :disabled="!showWorkTab" style="width: 112px">
        <ElOption label="卡片" value="card" />
        <ElOption label="谷歌" value="google" />
      </ElSelect>
    </label>
    <label>面包屑导航 <ElSwitch v-model="showBreadcrumb" /></label>
    <label>菜单手风琴 <ElSwitch v-model="uniqueOpened" /></label>
    <div class="settings-footer">
      <ArtButton :icon="RefreshLeft" style="width: 100%" @click="emit('reset')">恢复默认设置</ArtButton>
    </div>
  </SettingDrawer>
</template>
<style scoped>
h3 { font-size: 14px; font-weight: 600; margin: 18px 0 12px; color: var(--ink); }
h3:first-of-type { margin-top: 4px; }
.color-settings { display: flex; gap: 16px; margin-bottom: 18px; }
.swatch-btn { border: 0; width: 26px; height: 26px; border-radius: 50%; display: grid; place-content: center; color: white; cursor: pointer; }
.swatch-btn:hover { opacity: .85; }
label { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; font-size: 13px; color: var(--ink-secondary); }
.settings-footer { margin-top: 24px; padding-top: 16px; border-top: 1px solid var(--line); }
</style>
