import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as vue from 'vue';
import { loadSource } from './load-source.mjs';

function view(file, api, props = {}) {
  const mounted = [], unmounted = [];
  globalThis.document = { hidden: false, querySelector: () => null };
  globalThis.window = { location: { origin: 'http://localhost:5173' }, dispatchEvent() {} };
  globalThis.WebSocket = class { close() {} };
  const result = loadSource(`src/views/${file}.vue`, { vueSetup: true, imports: {
    vue: { ...vue, onMounted: fn => mounted.push(fn), onUnmounted: fn => unmounted.push(fn), watch: () => {} },
    'lucide-vue-next': {},
    '../api/workspace': { workspaceApi: api },
    '../api/httpClient': { apiBaseUrl: '' },
    '../api/shopflowApi': { shopflowApi: api, roleLabels: {} },
    '../auth/session': { dataSource: 'api', currentUser: vue.ref({ userId: 1, role: 'CUSTOMER' }) },
    '../data': { money: String },
    '../orders/cancellations': { canCancelOrder: () => false },
  } });
  return { app: result.default.setup(props, { expose() {}, emit() {} }), mounted, unmounted };
}
const room = id => ({ id, customerId: id, customerName: `Customer ${id}`, subject: 'Support', updatedAt: new Date().toISOString(), lastMessage: null });
const message = (id, roomId = 1) => ({ id, roomId, senderId: 2, senderName: 'Staff', body: `Message ${id}`, createdAt: new Date().toISOString() });

