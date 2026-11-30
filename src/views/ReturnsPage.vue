<script setup lang="ts">
import { ref } from 'vue';
import { Check, PackageCheck, RotateCcw, Search, X } from 'lucide-vue-next';
import type { ReturnRequest } from '../data';
import PaginationBar from '../components/PaginationBar.vue';
const props = defineProps<{
  returns: ReturnRequest[]; filteredReturns: ReturnRequest[];
  returnPage: { page: number; size: number; total: number; totalPages: number };
  search: string; statusFilter: string; busy: boolean; canApprove: boolean; canRestock: boolean;
  statusClass: (status: string) => string;
}>();
const emit = defineEmits<{
  'update:search': [value: string]; 'update:status-filter': [value: string]; notify: [message: string];
  'set-status': [request: ReturnRequest, status: ReturnRequest['status'], restockable?: boolean];
  'change-page': [page: number]; 'change-size': [size: number];
}>();
const expanded = ref<string | null>(null);
const decision = ref<{ request: ReturnRequest; status: ReturnRequest['status'] } | null>(null);
const restockable = ref(true);
function confirm() {
  if (!decision.value || props.busy) return;
  emit('set-status', decision.value.request, decision.value.status, decision.value.status === 'Đã chấp nhận' ? restockable.value : undefined);
  decision.value = null;
}
const date = (value?: string) => value ? new Date(value).toLocaleString('vi-VN') : 'Chưa có dữ liệu';
</script>
<template>
  <div class="workspace-feature">
    <div class="feature-metrics"><article><RotateCcw :size="20" /><span>Tổng yêu cầu<strong>{{ returns.length }}</strong></span></article><article><span>Chờ xử lý<strong>{{ returns.filter(item => item.status === 'Chờ xử lý').length }}</strong></span></article><article><span>Chờ nhập lại kho<strong>{{ returns.filter(item => item.status === 'Đã chấp nhận' && item.restockable !== false).length }}</strong></span></article></div>
    <section class="panel data-panel returns-panel">
      <div class="table-toolbar"><div class="toolbar-tabs"><button :class="{ selected: statusFilter === 'all' }" @click="emit('update:status-filter', 'all')">Tất cả yêu cầu <span>{{ returns.length }}</span></button><button :class="{ selected: statusFilter === 'Chờ xử lý' }" @click="emit('update:status-filter', 'Chờ xử lý')">Chờ xử lý <span>{{ returns.filter(item => item.status === 'Chờ xử lý').length }}</span></button></div>
        <div class="feature-filters"><label class="table-search"><Search :size="16" /><input :value="search" type="search" aria-label="Tìm yêu cầu đổi trả" placeholder="Mã yêu cầu, đơn, lý do, sản phẩm" @input="emit('update:search', ($event.target as HTMLInputElement).value)" /></label><select :value="statusFilter" aria-label="Lọc trạng thái đổi trả" @change="emit('update:status-filter', ($event.target as HTMLSelectElement).value)"><option value="all">Tất cả trạng thái</option><option v-for="status in ['Chờ xử lý', 'Đã chấp nhận', 'Đang gửi trả', 'Đã hoàn tất', 'Đã nhập kho', 'Đã từ chối']" :key="status">{{ status }}</option></select></div>
      </div>
      <div class="table-scroll"><table><thead><tr><th>YÊU CẦU / ĐƠN</th><th>LÝ DO</th><th>TRẠNG THÁI</th><th>THAO TÁC</th></tr></thead><tbody><template v-for="request in filteredReturns" :key="request.id">
        <tr><td><button class="text-link" :aria-expanded="expanded === request.id" @click="expanded = expanded === request.id ? null : request.id">{{ request.id }}</button><small class="account-subtext">{{ request.order }}</small></td><td class="return-reason">{{ request.reason }}</td><td><span class="status-badge" :class="`status-${statusClass(request.status)}`">{{ request.status }}</span><small v-if="request.status === 'Đã chấp nhận'" class="account-subtext">{{ request.restockable === false ? 'Không nhập lại kho' : 'Chờ kiểm tra và nhập lại kho' }}</small></td><td><div class="return-actions">
          <template v-if="request.status === 'Chờ xử lý' && canApprove"><button class="button button-small button-primary" :disabled="busy" @click="restockable = true; decision = { request, status: 'Đã chấp nhận' }"><Check :size="14" />Chấp nhận</button><button class="button button-small button-outline" :disabled="busy" @click="decision = { request, status: 'Đã từ chối' }"><X :size="14" />Từ chối</button></template>
          <button v-else-if="['Đã chấp nhận', 'Đang gửi trả', 'Đã hoàn tất'].includes(request.status) && request.restockable !== false && canRestock" class="button button-small button-outline" :disabled="busy" @click="decision = { request, status: 'Đã nhập kho' }"><PackageCheck :size="14" />Nhập lại kho</button><span v-else class="muted-cell">{{ request.status === 'Chờ xử lý' ? 'Chờ chủ shop duyệt' : 'Đã ghi nhận' }}</span>
        </div></td></tr>
        <tr v-if="expanded === request.id"><td colspan="4" class="return-details"><h3>Chi tiết {{ request.id }}</h3><p>Ngày gửi: {{ date(request.createdAt) }} · Cập nhật: {{ date(request.updatedAt) }}</p><ul v-if="request.items?.length"><li v-for="item in request.items" :key="item.orderItemId">{{ item.productName }} · <strong>{{ item.quantity }} sản phẩm</strong></li></ul><p v-else>Yêu cầu cũ chưa có chi tiết từng sản phẩm.</p></td></tr>
      </template><tr v-if="!filteredReturns.length"><td colspan="4" class="empty-cell">Không có yêu cầu phù hợp. Thử đổi bộ lọc hoặc từ khóa.</td></tr></tbody></table></div>
      <div class="table-footer"><span>{{ returnPage.total }} yêu cầu phù hợp</span><PaginationBar :page="returnPage.page" :page-size="returnPage.size" :total="returnPage.total" :total-pages="returnPage.totalPages" @change-page="emit('change-page', $event)" @change-size="emit('change-size', $event)" /></div>
    </section>
    <section v-if="decision" class="panel feature-panel return-decision" aria-labelledby="return-decision-heading" role="region"><h2 id="return-decision-heading">{{ decision.status }} · {{ decision.request.id }}</h2><p>{{ decision.request.reason }}</p><label v-if="decision.status === 'Đã chấp nhận'" class="account-checkbox"><input v-model="restockable" type="checkbox" />Hàng đủ điều kiện nhập lại kho sau khi tiếp nhận</label><p v-if="decision.status === 'Đã nhập kho'">Xác nhận đã kiểm tra hàng nhận lại. Số lượng của yêu cầu sẽ được cộng vào tồn kho.</p><p v-if="decision.status === 'Đã từ chối'">Yêu cầu sẽ được đóng và không làm thay đổi tồn kho.</p><div class="account-actions"><button class="button button-primary" :disabled="busy" @click="confirm">Xác nhận {{ decision.status.toLowerCase() }}</button><button class="button button-outline" :disabled="busy" @click="decision = null">Hủy thao tác</button></div></section>
    <details class="panel feature-panel"><summary>Quy trình đổi trả</summary><ol><li>Khách gửi yêu cầu từ đơn đã thanh toán và giao thành công, chọn từng sản phẩm và số lượng.</li><li>Chủ shop duyệt hoặc từ chối, đồng thời xác định hàng có thể nhập lại kho.</li><li>Kho kiểm tra hàng nhận lại và xác nhận nhập kho. Mỗi yêu cầu chỉ được nhập kho một lần.</li></ol><p>Yêu cầu được duyệt chưa đồng nghĩa đã hoàn tiền. Liên hệ cửa hàng qua chat để thống nhất xử lý.</p></details>
  </div>
</template>
