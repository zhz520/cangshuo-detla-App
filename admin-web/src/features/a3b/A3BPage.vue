<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import {ref} from 'vue'
import {useAdmin} from '../../core/context'
import PlatformCatalog from './PlatformCatalog.vue'
import OperationsDesk from './OperationsDesk.vue'
const {can,session,route}=useAdmin()
const desk=ref(route.value?.query.mode==='users')
</script>
<template>
  <div class="ui-page">
    <nav v-if="can('A3-B.write')&&session?.roles.includes('SUPER_ADMIN')" class="ui-toolbar" aria-label="运营工作区">
      <ArtButton class="ui-btn" :class="{'ui-btn--primary':!desk}" :aria-pressed="!desk" @click="desk=false">店铺内容</ArtButton>
      <ArtButton class="ui-btn" :class="{'ui-btn--primary':desk}" :aria-pressed="desk" @click="desk=true">达人、用户与订单</ArtButton>
    </nav>
    <OperationsDesk v-if="desk&&can('A3-B.write')&&session?.roles.includes('SUPER_ADMIN')"
      :initial-mode="route?.query.mode==='users'?'users':undefined" />
    <PlatformCatalog v-else />
  </div>
</template>
