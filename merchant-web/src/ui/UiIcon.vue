
<script setup lang="ts">
const props=defineProps<{name:keyof typeof paths}>()
const paths={
  people:'M15 20v-2a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v2M12 7a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0Zm4-3a3.5 3.5 0 0 1 0 6.5M18 13a5 5 0 0 1 4 5v2',
  moon:'M21 14a9 9 0 1 1-11-11 8 8 0 0 0 11 11Z',
  sun:'M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5M19 5l-1.5 1.5M5 19l1.5-1.5M19 19l-1.5-1.5',
  density:'M4 5h16M4 10h16M4 14h16M4 19h16',
  fold:'M3 5h18M3 19h18M3 10h8m-8 4h8m8-5-3 3 3 3',
  eye:'M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Zm13 0a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
  hidden:'M3 3l18 18M6 6c-2 2-4 6-4 6s4 7 10 7c2 0 3-.5 5-1.5m2-2.5 3-3s-4-7-10-7h-2M9 10a3 3 0 0 0 4 5',
  home:'M3 10.5 12 3l9 7.5M5 9v11h14V9M10 20v-6h4v6',
  orders:'M7 4H5v16h14V4h-2M9 3h6v4H9zM8 11h8m-8 4h8',
  chat:'M4 5h16v12H9l-5 3V5zm4 5h8m-8 3h6',
  catalog:'M3 7 12 3l9 4v10l-9 4-9-4V7zm0 .5L12 12l9-4.5M12 12v9',
  finance:'M4 20V4m0 16h16M8 16v-4m4 4V8m4 8v-6',
  building:'M4 20h16M6 20V7l6-3 6 3v13M10 20v-5h4v5M9 9h.01m3 0h.01m3 0h.01',
  'chevron-down':'m6 9 6 6 6-6',
  'chevron-right':'m9 6 6 6-6 6',
  'chevron-left':'m15 6-6 6 6 6',
  'arrow-up':'M12 19V5m-6 6 6-6 6 6',
  refresh:'M20 7v5h-5M4 17v-5h5M5 9a7 7 0 0 1 12-3l3 3M4 15l3 3a7 7 0 0 0 12-3',
  reset:'M3 12a9 9 0 1 0 3-6.7L3 8m0-5v5h5',
  download:'M12 3v12m-4-4 4 4 4-4M4 17v3h16v-3',
  search:'M10.5 17a6.5 6.5 0 1 1 0-13 6.5 6.5 0 0 1 0 13zm4.5-2 5 5',
  plus:'M12 5v14M5 12h14',
  close:'m6 6 12 12M18 6 6 18',
  'close-circle':'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zm-3-12 6 6m0-6-6 6',
  check:'m4 12 5 5L20 6',
  alert:'M12 7v6m0 4h.01M10.5 4l-8 14a1 1 0 0 0 .9 1.5h17.2a1 1 0 0 0 .9-1.5l-8-14a1.7 1.7 0 0 0-3 0z',
  settings:'M4 7h16M4 12h16M4 17h16M9 5v4m6 1v4m-6 1v4',
  clock:'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zm0-14v5l3 2',
  menu:'M4 6h16M4 12h16M4 18h16',
  upload:'M12 16V4m-4 4 4-4 4 4M4 17v3h16v-3',
  link:'m10 13 4-4m-6 6-1 1a3 3 0 1 1-4-4l5-5a3 3 0 0 1 4 0m0 10a3 3 0 0 0 4 0l5-5a3 3 0 1 0-4-4l-1 1',
  fullscreen:'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5',
  'exit-fullscreen':'M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5',
  columns:'M4 5h16v14H4zM9 5v14M15 5v14',
  stripe:'M4 7h16M4 12h16M4 17h16',
  border:'M4 4h16v16H4zM4 12h16M12 4v16',
}
</script>
<template>
  <svg v-if="paths[props.name]" class="ui-icon" viewBox="0 0 24 24" aria-hidden="true"
    fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round">
    <path :d="paths[props.name]"/>
  </svg>
</template>
