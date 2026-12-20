<!-- Art Design Pro · views/login/LoginLeftView.vue · MIT · public/art-design-pro.LICENSE.txt -->
<!-- 登录、注册、忘记密码左侧背景 -->
<template>
  <div class="login-left-view">
    <div class="logo">
      <BrandMark />
      <h1 class="title">星阁电竞</h1>
    </div>

    <div class="left-img">
      <img :src="loginIcon" alt="">
    </div>

    <div class="geometric-decorations" aria-hidden="true">
      <div class="geo-element circle-outline"></div>
      <div class="geo-element square-rotated"></div>
      <div class="geo-element circle-small"></div>
      <div class="geo-element square-bottom-right"></div>
      <div class="geo-element bg-bubble"></div>
    </div>
  </div>
</template>

<script setup lang="ts">
import BrandMark from '../../app/BrandMark.vue'
import loginIcon from './login_icon.svg'
</script>

<style scoped>
  .login-left-view {
    position: relative;
    box-sizing: border-box;
    width: 65vw;
    min-height: 100dvh;
    padding: 15px;
    overflow: hidden;
    background-color: var(--el-color-primary-light-9);

    .logo {
      position: relative;
      z-index: 100;
      display: flex;
      align-items: center;

      .title {
        margin-left: 10px;
        font-size: 20px;
        font-weight: 400;
      }
    }

    .left-img {
      position: absolute;
      inset: 0;
      z-index: 10;
      width: min(66%, 650px); display: grid; align-items: center;
      margin: auto;
      animation: art-appear 0.6s cubic-bezier(0.25, 0.46, 0.45, 0.94) forwards;
    }

    .left-img img { width: 100%; }
    .geo-element { position: absolute; background: var(--el-color-primary-light-8); }
    .circle-outline { width: 32vw; height: 32vw; top: -18vw; right: 10%; border-radius: 50%; background: none; border: 1px solid var(--el-color-primary-light-7); }
    .square-rotated { top: 17%; left: 10%; width: 48px; height: 48px; transform: rotate(-25deg); border-radius: 12px; }
    .circle-small { bottom: 20%; right: 14%; width: 25px; height: 25px; border-radius: 50%; }
    .square-bottom-right { bottom: -48px; right: 3%; width: 126px; height: 126px; transform: rotate(45deg); border-radius: 24px; }
    .bg-bubble { bottom: -20vw; left: -18vw; width: 38vw; height: 38vw; border-radius: 50%; }
  }
  @media (max-width: 1600px) { .login-left-view { width: 60vw; } }
  @media (max-width: 1180px) { .login-left-view { display: none; } }
</style>
