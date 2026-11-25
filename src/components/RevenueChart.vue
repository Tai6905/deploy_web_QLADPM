<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import { Download } from 'lucide-vue-next';
import type { Chart } from 'chart.js';
import { money } from '../data';
import {
  buildRevenueReport, displayReportDate, granularityLabels, rangeLabels, recommendedRanges,
  revenueCsv, revenueDefinition, revenueFilename,
  type RevenueDay, type RevenueGranularity, type RevenueRange,
} from '../reports/revenue';
import { createRevenueWorkbook, downloadReport } from '../reports/exportRevenue';
const props = defineProps<{ days: RevenueDay[]; range: RevenueRange; loadedRange?: RevenueRange; loading: boolean }>();
const emit = defineEmits<{ 'update:range': [value: RevenueRange]; retry: [] }>();
const granularity = ref<RevenueGranularity>('day');
const canvas = ref<HTMLCanvasElement | null>(null);
const exporting = ref<'csv' | 'xlsx' | null>(null), exportError = ref(''), exportSuccess = ref(''), chartError = ref('');
const reportState = computed(() => {
  try { return { report: buildRevenueReport(props.days, granularity.value), error: '' }; }
  catch (cause) { return { report: null, error: cause instanceof Error ? cause.message : 'Số liệu báo cáo không hợp lệ.' }; }
});
const report = computed(() => reportState.value.report);
const ready = computed(() => !props.loading && props.loadedRange === props.range && !!report.value?.periods.length);
let chart: Chart<'line', number[], string> | null = null;
let generation = 0, disposed = false;
let chartLibrary: Promise<typeof import('chart.js')> | undefined;
function changeGranularity(event: Event) {
  if (exporting.value || props.loading) return;
  const value = (event.target as HTMLSelectElement).value as RevenueGranularity;
  if (!Object.hasOwn(granularityLabels, value)) return;
  granularity.value = value;
  emit('update:range', recommendedRanges[value]);
}
async function renderChart() {
  const request = ++generation;
  chartError.value = '';
  if (!ready.value || !canvas.value) { chart?.destroy(); chart = null; return; }
  try {
    chartLibrary ??= import('chart.js').catch(cause => { chartLibrary = undefined; throw cause; });
    const library = await chartLibrary;
    await nextTick();
    if (disposed || request !== generation || !ready.value || !canvas.value || !report.value) return;
    library.Chart.register(library.LineController, library.LineElement, library.PointElement, library.CategoryScale, library.LinearScale, library.Tooltip, library.Filler);
    chart?.destroy(); chart = null;
    const periods = report.value.periods;
    chart = new library.Chart(canvas.value, {
      type: 'line',
      data: { labels: periods.map(period => period.label), datasets: [{
        label: 'Doanh thu', data: periods.map(period => period.revenue),
        borderColor: '#1d6957', backgroundColor: 'rgba(29,105,87,0.09)',
        fill: true, tension: 0, borderWidth: 2, pointRadius: periods.length > 90 ? 0 : 3, pointHoverRadius: 5,
      }] },
      options: {
        responsive: true, maintainAspectRatio: false, animation: false,
        interaction: { mode: 'index', intersect: false },
        plugins: { tooltip: { callbacks: {
          title: contexts => { const period = periods[contexts[0]?.dataIndex ?? 0]; return period ? `${period.label} · ${displayReportDate(period.startDate)}–${displayReportDate(period.endDate)}` : ''; },
          label: context => `Doanh thu: ${money(context.parsed.y ?? 0)}`,
        } } },
        scales: {
          x: { grid: { display: false }, ticks: { maxTicksLimit: 8, maxRotation: 45 } },
          y: { beginAtZero: true, title: { display: true, text: 'Doanh thu (VND)' }, ticks: { callback: value => new Intl.NumberFormat('vi-VN', { notation: 'compact', maximumFractionDigits: 1 }).format(Number(value)) } },
        },
      },
    });
  } catch (cause) {
    if (!disposed && request === generation) chartError.value = cause instanceof Error ? cause.message : 'Không vẽ được biểu đồ.';
  }
}
async function exportReport(format: 'csv' | 'xlsx') {
  if (!ready.value || !report.value || exporting.value) return;
  const snapshot = report.value;
  exporting.value = format; exportError.value = ''; exportSuccess.value = '';
  try {
    let blob: Blob;
    if (format === 'csv') blob = new Blob([revenueCsv(snapshot)], { type: 'text/csv;charset=utf-8' });
    else {
      const workbook = await createRevenueWorkbook(snapshot);
      const bytes = await workbook.xlsx.writeBuffer();
      blob = new Blob([new Uint8Array(bytes)], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
    }
    if (disposed) return;
    downloadReport(blob, revenueFilename(snapshot, format));
    exportSuccess.value = `Đã tạo báo cáo ${format === 'xlsx' ? 'Excel' : 'CSV'} gồm ${snapshot.periods.length} kỳ.`;
  } catch (cause) { if (!disposed) exportError.value = cause instanceof Error ? cause.message : 'Không xuất được báo cáo. Vui lòng thử lại.'; }
  finally { exporting.value = null; }
}
watch([report, ready, canvas], () => { void renderChart(); }, { flush: 'post' });
watch([() => props.range, granularity], () => { exportSuccess.value = ''; exportError.value = ''; });
onMounted(() => { void renderChart(); });
onUnmounted(() => { disposed = true; ++generation; chart?.destroy(); chart = null; });
</script>
<template>
  <div class="revenue-widget" :aria-busy="loading">
    <div class="revenue-controls">
      <label>Mốc thời gian<select :value="granularity" :disabled="loading || !!exporting" @change="changeGranularity"><option v-for="(label, value) in granularityLabels" :key="value" :value="value">{{ label }}</option></select></label>
      <label>Khoảng báo cáo<select :value="range" :disabled="loading || !!exporting" @change="emit('update:range', ($event.target as HTMLSelectElement).value as RevenueRange)"><option v-for="(label, value) in rangeLabels" :key="value" :value="value">{{ label }}</option></select></label>
      <div class="revenue-export-actions"><button type="button" class="button button-outline" :disabled="!ready || !!exporting" @click="exportReport('xlsx')"><Download :size="16" />{{ exporting === 'xlsx' ? 'Đang tạo Excel…' : 'Xuất Excel' }}</button><button type="button" class="button button-outline" :disabled="!ready || !!exporting" @click="exportReport('csv')"><Download :size="16" />{{ exporting === 'csv' ? 'Đang tạo CSV…' : 'Xuất CSV' }}</button></div>
    </div>
    <p class="revenue-definition">{{ revenueDefinition }}</p>
    <p v-if="loading" role="status">Đang cập nhật doanh thu…</p>
    <p v-else-if="reportState.error" class="form-error" role="alert">{{ reportState.error }}</p>
    <p v-else-if="!ready" class="feature-empty">Chưa có dữ liệu cho khoảng báo cáo đã chọn. <button type="button" class="text-link" @click="emit('retry')">Thử tải lại</button></p>
    <p v-if="chartError && ready" class="form-error" role="alert">Không vẽ được biểu đồ. Bạn vẫn có thể xem bảng và xuất số liệu. <button type="button" class="text-link" @click="renderChart">Thử lại biểu đồ</button></p>
    <div v-show="ready && !chartError" class="revenue-canvas"><canvas ref="canvas" role="img" :aria-label="`Biểu đồ doanh thu theo ${granularityLabels[granularity].toLowerCase()}`">Số liệu đầy đủ được cung cấp trong bảng bên dưới.</canvas></div>
    <template v-if="ready && report">
      <p class="revenue-period-summary"><strong>{{ money(report.total) }}</strong><span>{{ displayReportDate(report.from) }} – {{ displayReportDate(report.to) }} · {{ report.periods.length }} kỳ</span></p>
      <p v-if="report.total === 0" class="muted-cell">Chưa có doanh thu đã thanh toán trong khoảng thời gian này.</p>
      <p class="revenue-definition">Tuần bắt đầu từ thứ Hai. Kỳ đầu và kỳ cuối chỉ tính các ngày trong phạm vi báo cáo; kỳ hiện tại tính đến thời điểm tải dữ liệu.</p>
      <details class="revenue-data"><summary>Xem bảng số liệu báo cáo</summary><div class="table-scroll"><table><thead><tr><th>KỲ BÁO CÁO</th><th>TỪ NGÀY</th><th>ĐẾN NGÀY</th><th>DOANH THU</th></tr></thead><tbody><tr v-for="period in report.periods" :key="period.key"><td>{{ period.label }}</td><td>{{ displayReportDate(period.startDate) }}</td><td>{{ displayReportDate(period.endDate) }}</td><td>{{ money(period.revenue) }}</td></tr></tbody><tfoot><tr><th colspan="3">Tổng cộng</th><td>{{ money(report.total) }}</td></tr></tfoot></table></div></details>
    </template>
    <p v-if="exportError" class="form-error" role="alert">{{ exportError }}</p><p v-if="exportSuccess" class="form-success" role="status">{{ exportSuccess }}</p>
  </div>
</template>
