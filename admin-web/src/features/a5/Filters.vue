<script setup lang="ts">
import {ref} from 'vue'
import {adminId} from '../../core/decimal.ts'
import {dateText} from '../a4/contracts.ts'
const props=defineProps<{showDate?:boolean;busy:boolean}>()
const emit=defineEmits<{search:[{clubId:string;date?:string}];invalidate:[]}>()
const club=ref(''),day=ref(''),error=ref('')
function apply(){
  error.value=''
  try {
    emit('search',{clubId:adminId(club.value.trim()),date:props.showDate&&day.value?dateText(day.value):undefined})
  } catch {error.value='请输入有效的私域俱乐部编号和账期日期。'}
}
function edited(){error.value='';emit('invalidate')}
</script>
<template>
  <form class="ui-panel" @submit.prevent="apply">
    <div class="ui-toolbar">
      <label>私域俱乐部编号 <input v-model="club" required class="ui-input" type="text" inputmode="numeric" maxlength="19" @input="edited"></label>
      <label v-if="showDate">账期日期（北京时间） <input v-model="day" class="ui-input" type="date" min="2000-01-01" @input="edited"></label>
      <button type="submit" class="ui-btn ui-btn--primary" :disabled="busy">查询</button>
    </div>
    <p v-if="showDate">留空查询服务端认定的上一完整账日。未结束的账日不可查。</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
  </form>
</template>