test('voucher rejects invalid percentages and normalizes optional cleared limits before saving', async () => {
  let input;
  const { app } = view('VouchersPage', { saveVoucher: async (_id, value) => { input = value; return { ...value, id: 1, currentUsageCount: 0 }; } });
  Object.assign(app.form, { code: ' music20 ', title: ' Offer ', discountValue: 101 });
  await app.save(); assert.equal(input, undefined);
  Object.assign(app.form, { discountValue: 20, maxDiscountAmount: '', maxUsagesTotal: '' });
  await app.save();
  assert.equal(input.code, 'MUSIC20'); assert.equal(input.title, 'Offer');
  assert.equal(input.maxDiscountAmount, null); assert.equal(input.maxUsagesTotal, null);
  assert.equal(app.vouchers.value.length, 1);
});
test('voucher rejects invalid dates and usage limits below the current count', async () => {
  let calls = 0;
  const { app } = view('VouchersPage', { saveVoucher: async () => { calls++; } });
  Object.assign(app.form, { code: 'USED', title: 'Used voucher', validFrom: 'bad' });
  await app.save(); assert.equal(calls, 0);
  Object.assign(app.form, { validFrom: '2026-01-01T10:00', validTo: '2026-12-01T10:00', maxUsagesTotal: 1 });
  app.editingId.value = 7; app.vouchers.value = [{ id: 7, currentUsageCount: 2 }];
  await app.save(); assert.equal(calls, 0);
});
test('chat ignores a delayed message response from a previously selected room', async () => {
  const pending = new Map();
  const { app } = view('ChatRoomPage', { messages: id => new Promise(resolve => pending.set(id, resolve)) });
  const first = app.open(room(1)), second = app.open(room(2));
  pending.get(2)([message(20, 2)]); await second;
  pending.get(1)([message(10, 1)]); await first;
  assert.equal(app.selected.value.id, 2); assert.deepEqual(app.messages.value.map(value => value.id), [20]);
});
test('chat fetches older messages with beforeId and preserves a failed draft', async () => {
  const calls = [];
  const { app } = view('ChatRoomPage', {
    messages: async (...args) => { calls.push(args); return args[2] ? [message(1), message(2)] : Array.from({ length: 100 }, (_, index) => message(index + 3)); },
    sendMessage: async () => { throw new Error('Offline'); },
  });
  await app.open(room(1)); assert.equal(app.hasOlder.value, true);
  await app.older(); assert.deepEqual(calls[1], [1, 0, 3]);
  assert.equal(app.messages.value[0].id, 1);
  app.draft.value = 'Please help'; await app.send();
  assert.equal(app.draft.value, 'Please help'); assert.equal(app.error.value, 'Offline');
});
test('sending while a poll is in flight does not skip intermediate replies', async () => {
  let pending, phase = 0; const cursors = [];
  const { app } = view('ChatRoomPage', {
    rooms: async () => [room(1)],
    messages: async (_id, after = 0) => {
      cursors.push(after);
      if (!after) return [message(1)];
      if (++phase === 1) return new Promise(resolve => { pending = resolve; });
      return [message(3)];
    },
    sendMessage: async () => message(3),
  });
  await app.open(room(1)); const poll = app.poll();
  await new Promise(resolve => setImmediate(resolve));
  app.draft.value = 'Reply'; await app.send(); pending([message(2)]); await poll;
  await app.poll();
  assert.deepEqual(cursors, [0, 1, 2]); assert.deepEqual(app.messages.value.map(value => value.id), [1, 2, 3]);
});
test('a new order request immediately removes the previous actionable details', async () => {
  let resolve;
  const { app } = view('AccountPage', { getMyOrder: () => new Promise(done => { resolve = done; }) }, { tab: 'purchases' });
  app.detail.value = { order: { id: 1 } };
  const loading = app.openOrder(2); assert.equal(app.detail.value, null);
  resolve({ order: { id: 2 }, returnableItems: [] }); await loading;
  assert.equal(app.detail.value.order.id, 2);
});
test('staff form cannot switch employees during an in-flight account creation', async () => {
  let resolve;
  const { app } = view('StaffPage', {
    createEmployee: () => new Promise(done => { resolve = done; }),
    getEmployees: async () => ({ items: [], totalPages: 0 }),
  });
  Object.assign(app.form, { displayName: 'New staff', email: 'staff@example.invalid', password: 'Test-password-2026' });
  const saving = app.createEmployee();
  app.edit({ userId: 3, displayName: 'Different account', email: 'other@example.invalid', role: 'WAREHOUSE', active: true });
  assert.equal(app.editingId.value, null); assert.equal(app.form.displayName, 'New staff');
  resolve({ username: 'staff@example.invalid' }); await saving;
  assert.equal(app.form.password, '');
});
test('chat and voucher routes enforce their respective roles', () => {
  const { canAccessPage } = loadSource('src/auth/permissions.ts');
  assert.equal(canAccessPage('vouchers', 'SHOP_OWNER'), true);
  for (const role of ['CUSTOMER', 'SALES_STAFF', 'WAREHOUSE', null]) assert.equal(canAccessPage('vouchers', role), false);
  for (const role of ['CUSTOMER', 'SALES_STAFF', 'SHOP_OWNER']) assert.equal(canAccessPage('chat', role), true);
  assert.equal(canAccessPage('chat', 'WAREHOUSE'), false);
});


test('integrated chat accepts HTTPS images and its protected media paths', () => {
  const { app } = view('ChatRoomPage', {});
  assert.equal(app.attachmentSource('https://example.invalid/proof.png'), 'https://example.invalid/proof.png');
  assert.equal(app.attachmentSource('/api/chat/rooms/1/media/2'), '/api/chat/rooms/1/media/2');
  assert.equal(app.attachmentSource('javascript:alert(1)'), '');
});

test('integrated return lifecycle labels preserve returning and completed states', () => {
  const { toReturnView } = loadSource('src/api/viewModels.ts');
  const input = { id: 1, orderId: 2, reason: 'Test', restockable: true, items: [], createdAt: '', updatedAt: '' };
  assert.equal(toReturnView({ ...input, status: 'RETURNING' }).status, 'Đang gửi trả');
  assert.equal(toReturnView({ ...input, status: 'COMPLETED' }).status, 'Đã hoàn tất');
});
