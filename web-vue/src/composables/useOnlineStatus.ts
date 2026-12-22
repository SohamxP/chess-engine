import { onMounted, onUnmounted, ref } from 'vue';

export function useOnlineStatus() {
  const online = ref(typeof navigator !== 'undefined' ? navigator.onLine : true);

  function handleOnline() {
    online.value = true;
  }
  function handleOffline() {
    online.value = false;
  }

  onMounted(() => {
    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);
  });

  onUnmounted(() => {
    window.removeEventListener('online', handleOnline);
    window.removeEventListener('offline', handleOffline);
  });

  return { online };
}
