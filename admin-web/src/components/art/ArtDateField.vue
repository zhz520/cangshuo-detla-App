<script setup lang="ts">
const value = defineModel<string>({ required: true })
const props = defineProps<{ withTime?: boolean; label: string; disabled?: boolean; minYear?: number }>()
const emit = defineEmits<{ edit: [] }>()
function setValue(next: string | null) {
  value.value = next ?? ''
  emit('edit')
}
function disabledDate(day: Date) {
  return props.minYear !== undefined && day.getFullYear() < props.minYear
}
</script>
<template>
  <ElDatePicker class="art-date-field" :type="withTime ? 'datetime' : 'date'"
    :model-value="value" :disabled="disabled" :disabled-date="disabledDate"
    :aria-label="label" :placeholder="label" :editable="false" clearable
    :format="withTime ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'"
    :value-format="withTime ? 'YYYY-MM-DD[T]HH:mm' : 'YYYY-MM-DD'"
    @update:model-value="setValue" />
</template>
<style scoped>
.art-date-field { max-width: 100%; }
</style>
