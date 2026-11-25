import { test } from 'node:test';
import assert from 'node:assert/strict';
import * as vue from 'vue';
import ExcelJS from 'exceljs';
import { loadSource } from './load-source.mjs';
const revenue = loadSource('src/reports/revenue.ts');
const exporter = loadSource('src/reports/exportRevenue.ts', { imports: { './revenue': revenue } });
const { buildRevenueReport, revenueCsv, revenueFilename } = revenue;

test('weekly aggregation uses Monday across year boundaries and clamps partial periods', () => {
  const report = buildRevenueReport([{ date: '2025-12-31', revenue: 10 }, { date: '2026-01-04', revenue: 20 }, { date: '2026-01-05', revenue: 30 }], 'week');
  assert.equal(report.total, 60);
  assert.deepEqual(report.periods.map(period => [period.key, period.startDate, period.endDate, period.revenue]), [
    ['2025-12-29', '2025-12-31', '2026-01-04', 30], ['2026-01-05', '2026-01-05', '2026-01-05', 30],
  ]);
});
test('daily/monthly reports fill gaps, include leap day and preserve the same total', () => {
  const days = [{ date: '2024-03-01', revenue: 20 }, { date: '2024-01-31', revenue: 10 }];
  const daily = buildRevenueReport(days, 'day'), monthly = buildRevenueReport(days, 'month');
  assert.equal(daily.periods.length, 31);
  assert.equal(daily.periods.find(period => period.key === '2024-02-29').revenue, 0);
  assert.deepEqual(monthly.periods.map(period => period.revenue), [10, 0, 20]);
  assert.equal(monthly.total, daily.total);
});
test('yearly reporting retains zero years and groups actual calendar years', () => {
  const report = buildRevenueReport([{ date: '2022-12-31', revenue: 10 }, { date: '2026-01-01', revenue: 50 }], 'year');
  assert.deepEqual(report.periods.map(period => [period.key, period.revenue]), [['2022', 10], ['2023', 0], ['2024', 0], ['2025', 0], ['2026', 50]]);
  assert.equal(report.periods[0].startDate, '2022-12-31'); assert.equal(report.to, '2026-01-01');
});
test('all granularities reconcile unsorted and duplicate daily data', () => {
  const days = [{ date: '2026-01-02', revenue: 5 }, { date: '2025-12-31', revenue: 7 }, { date: '2026-01-02', revenue: 3 }];
  for (const granularity of ['day', 'week', 'month', 'year']) assert.equal(buildRevenueReport(days, granularity).total, 15);
});
test('reporting rejects bad calendar dates, unsafe money and unbounded input', () => {
  for (const input of [{ date: '2026-02-30', revenue: 1 }, { date: '2026-01-01', revenue: -1 }, { date: '2026-01-01', revenue: 1.5 }]) assert.throws(() => buildRevenueReport([input], 'day'));
  assert.throws(() => buildRevenueReport([{ date: '2000-01-01', revenue: 1 }, { date: '2026-01-01', revenue: 1 }], 'day'));
  assert.throws(() => buildRevenueReport([{ date: '2026-01-01', revenue: Number.MAX_SAFE_INTEGER }, { date: '2026-01-01', revenue: 1 }], 'day'));
  assert.throws(() => buildRevenueReport([], 'unknown'));
  assert.equal(buildRevenueReport([], 'day').periods.length, 0);
});
test('CSV contains UTF-8 BOM, CRLF, actual range, numeric amounts and quoted safe labels', () => {
  const report = buildRevenueReport([{ date: '2026-01-01', revenue: 1200000 }], 'month');
  report.periods[0].label = '=HYPERLINK("example","text")';
  const csv = revenueCsv(report);
  assert.equal(csv.charCodeAt(0), 0xFEFF); assert.ok(csv.includes('\r\n'));
  assert.ok(csv.includes('Doanh thu (VND)')); assert.ok(csv.includes('"2026-01-01"'));
  assert.ok(csv.includes('1200000\r\n')); assert.ok(csv.includes('"\'=HYPERLINK(""example"",""text"")"'));
  assert.equal(revenueFilename(report, 'xlsx'), 'bao-cao-doanh-thu_month_2026-01-01_2026-01-01.xlsx');
});
test('real XLSX round-trip preserves numeric VND, metadata and a cached SUM total', async () => {
  const report = buildRevenueReport([{ date: '2026-01-01', revenue: 1200000 }, { date: '2026-02-01', revenue: 2300000 }], 'month');
  const workbook = await exporter.createRevenueWorkbook(report);
  const bytes = await workbook.xlsx.writeBuffer();
  assert.equal(new Uint8Array(bytes)[0], 0x50); assert.equal(new Uint8Array(bytes)[1], 0x4B);
  const reopened = new ExcelJS.Workbook(); await reopened.xlsx.load(bytes);
  const sheet = reopened.getWorksheet('Doanh thu');
  assert.equal(sheet.getCell('B2').value, '2026-01-01'); assert.equal(sheet.getCell('D2').value, '2026-02-01');
  assert.equal(sheet.getCell('B3').value, 'Tháng');
  assert.equal(sheet.getCell('D8').value, 1200000); assert.equal(sheet.getCell('D9').value, 2300000);
  assert.equal(sheet.getCell('D10').value.formula, 'SUM(D8:D9)'); assert.equal(sheet.getCell('D10').value.result, 3500000);
  assert.ok(sheet.getCell('D8').numFmt.includes('₫')); assert.equal(sheet.views[0].ySplit, 7);
});

