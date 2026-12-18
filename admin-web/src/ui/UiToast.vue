<script setup lang="ts">
import { dismissToast, toastItems } from './toast.ts'
</script>

<template>
  <Teleport to="body">
    <div class="ui-toast-stack" aria-live="polite" aria-atomic="true">
      <TransitionGroup name="ui-toast">
        <div v-for="item in toastItems" :key="item.id" class="ui-toast" :data-kind="item.kind" role="status">
          <svg v-if="item.kind === 'success'" class="ui-icon ui-toast-ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="m8.5 12.5 2.5 2.5 4.5-5.5"/></svg>
          <svg v-else-if="item.kind === 'error'" class="ui-icon ui-toast-ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="m15 9-6 6M9 9l6 6"/></svg>
          <svg v-else class="ui-icon ui-toast-ic" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 8v4m0 4h.01"/></svg>
          <span class="ui-toast-text">{{ item.text }}</span>
          <button type="button" class="ui-toast-close" aria-label="关闭" @click="dismissToast(item.id)">×</button>
        </div>
      </TransitionGroup>
    </div>
  </Teleport>
</template>

<style scoped>
.ui-toast-stack{position:fixed;top:18px;left:50%;transform:translateX(-50%);z-index:1200;display:grid;gap:8px;pointer-events:none;width:min(440px,92vw)}
.ui-toast{pointer-events:auto;display:flex;align-items:center;gap:9px;padding:10px 14px;border-radius:6px;background:#ffffff;border:1px solid var(--ui-line);box-shadow:0 6px 18px rgba(29,33,41,.12);font-size:13.5px;color:var(--ui-text)}
.ui-toast[data-kind='success'] .ui-toast-ic{color:var(--ui-success)}
.ui-toast[data-kind='error'] .ui-toast-ic{color:var(--ui-danger)}
.ui-toast[data-kind='warn'] .ui-toast-ic{color:var(--ui-warn)}
.ui-toast[data-kind='info'] .ui-toast-ic{color:var(--ui-accent)}
.ui-toast-text{flex:1 1 auto;line-height:1.45}
.ui-toast-close{border:0;background:transparent;color:var(--ui-muted);font-size:16px;line-height:1;padding:2px 4px;border-radius:4px}
.ui-toast-close:hover{color:var(--ui-text);background:var(--ui-surface-subtle)}
.ui-toast-enter-active,.ui-toast-leave-active{transition:opacity 180ms ease}
.ui-toast-enter-from,.ui-toast-leave-to{opacity:0}
</style>
