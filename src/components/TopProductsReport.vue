<script setup lang="ts">
import { onMounted, ref } from 'vue';
import { apiRequest } from '../api/httpClient';
import { money } from '../data';

type Product = { productId: number; productName: string; quantity: number; grossAmount: number };
const today = new Date();
const start = new Date(today); start.setDate(start.getDate() - 29);
const localDate = (date: Date) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
const from = ref(localDate(start)), to = ref(localDate(today));
const products = ref<Product[]>([]), loading = ref(false), error = ref('');
let requestId = 0;
async function load() {
  if (!from.value || !to.value || from.value > to.value) { error.value = 'Chọn khoảng ngày hợp lệ.'; return; }
  const id = ++requestId; loading.value = true; error.value = '';
  try {
    const query = new URLSearchParams({ from: from.value, to: to.value, limit: '10' });
    const result = await apiRequest<Product[]>(`/admin/analytics/top-products?${query}`);
    if (id === requestId) products.value = result;
  } catch (cause) { if (id === requestId) { products.value = []; error.value = cause instanceof Error ? cause.message : 'Không tải được báo cáo.'; } }
  finally { if (id === requestId) loading.value = false; }
}
onMounted(() => void load());
</script>
<template>
  <section class="panel" style="padding:1.25rem; margin-top:1rem">
    <h2>Sản phẩm bán chạy</h2>
    <p>Thống kê theo số lượng trong các đơn đã thanh toán.</p>
    <form @submit.prevent="load" style="display:flex; gap:.75rem; flex-wrap:wrap; align-items:end">
      <label>Từ ngày <input v-model="from" type="date" required /></label>
      <label>Đến ngày <input v-model="to" type="date" required /></label>
      <button class="button button-outline" :disabled="loading">{{ loading ? 'Đang tải…' : 'Xem báo cáo' }}</button>
    </form>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="!loading && !products.length">Không có sản phẩm trong khoảng ngày này.</p>
    <table v-else-if="products.length" style="width:100%; margin-top:1rem; text-align:left">
      <thead><tr><th>Sản phẩm</th><th>Đã bán</th><th>Giá trị trước giảm giá</th></tr></thead>
      <tbody><tr v-for="product in products" :key="product.productId"><td>{{ product.productName }}</td><td>{{ product.quantity }}</td><td>{{ money(product.grossAmount) }}</td></tr></tbody>
    </table>
  </section>
</template>
