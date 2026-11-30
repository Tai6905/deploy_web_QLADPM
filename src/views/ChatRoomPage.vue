<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue';
import { ArrowLeft, MessageCircle, Send, RefreshCw } from 'lucide-vue-next';
import { workspaceApi, type ChatMessage, type ChatRoom } from '../api/workspace';
import { apiBaseUrl, apiRequest } from '../api/httpClient';
import { currentUser, dataSource } from '../auth/session';
import StorefrontNav from '../components/StorefrontNav.vue';
const rooms = ref<ChatRoom[]>([]), messages = ref<ChatMessage[]>([]), selected = ref<ChatRoom | null>(null);
const loading = ref(false), threadLoading = ref(false), sending = ref(false), error = ref(''), draft = ref(''), search = ref('');
const olderLoading = ref(false), hasOlder = ref(false), polling = ref(false);
const thread = ref<HTMLElement | null>(null);
const support = computed(() => ['SHOP_OWNER', 'SALES_STAFF'].includes(currentUser.value?.role ?? ''));
const visibleRooms = computed(() => rooms.value.filter(r => `${r.customerName} ${r.subject} ${r.lastMessage ?? ''}`.toLowerCase().includes(search.value.toLowerCase())));
let roomLoadId = 0, receivedThrough = 0;
let timer: ReturnType<typeof setInterval> | undefined, selectionId = 0, disposed = false;
let socket: WebSocket | undefined;
let connectionAttempt = 0;
let reconnectTimer: ReturnType<typeof setTimeout> | undefined;
async function connect(room: ChatRoom, after: number) {
  const attempt = ++connectionAttempt;
  clearTimeout(reconnectTimer); const previous = socket; socket = undefined; previous?.close();
  const selection = selectionId;
  const directUrl = import.meta.env.VITE_CHAT_WS_URL;
  let ticket: string | undefined;
  if (directUrl) {
    try {
      ({ ticket } = await apiRequest<{ ticket: string }>(`/api/chat/rooms/${room.id}/socket-ticket`, { method: 'POST' }));
    } catch {
      if (!disposed && selection === selectionId && attempt === connectionAttempt) reconnectTimer = setTimeout(() => void connect(room, receivedThrough), 5000);
      return;
    }
  }
  if (disposed || selection !== selectionId || attempt !== connectionAttempt || selected.value?.id !== room.id) return;
  const url = new URL(directUrl || `${apiBaseUrl}/ws/support`, window.location.origin);
  if (url.protocol === 'https:') url.protocol = 'wss:';
  else if (url.protocol === 'http:') url.protocol = 'ws:';
  url.searchParams.set('roomId', String(room.id)); url.searchParams.set('afterId', String(after));
  const connection = new WebSocket(url); socket = connection;
  if (ticket) connection.onopen = () => connection.send(JSON.stringify({ type: 'authenticate', ticket }));
  connection.onclose = () => {
    if (!disposed && socket === connection && selected.value?.id === room.id) reconnectTimer = setTimeout(() => connect(room, receivedThrough), 5000);
  };
  connection.onmessage = event => {
    if (disposed || socket !== connection || selected.value?.id !== room.id) return;
    try {
      const payload = JSON.parse(event.data) as { type: string; message?: ChatMessage };
      const message = payload.message;
      if (payload.type !== 'message' || !message || messages.value.some(item => item.id === message.id)) return;
      messages.value.push(message); messages.value.sort((a,b) => a.id - b.id);
      receivedThrough = Math.max(receivedThrough, message.id); void scrollDown(); void loadRooms(); void markRead(room.id, message.id);
    } catch { /* The periodic REST refresh remains available. */ }
  };
}
async function loadRooms() { try { rooms.value = await workspaceApi.rooms(); } catch { /* Polling reports failures. */ } }
async function markRead(room: number, last: number) { if (!last || document.hidden) return; try { await workspaceApi.markRead(room, last); window.dispatchEvent(new Event('shopflow:chat-read')); } catch { /* The next refresh retries. */ } }
async function sendImage(event: Event) {
  const input = event.target as HTMLInputElement, image = input.files?.[0], room = selected.value;
  input.value = '';
  if (!image || !room || sending.value) return;
  if (!['image/jpeg','image/png','image/webp'].includes(image.type) || image.size > 3 * 1024 * 1024) { error.value = 'Chọn ảnh JPEG, PNG hoặc WebP không quá 3 MiB.'; return; }
  sending.value = true;
  try { const message = await workspaceApi.sendImage(room.id, image); if (selected.value?.id === room.id && !messages.value.some(item => item.id === message.id)) messages.value.push(message); await scrollDown(true); }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Không gửi được ảnh.'; }
  finally { sending.value = false; }
}
function attachmentSource(value: string) {
  if (value.startsWith('https://')) return value;
  return value.startsWith('/api/chat/rooms/') ? apiBaseUrl + value : '';
}
const date = (value: string) => new Date(value).toLocaleString('vi-VN', { hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit' });
async function scrollDown(force = false) { const el = thread.value; const nearEnd = !el || el.scrollHeight - el.scrollTop - el.clientHeight < 100; await nextTick(); if (thread.value && (force || nearEnd)) thread.value.scrollTop = thread.value.scrollHeight; }
async function open(room: ChatRoom) { if (sending.value) return; socket?.close(); const request = ++selectionId; selected.value = room; messages.value = []; receivedThrough = 0; hasOlder.value = false; draft.value = ''; threadLoading.value = true; error.value = ''; try { const result = await workspaceApi.messages(room.id); if (disposed || request !== selectionId) return; messages.value = result; receivedThrough = result.at(-1)?.id ?? 0; hasOlder.value = result.length === 100; connect(room, receivedThrough); void markRead(room.id, receivedThrough); await scrollDown(true); } catch (e) { if (request === selectionId) error.value = e instanceof Error ? e.message : 'Không tải được tin nhắn.'; } finally { if (request === selectionId) threadLoading.value = false; } }
async function load() { if (dataSource !== 'api') return; loading.value = true; error.value = ''; const request = ++roomLoadId; try { const result = await workspaceApi.rooms(); if (disposed || request !== roomLoadId) return; rooms.value = result; if (!selected.value && rooms.value.length) await open(rooms.value[0]!); } catch (e) { error.value = e instanceof Error ? e.message : 'Không tải được phòng chat.'; } finally { loading.value = false; } }
async function create() { if (loading.value || dataSource !== 'api') return; loading.value = true; error.value = ''; try { const room = await workspaceApi.createRoom('Tư vấn mua hàng và hỗ trợ đơn hàng'); if (disposed) return; if (!rooms.value.some(r => r.id === room.id)) rooms.value.unshift(room); await open(room); } catch (e) { error.value = e instanceof Error ? e.message : 'Không mở được cuộc trò chuyện.'; } finally { loading.value = false; } }
async function poll() { if (disposed || polling.value || loading.value || threadLoading.value || sending.value || document.hidden || dataSource !== 'api') return; polling.value = true; const request = selectionId, roomId = selected.value?.id; try { const result = await workspaceApi.rooms(); if (disposed) return; rooms.value = result; if (request !== selectionId) return; if (roomId) { const added = await workspaceApi.messages(roomId, receivedThrough); if (disposed || request !== selectionId) return; receivedThrough = added.at(-1)?.id ?? receivedThrough; const seen = new Set(messages.value.map(m => m.id)); messages.value = [...messages.value, ...added.filter(m => !seen.has(m.id))].sort((a,b) => a.id - b.id); void markRead(roomId, receivedThrough); if (added.length) await scrollDown(); } error.value = ''; } catch (e) { if (!disposed && request === selectionId) error.value = e instanceof Error ? e.message : 'Mất kết nối phòng chat.'; } finally { polling.value = false; } }
async function send() { const body = draft.value.trim(), room = selected.value; if (body.length > 2000) return; if (!body || !room || sending.value || threadLoading.value) return; sending.value = true; error.value = ''; const request = selectionId; try { const result = await workspaceApi.sendMessage(room.id, body); if (disposed || request !== selectionId) return; if (!messages.value.some(m => m.id === result.id)) messages.value.push(result); messages.value.sort((a,b) => a.id - b.id); draft.value = ''; const current = rooms.value.find(r => r.id === room.id); if (current) { current.lastMessage = result.body; current.updatedAt = result.createdAt; rooms.value.sort((a,b) => b.updatedAt.localeCompare(a.updatedAt)); } await scrollDown(true); } catch (e) { error.value = e instanceof Error ? e.message : 'Không gửi được tin nhắn.'; } finally { sending.value = false; } }
async function older() {
  const room = selected.value, first = messages.value[0]?.id, request = selectionId;
  if (!room || !first || olderLoading.value) return;
  olderLoading.value = true;
  try {
    const result = await workspaceApi.messages(room.id, 0, first);
    if (disposed || request !== selectionId) return;
    const el = thread.value, height = el?.scrollHeight ?? 0;
    const seen = new Set(messages.value.map(message => message.id));
    messages.value.unshift(...result.filter(message => !seen.has(message.id)));
    hasOlder.value = result.length === 100;
    await nextTick(); if (el) el.scrollTop += el.scrollHeight - height;
  } catch (cause) { if (!disposed && request === selectionId) error.value = cause instanceof Error ? cause.message : 'Không tải được lịch sử.'; }
  finally { olderLoading.value = false; }
}
function enter(event: KeyboardEvent) { if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) { event.preventDefault(); void send(); } }
onMounted(async () => { await load(); if (!disposed) timer = setInterval(() => void poll(), 5000); });
onUnmounted(() => { disposed = true; ++selectionId; ++roomLoadId; clearInterval(timer); clearTimeout(reconnectTimer); socket?.close(); });
</script>
<template>
  <main class="account-page chat-page">
    <StorefrontNav />
    <div class="account-content workspace-feature"><div class="feature-toolbar"><div><RouterLink :to="support ? '/orders' : '/profile'" class="text-link"><ArrowLeft :size="15" /> {{ support ? 'Về quản lý đơn hàng' : 'Về tài khoản' }}</RouterLink><h1>{{ support ? 'Hộp thư hỗ trợ' : 'Trò chuyện với ShopFlow' }}</h1><p>Tư vấn nhạc cụ, theo dõi đơn hàng và hỗ trợ sau mua.</p></div><button class="button button-outline" :disabled="loading || dataSource !== 'api'" @click="load"><RefreshCw :size="16" /> Tải lại</button></div>
    <p v-if="dataSource === 'demo'" class="feature-notice">Phòng chat cần kết nối API để lưu và nhận tin nhắn.</p><p v-if="error" role="alert" class="form-error">{{ error }}</p>
    <div class="chat-layout panel"><aside class="chat-inbox"><h2><MessageCircle :size="18" /> Cuộc trò chuyện</h2><label class="sr-only" for="chat-search">Tìm cuộc trò chuyện</label><input id="chat-search" v-model="search" type="search" placeholder="Tìm cuộc trò chuyện…" /><p v-if="loading" role="status">Đang tải hộp thư…</p><button v-for="room in visibleRooms" :key="room.id" class="chat-room" :aria-current="selected?.id === room.id ? 'true' : undefined" :class="{ 'is-active': selected?.id === room.id }" :disabled="sending" @click="open(room)"><strong>{{ support ? room.customerName : 'ShopFlow · Hỗ trợ' }}</strong><span>{{ room.lastMessage || room.subject }}</span><small>{{ date(room.updatedAt) }}</small></button><p v-if="!loading && !visibleRooms.length" class="feature-empty">Chưa có cuộc trò chuyện phù hợp.</p><button v-if="!support && !rooms.length" class="button button-primary" :disabled="loading || dataSource !== 'api'" @click="create">Bắt đầu trò chuyện</button></aside>
    <section class="chat-conversation" aria-label="Nội dung cuộc trò chuyện"><template v-if="selected"><header class="chat-thread-heading"><strong>{{ support ? selected.customerName : 'Đội ngũ ShopFlow' }}</strong><span>{{ selected.subject }}</span></header><div ref="thread" class="chat-messages" aria-live="polite" aria-relevant="additions"><button v-if="hasOlder && !threadLoading" class="button button-outline chat-more" :disabled="olderLoading" @click="older">{{ olderLoading ? 'Đang tải…' : 'Xem tin nhắn cũ hơn' }}</button><p v-if="threadLoading" role="status">Đang tải tin nhắn…</p><p v-else-if="!messages.length" class="feature-empty">Gửi lời nhắn đầu tiên để bắt đầu cuộc trò chuyện.</p><article v-for="message in messages" :key="message.id" class="chat-message" :class="{ 'is-mine': message.senderId === currentUser?.userId }"><strong>{{ message.senderName }}</strong><p>{{ message.body }}</p><img v-if="message.attachmentUrl" :src="attachmentSource(message.attachmentUrl)" referrerpolicy="no-referrer" alt="Ảnh được gửi trong cuộc trò chuyện" style="max-width: 240px; max-height: 240px; object-fit: contain" /><time :datetime="message.createdAt">{{ date(message.createdAt) }}</time></article><button v-if="messages.length && !threadLoading" class="button button-outline chat-more" :disabled="polling" @click="poll">Kiểm tra tin mới</button></div><form class="chat-composer" @submit.prevent="send"><label class="chat-image-input">Gửi ảnh <input type="file" accept="image/jpeg,image/png,image/webp" :disabled="sending || threadLoading" @change="sendImage" /></label><label for="chat-draft" class="sr-only">Nhập tin nhắn</label><textarea id="chat-draft" v-model="draft" maxlength="2000" rows="2" placeholder="Nhập tin nhắn…" :disabled="sending || threadLoading" @keydown="enter" /><button class="button button-primary" :disabled="!draft.trim() || sending || threadLoading"><Send :size="17" /> {{ sending ? 'Đang gửi…' : 'Gửi' }}</button><small>Enter để gửi · Shift + Enter để xuống dòng · {{ draft.length }}/2000</small></form></template><div v-else class="chat-welcome"><MessageCircle :size="40" /><h2>Mọi hỗ trợ bắt đầu từ một lời nhắn</h2><p>{{ support ? 'Chọn cuộc trò chuyện để phản hồi khách hàng.' : 'Kết nối với cửa hàng để được tư vấn và hỗ trợ.' }}</p><button v-if="!support && !rooms.length" class="button button-primary" :disabled="loading || dataSource !== 'api'" @click="create">Bắt đầu trò chuyện</button></div></section></div>
    </div>
  </main>
</template>
