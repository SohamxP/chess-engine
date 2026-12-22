<script setup lang="ts">
import { RouterLink } from 'vue-router';
import { Button } from 'frappe-ui';
import StatusCard from '@/components/StatusCard.vue';
</script>

<template>
  <StatusCard
    kind="empty"
    title="Page not found"
    description="The requested route does not exist in PlySense."
  >
    <template #actions>
      <RouterLink to="/">
        <Button variant="solid">Return home</Button>
      </RouterLink>
      <RouterLink to="/play">
        <Button variant="subtle">Play chess</Button>
      </RouterLink>
    </template>
  </StatusCard>
</template>
