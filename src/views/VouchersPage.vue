<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue';
import { Plus, Search, Ticket, Pencil, X } from 'lucide-vue-next';
import { workspaceApi, type ManagedVoucher, type VoucherInput } from '../api/workspace';
import { dataSource } from '../auth/session';
import { money } from '../data';
const vouchers = ref<ManagedVoucher[]>([]), loading = ref(false), saving = ref(false);
const error = ref(''), success = ref(''), search = ref(''), status = ref('all');
const editing = ref(false), editingId = ref<number | null>(null);
let disposed = false, loadId = 0;
onUnmounted(() => { disposed = true; ++loadId; });
const localDate = (value: string) => { const d = new Date(value); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
function defaults() { return { code: '', title: '', discountType: 'PERCENTAGE' as VoucherInput['discountType'], discountValue: 10, maxDiscountAmount: null as number | null, minOrderValue: 0, maxUsagesTotal: null as number | null, maxUsagesPerUser: 1, validFrom: localDate(new Date().toISOString()), validTo: localDate(new Date(Date.now() + 30 * 86400000).toISOString()), status: 'ACTIVE' as VoucherInput['status'] }; }
const form = reactive(defaults());
function state(v: ManagedVoucher) { if (new Date(v.validTo).getTime() <= Date.now()) return 'Hết hạn'; if (v.status !== 'ACTIVE') return 'Tạm dừng'; if (v.maxUsagesTotal != null && v.currentUsageCount >= v.maxUsagesTotal) return 'Hết lượt'; if (new Date(v.validFrom).getTime() > Date.now()) return 'Sắp diễn ra'; return 'Đang áp dụng'; }
const visible = computed(() => vouchers.value.filter(v => (!search.value || `${v.code} ${v.title}`.toLowerCase().includes(search.value.trim().toLocaleLowerCase('vi-VN'))) && (status.value === 'all' || state(v) === status.value)));
const activeCount = computed(() => vouchers.value.filter(v => state(v) === 'Đang áp dụng').length);
async function load() {
  if (dataSource !== 'api' || saving.value) return;
  const request = ++loadId; loading.value = true; error.value = '';
  try { const result = await workspaceApi.vouchers(); if (!disposed && request === loadId) vouchers.value = result; }
  catch (e) { if (!disposed && request === loadId) error.value = e instanceof Error ? e.message : 'Không tải được voucher.'; }
  finally { if (request === loadId) loading.value = false; }
}
async function edit(v?: ManagedVoucher) { if (saving.value) return; editingId.value = v?.id ?? null; Object.assign(form, v ? { ...v, status: v.status === 'ACTIVE' ? 'ACTIVE' as const : 'INACTIVE' as const, validFrom: localDate(v.validFrom), validTo: localDate(v.validTo) } : defaults()); editing.value = true; error.value = ''; success.value = ''; await nextTick(); document.querySelector<HTMLElement>('.voucher-editor')?.scrollIntoView({ behavior: 'smooth', block: 'start' }); document.querySelector<HTMLInputElement>('.voucher-editor input')?.focus({ preventScroll: true }); }
async function save() {
  if (saving.value) return;
  if (![form.validFrom, form.validTo].every(value => Number.isFinite(new Date(value).getTime())) || new Date(form.validTo) <= new Date(form.validFrom)) { error.value = 'Ngày kết thúc phải sau ngày bắt đầu.'; return; }
  const maximum = form.maxDiscountAmount == null || String(form.maxDiscountAmount) === '' ? null : Number(form.maxDiscountAmount);
  const totalUses = form.maxUsagesTotal == null || String(form.maxUsagesTotal) === '' ? null : Number(form.maxUsagesTotal);
  if (!/^[A-Za-z0-9_-]{1,50}$/.test(form.code.trim()) || !form.title.trim() || form.title.trim().length > 255) { error.value = 'Nhập mã và tên voucher hợp lệ.'; return; }
  if (!Number.isSafeInteger(form.discountValue) || form.discountValue < 1 || form.discountValue > (form.discountType === 'PERCENTAGE' ? 100 : 9999999999) || !Number.isSafeInteger(form.minOrderValue) || form.minOrderValue < 0 || form.minOrderValue > 9999999999 || (maximum != null && (!Number.isSafeInteger(maximum) || maximum < 1 || maximum > 9999999999))) { error.value = 'Kiểm tra mức giảm, mức giảm tối đa và giá trị đơn tối thiểu.'; return; }
  const used = vouchers.value.find(v => v.id === editingId.value)?.currentUsageCount ?? 0;
  if ((totalUses != null && (!Number.isInteger(totalUses) || totalUses < Math.max(1, used) || totalUses > 2147483647)) || !Number.isInteger(form.maxUsagesPerUser) || form.maxUsagesPerUser < 1 || form.maxUsagesPerUser > 2147483647) { error.value = 'Giới hạn lượt dùng phải hợp lệ và không thấp hơn số lượt đã dùng.'; return; }
  saving.value = true; error.value = ''; success.value = '';
  try { const result = await workspaceApi.saveVoucher(editingId.value, { ...form, maxDiscountAmount: maximum, maxUsagesTotal: totalUses, code: form.code.trim().toUpperCase(), title: form.title.trim(), validFrom: new Date(form.validFrom).toISOString(), validTo: new Date(form.validTo).toISOString() }); if (disposed) return; const index = vouchers.value.findIndex(v => v.id === result.id); if (index < 0) vouchers.value.unshift(result); else vouchers.value[index] = result; editing.value = false; success.value = 'Đã lưu thiết lập voucher. Mã đang hoạt động sẽ xuất hiện ở bước thanh toán khi đến thời gian áp dụng.'; } catch (e) { error.value = e instanceof Error ? e.message : 'Không lưu được voucher.'; } finally { saving.value = false; }
}
onMounted(load);
</script>
<template>
  <div class="workspace-feature">
    <p v-if="dataSource === 'demo'" class="feature-notice">Kết nối API để tạo và quản lý voucher của cửa hàng.</p>
    <p v-if="error" class="form-error" role="alert">{{ error }} <button v-if="!editing" class="text-link" @click="load">Thử lại</button></p>
    <p v-if="success" class="form-success" role="status">{{ success }}</p>
    <div class="feature-metrics"><article><Ticket :size="20" /><span>Tất cả voucher<strong>{{ vouchers.length }}</strong></span></article><article><span>Đang áp dụng<strong>{{ activeCount }}</strong></span></article><article><span>Lượt đã sử dụng<strong>{{ vouchers.reduce((sum, v) => sum + v.currentUsageCount, 0) }}</strong></span></article></div>
    <section class="panel feature-panel">
      <div class="feature-toolbar"><div><h2>Ưu đãi của cửa hàng</h2><p>Thiết lập mức giảm, thời gian và giới hạn sử dụng.</p></div><button class="button button-primary" :disabled="dataSource !== 'api' || loading" @click="edit()"><Plus :size="16" /> Tạo voucher</button></div>
      <div class="feature-filters"><label class="feature-search"><Search :size="16" /><input v-model="search" type="search" placeholder="Tìm mã hoặc tên ưu đãi" aria-label="Tìm voucher" /></label><select v-model="status" aria-label="Trạng thái voucher"><option value="all">Tất cả trạng thái</option><option v-for="s in ['Đang áp dụng', 'Sắp diễn ra', 'Tạm dừng', 'Hết hạn', 'Hết lượt']" :key="s">{{ s }}</option></select><button class="button button-outline" :disabled="loading || dataSource !== 'api'" @click="load">Tải lại</button></div>
      <p v-if="loading" class="feature-empty" role="status">Đang tải voucher…</p>
      <div v-else class="voucher-grid"><article v-for="v in visible" :key="v.id" class="voucher-card"><div class="voucher-card-top"><code>{{ v.code }}</code><span class="status-badge" :class="state(v) === 'Đang áp dụng' ? 'status-success' : 'status-pending'">{{ state(v) }}</span></div><h3>{{ v.title }}</h3><strong class="voucher-value">{{ v.discountType === 'PERCENTAGE' ? `Giảm ${v.discountValue}%` : `Giảm ${money(v.discountValue)}` }}</strong><p>Đơn từ {{ money(v.minOrderValue) }}<span v-if="v.maxDiscountAmount != null"> · Tối đa {{ money(v.maxDiscountAmount) }}</span></p><dl><div><dt>Đã dùng</dt><dd>{{ v.currentUsageCount }} / {{ v.maxUsagesTotal ?? 'Không giới hạn' }}</dd></div><div><dt>Mỗi tài khoản</dt><dd>{{ v.maxUsagesPerUser }} lượt</dd></div><div><dt>Thời gian</dt><dd>{{ new Date(v.validFrom).toLocaleDateString('vi-VN') }} – {{ new Date(v.validTo).toLocaleDateString('vi-VN') }}</dd></div></dl><button class="button button-outline" :disabled="saving" @click="edit(v)"><Pencil :size="14" /> Chỉnh sửa</button></article><p v-if="!visible.length" class="feature-empty">{{ vouchers.length ? 'Không có voucher phù hợp bộ lọc.' : 'Chưa có voucher. Tạo ưu đãi đầu tiên cho khách hàng của bạn.' }}</p></div>
    </section>
    <section v-if="editing" class="panel feature-panel voucher-editor" aria-labelledby="voucher-editor-title">
      <div class="feature-toolbar"><h2 id="voucher-editor-title">{{ editingId == null ? 'Tạo voucher mới' : 'Chỉnh sửa voucher' }}</h2><button class="icon-button" :disabled="saving" aria-label="Đóng biểu mẫu" @click="editing = false"><X :size="20" /></button></div>
      <form class="feature-form" @submit.prevent="save"><fieldset :disabled="saving">
        <label>Mã voucher<input v-model="form.code" required maxlength="50" pattern="[A-Za-z0-9_-]+" :readonly="(vouchers.find(v => v.id === editingId)?.currentUsageCount ?? 0) > 0" placeholder="VD: MOC20" /></label><label>Tên ưu đãi<input v-model="form.title" required maxlength="255" /></label>
        <label>Loại giảm<select v-model="form.discountType"><option value="PERCENTAGE">Theo phần trăm</option><option value="FIXED_AMOUNT">Số tiền cố định</option></select></label><label>{{ form.discountType === 'PERCENTAGE' ? 'Mức giảm (%)' : 'Mức giảm (VND)' }}<input v-model.number="form.discountValue" required type="number" min="1" :max="form.discountType === 'PERCENTAGE' ? 100 : 9999999999" step="1" /></label>
        <label>Giảm tối đa (VND, để trống nếu không giới hạn)<input v-model.number="form.maxDiscountAmount" type="number" min="1" max="9999999999" step="1" @change="form.maxDiscountAmount = form.maxDiscountAmount === ('' as unknown) ? null : form.maxDiscountAmount" /></label><label>Đơn hàng tối thiểu (VND)<input v-model.number="form.minOrderValue" required type="number" min="0" max="9999999999" step="1" /></label>
        <label>Tổng lượt dùng (để trống nếu không giới hạn)<input v-model.number="form.maxUsagesTotal" type="number" :min="Math.max(1, vouchers.find(v => v.id === editingId)?.currentUsageCount ?? 0)" max="2147483647" step="1" @change="form.maxUsagesTotal = form.maxUsagesTotal === ('' as unknown) ? null : form.maxUsagesTotal" /></label><label>Lượt dùng mỗi tài khoản<input v-model.number="form.maxUsagesPerUser" required type="number" min="1" max="2147483647" step="1" /></label>
        <label>Bắt đầu<input v-model="form.validFrom" required type="datetime-local" /></label><label>Kết thúc<input v-model="form.validTo" required type="datetime-local" /></label><label>Trạng thái<select v-model="form.status"><option value="ACTIVE">Hoạt động</option><option value="INACTIVE">Tạm dừng</option></select></label>
        <div class="feature-form-actions"><button type="button" class="button button-outline" :disabled="saving" @click="editing = false">Hủy</button><button class="button button-primary" :disabled="saving">{{ saving ? 'Đang lưu…' : 'Lưu voucher' }}</button></div>
      </fieldset></form>
    </section>
  </div>
</template>
