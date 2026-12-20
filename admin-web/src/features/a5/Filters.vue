<script setup lang="ts">
import ArtDateField from '../../components/art/ArtDateField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtForm from '../../components/art/ArtForm.vue'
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
  <ArtForm class="ui-panel" @submit.prevent="apply">
    <div class="ui-toolbar">
      <label>私域俱乐部编号 <ElInput class="art-field" v-model="club" required type="text" inputmode="numeric" maxlength="19" @input="edited" /></label>
      <label v-if="showDate">账期日期（北京时间） <ArtDateField v-model="day" label="账期日期" :min-year="2000" @edit="edited" /></label>
      <ArtButton type="primary" native-type="submit" class="ui-btn ui-btn--primary" :disabled="busy">查询</ArtButton>
    </div>
    <p v-if="showDate">留空默认上一个完整账日。</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
  </ArtForm>
</template>
