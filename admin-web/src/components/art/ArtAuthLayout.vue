<!-- Art Design Pro · views/auth/login + views/login/AuthTopBar.vue · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import { Moon, Sunny } from '@element-plus/icons-vue'
import ArtIconButton from './ArtIconButton.vue'
import BrandMark from '../../app/BrandMark.vue'
import LoginLeftView from './LoginLeftView.vue'
const dark = defineModel<boolean>('dark', { required: true })
defineProps<{ title: string }>()
</script>

<template>
  <main class="art-auth">
    <LoginLeftView />
    <div class="auth-main">
      <header class="auth-top-bar">
        <span><BrandMark />星阁电竞</span>
        <ArtIconButton :icon="dark ? Sunny : Moon" aria-label="暗色主题" :aria-pressed="dark" @click="dark = !dark" />
      </header>
      <div class="auth-right-wrap">
        <div class="form">
          <h1 class="title">{{ title }}</h1>
          <slot />
        </div>
      </div>
    </div>
  </main>
</template>

<style scoped>
.art-auth { display: flex; width: 100%; min-height: 100dvh; background: var(--surface); }
.auth-main { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.auth-top-bar, .auth-top-bar span { display: flex; align-items: center; gap: 10px; }
.auth-top-bar { justify-content: flex-end; padding: 20px 24px; }
.auth-top-bar span { display: none; margin-right: auto; font-size: 19px; }
.auth-right-wrap { display: grid; place-items: center; flex: 1; padding: 26px 28px 100px; grid-template-columns: minmax(0,1fr); }
.form { width: min(100%, 390px); min-width: 0; animation: art-appear .35s ease; }
.title { font-size: 29px; font-weight: 600; margin: 0 0 30px; }
.form :deep(.el-form-item) { margin-bottom: 24px; }
.form :deep(.el-input__wrapper), .form :deep(.el-button) { min-height: 46px; }
@media (max-width: 1180px) { .auth-top-bar span { display: flex; } }
</style>
