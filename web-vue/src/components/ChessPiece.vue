<script setup lang="ts">
import { computed } from 'vue';
const props = defineProps<{ piece: string }>();
const src = computed(() => '/pieces/' + (props.piece === props.piece.toUpperCase() ? 'w' : 'b') + props.piece.toUpperCase() + '.svg');
</script>
<template><img :src="src" alt="" draggable="false" class="pointer-events-none block h-full w-full select-none object-contain" /></template>
