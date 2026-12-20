<!-- Art Design Pro · layouts/art-settings-panel + widget/ColorSettings.vue · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { Check } from '@element-plus/icons-vue'
import SettingDrawer from './SettingDrawer.vue'
const visible = defineModel<boolean>({ required: true })
const palette = defineModel<string>('palette', { required: true })
const dark = defineModel<boolean>('dark', { required: true })
const compact = defineModel<boolean>('compact', { required: true })
const shadow = defineModel<boolean>('shadow', { required: true })
const transition = defineModel<string>('transition', { required: true })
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
      <button v-for="color in mainColors" :key="color.key" type="button"
        :aria-pressed="color.key === palette" :aria-label="color.name" :title="color.name"
        :style="{ background: color.color }" @click="palette = color.key">
        <ElIcon v-show="color.key === palette"><Check /></ElIcon>
      </button>
    </div>
    <h3>界面</h3>
    <label>暗色主题 <ElSwitch v-model="dark" /></label>
    <label>紧凑密度 <ElSwitch v-model="compact" /></label>
    <label>卡片阴影 <ElSwitch v-model="shadow" /></label>
    <label>切换动效
      <ElSelect v-model="transition" style="width: 110px">
        <ElOption label="横移" value="slide-right" />
        <ElOption label="淡入" value="fade" />
        <ElOption label="无" value="none" />
      </ElSelect>
    </label>
  </SettingDrawer>
</template>
<style scoped>
h3 { font-size: 15px; margin: 8px 0 16px; }
.color-settings { display: flex; gap: 16px; margin-bottom: 30px; }
button { border: 0; width: 26px; height: 26px; border-radius: 50%; display: grid; place-content: center; color: white; }
button:hover { opacity: .85; }
label { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
</style>
