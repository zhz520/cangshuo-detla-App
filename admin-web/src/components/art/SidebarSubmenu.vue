<!-- Art Design Pro · layouts/art-menus/art-sidebar-menu/widget/SidebarSubmenu.vue · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import type { Component } from 'vue'
import type { AdminRoute } from '../../core/routes'
defineProps<{ list: { title: string; icon: Component; items: AdminRoute[] }[] }>()
</script>
<template>
  <template v-for="item in list" :key="item.title">
    <ElSubMenu :index="item.title">
      <template #title>
        <ElIcon class="menu-icon"><component :is="item.icon" /></ElIcon>
        <span class="menu-name">{{ item.title }}</span>
      </template>
      <ElMenuItem v-for="child in item.items" :key="child.id" :index="child.id">
        {{ child.navLabel }}
      </ElMenuItem>
    </ElSubMenu>
  </template>
</template>
