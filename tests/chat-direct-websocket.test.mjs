import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as vue from 'vue';
import { loadSource } from './load-source.mjs';

test('direct chat socket obtains a ticket and retains secure websocket protocol', async () => {
  const requests = [];
  let address, connection;
  globalThis.document = { hidden: false };
  globalThis.window = { location: { origin: 'https://frontend.example' }, dispatchEvent() {} };
  globalThis.WebSocket = class { constructor(url) { address = new URL(url); connection = this; } send(value) { this.sent = value; } close() {} };
  const component = loadSource('src/views/ChatRoomPage.vue', {
    vueSetup: true,
    env: { VITE_CHAT_WS_URL: 'wss://backend.example/ws/support' },
    imports: {
      vue: { ...vue, onMounted() {}, onUnmounted() {} },
      'lucide-vue-next': {},
      '../api/workspace': { workspaceApi: { messages: async () => [] } },
      '../api/httpClient': { apiBaseUrl: '/backend', apiRequest: async (path, options) => {
        requests.push({ path, method: options.method }); return { ticket: 'temporary-ticket' };
      } },
      '../auth/session': { dataSource: 'api', currentUser: vue.ref({ userId: 1, role: 'CUSTOMER' }) },
    },
  });
  const app = component.default.setup({}, { expose() {}, emit() {} });
  await app.open({ id: 7, customerName: 'Test', subject: 'Test' });
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(requests, [{ path: '/api/chat/rooms/7/socket-ticket', method: 'POST' }]);
  assert.equal(address.protocol, 'wss:');
  assert.equal(address.hostname, 'backend.example');
  assert.equal(address.searchParams.get('roomId'), '7');
  assert.equal(address.searchParams.has('ticket'), false);
  connection.onopen();
  assert.deepEqual(JSON.parse(connection.sent), { type: 'authenticate', ticket: 'temporary-ticket' });
});
