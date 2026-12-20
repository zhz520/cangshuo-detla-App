<!-- Keep native form submission blocked until an actual allowed option is chosen. -->
<script setup lang="ts">
import { computed, ref } from 'vue'
const value = defineModel<string>({ required: true })
const props = defineProps<{ options: Record<string, string>; label: string; disabled?: boolean }>()
const control = ref<{ focus(): void }>()
const attempted = ref(false)
const valid = computed(() => !!value.value && Object.hasOwn(props.options, value.value))
function invalid() {
  attempted.value = true
  control.value?.focus()
}
</script>
<template>
  <span class="art-required-select">
    <ElSelect ref="control" v-model="value" :teleported="false" :disabled="disabled"
      :aria-label="label" aria-required="true" :aria-invalid="attempted && !valid" placeholder="请选择">
      <ElOption v-for="(text, code) in options" :key="code" :value="code" :label="text" />
    </ElSelect>
    <input class="validity" type="text" aria-hidden="true" tabindex="-1" required
      :disabled="disabled" :value="valid ? value : ''" autocomplete="off" @invalid.prevent="invalid">
    <span v-if="attempted && !valid" class="error" role="alert">请选择{{ label }}</span>
  </span>
</template>
<style scoped>
.art-required-select { display: block; position: relative; min-width: 0; margin-top: 4px; }
.validity { position: absolute; height: 1px; width: 1px; padding: 0; border: 0; opacity: 0; pointer-events: none; }
.error { color: var(--danger); font-size: 12px; }
</style>
