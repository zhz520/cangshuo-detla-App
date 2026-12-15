<script setup lang="ts">
import {ref} from 'vue'
import {useAdmin} from '../../core/context'
import PlatformCatalog from './PlatformCatalog.vue'
import OperationsDesk from './OperationsDesk.vue'
const {can,session}=useAdmin()
const desk=ref(false)
</script>
<template>
  <div class="ui-page">
    <nav v-if="can('A3-B.write')&&session?.roles.includes('SUPER_ADMIN')" class="ui-toolbar" aria-label="运营工作区">
      <button class="ui-btn" :class="{'ui-btn--primary':!desk}" :aria-pressed="!desk" @click="desk=false">店铺内容</button>
      <button class="ui-btn" :class="{'ui-btn--primary':desk}" :aria-pressed="desk" @click="desk=true">达人、用户与订单</button>
    </nav>
    <OperationsDesk v-if="desk&&can('A3-B.write')&&session?.roles.includes('SUPER_ADMIN')" />
    <PlatformCatalog v-else />
  </div>
</template>