function chartView(overrides = {}, exportApi = {}) {
  const destroyed = [], configs = [], events = [], cleanup = [];
  class ChartMock {
    static register() {}
    constructor(_canvas, config) { configs.push(config); }
    destroy() { destroyed.push(true); }
  }
  const props = vue.reactive({ days: [{ date: '2026-01-01', revenue: 10 }], range: '7d', loadedRange: '7d', loading: false, ...overrides });
  const result = loadSource('src/components/RevenueChart.vue', { vueSetup: true, imports: {
    vue: { ...vue, watch() {}, onMounted() {}, onUnmounted: fn => cleanup.push(fn) },
    'lucide-vue-next': {}, '../data': { money: String }, '../reports/revenue': revenue,
    '../reports/exportRevenue': { createRevenueWorkbook: exporter.createRevenueWorkbook, downloadReport() {}, ...exportApi },
    'chart.js': { Chart: ChartMock },
  } });
  const app = result.default.setup(props, { expose() {}, emit: (...args) => events.push(args) });
  return { app, props, destroyed, configs, events, cleanup };
}
test('chart builds from report buckets and destroys its canvas instance on loading/unmount', async () => {
  const { app, props, destroyed, configs, cleanup } = chartView();
  app.canvas.value = {}; await app.renderChart();
  assert.equal(configs[0].type, 'line'); assert.deepEqual(configs[0].data.datasets[0].data, [10]);
  props.loading = true; await app.renderChart(); assert.equal(destroyed.length, 1);
  props.loading = false; await app.renderChart(); cleanup[0](); assert.equal(destroyed.length, 2);
});
test('grouping controls request a useful API window and stale/empty reports cannot be exported', async () => {
  let downloads = 0;
  const { app, props, events } = chartView({}, { downloadReport: () => downloads++ });
  app.changeGranularity({ target: { value: 'year' } }); assert.deepEqual(events[0], ['update:range', '5y']);
  props.range = '5y'; await app.exportReport('csv'); assert.equal(downloads, 0);
  props.loadedRange = '5y'; props.days = []; await app.exportReport('csv'); assert.equal(downloads, 0);
});
test('CSV trigger downloads the same grouped report represented by the chart', async () => {
  let downloaded;
  const { app } = chartView({}, { downloadReport: (blob, filename) => { downloaded = { blob, filename }; } });
  app.granularity.value = 'year'; await app.exportReport('csv');
  assert.ok(downloaded.filename.startsWith('bao-cao-doanh-thu_year_'));
  assert.ok((await downloaded.blob.text()).includes('"2026","2026-01-01","2026-01-01",10'));
});
test('Excel trigger prevents double submissions and releases its busy state after failure', async () => {
  let reject, calls = 0;
  const { app } = chartView({}, { createRevenueWorkbook: () => { calls++; return new Promise((_resolve, fail) => { reject = fail; }); } });
  const exporting = app.exportReport('xlsx'); await app.exportReport('xlsx'); assert.equal(calls, 1);
  reject(new Error('Export failed')); await exporting;
  assert.equal(app.exporting.value, null); assert.equal(app.exportError.value, 'Export failed');
});
