<script setup lang="ts">
import StatusCard from '@/components/StatusCard.vue';
defineProps<{ initialTab?: 'search' | 'bitboards' }>();
</script>

<template>
  <StatusCard kind="empty" title="Search & Bitboard Lab" description="Built in milestone F5." />
</template>
