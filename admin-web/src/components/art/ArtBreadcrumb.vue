<!-- Art Design Pro · layouts/art-breadcrumb · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { ArrowDown } from '@element-plus/icons-vue'
import type { AdminRouteId } from '../../core/routes'

export interface BreadcrumbSibling {
  id: AdminRouteId
  label: string
  active?: boolean
}

defineProps<{
  items: string[]
  siblings?: readonly BreadcrumbSibling[]
}>()

const emit = defineEmits<{
  select: [id: AdminRouteId]
}>()
</script>
<template>
  <nav class="art-breadcrumb" aria-label="面包屑">
    <ul>
      <li v-for="(item, index) in items" :key="index">
        <ElDropdown
          v-if="index === 0 && items.length > 1 && siblings && siblings.length > 1"
          trigger="click"
          @command="(cmd: string) => emit('select', cmd as AdminRouteId)"
        >
          <button type="button" class="crumb-trigger" :aria-label="'切换' + item + '下页面'">
            <span>{{ item }}</span>
            <ElIcon :size="12"><ArrowDown /></ElIcon>
          </button>
          <template #dropdown>
            <ElDropdownMenu>
              <ElDropdownItem
                v-for="sib in siblings"
                :key="sib.id"
                :command="sib.id"
                :disabled="sib.active"
              >
                {{ sib.label }}
              </ElDropdownItem>
            </ElDropdownMenu>
          </template>
        </ElDropdown>
        <span v-else :aria-current="index === items.length - 1 ? 'page' : undefined">{{ item }}</span>
        <span v-if="index !== items.length - 1" aria-hidden="true">/</span>
      </li>
    </ul>
  </nav>
</template>
<style scoped>
nav, ul, li, span { min-width: 0; }
ul, li { display: flex; align-items: center; gap: 10px; padding: 0; margin: 0; }
span { max-width: 184px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--muted); }
[aria-current] { color: var(--ink); font-weight: 500; }
.crumb-trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: 0;
  padding: 2px 4px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  cursor: pointer;
}
.crumb-trigger:hover, .crumb-trigger:hover span { color: var(--chart); }
@media(max-width:900px) { li:not(:last-child) { display: none; } }
</style>
