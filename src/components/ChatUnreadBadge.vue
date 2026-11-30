<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue';
import { currentUser, dataSource } from '../auth/session';
import { workspaceApi } from '../api/workspace';

const unread = ref(0);
let timer: ReturnType<typeof setInterval> | undefined;
async function refresh() {
  if (dataSource !== 'api' || !currentUser.value || !['CUSTOMER', 'SHOP_OWNER', 'SALES_STAFF'].includes(currentUser.value.role)) { unread.value = 0; return; }
  try { unread.value = (await workspaceApi.unread()).count; } catch { /* Retry on the next refresh. */ }
}
onMounted(() => { void refresh(); timer = setInterval(() => void refresh(), 5000); window.addEventListener('shopflow:chat-read', refresh); });
onUnmounted(() => { clearInterval(timer); window.removeEventListener('shopflow:chat-read', refresh); });
</script>
<template><span v-if="unread" :aria-label="`${unread} tin nhắn chưa đọc`" style="background:#b91c1c;color:white;border-radius:1em;padding:0.1em 0.45em">{{ unread }}</span></template>
