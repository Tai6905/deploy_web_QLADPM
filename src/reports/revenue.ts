export type RevenueRange = '7d' | '30d' | '90d' | '1y' | '5y';
export type RevenueGranularity = 'day' | 'week' | 'month' | 'year';
export type RevenueDay = { date: string; revenue: number };
export type RevenuePeriod = { key: string; label: string; startDate: string; endDate: string; revenue: number };
export type RevenueReport = {
  granularity: RevenueGranularity; from: string; to: string; total: number; periods: RevenuePeriod[];
};
export const granularityLabels: Record<RevenueGranularity, string> = { day: 'Ngày', week: 'Tuần', month: 'Tháng', year: 'Năm' };
export const rangeLabels: Record<RevenueRange, string> = { '7d': '7 ngày gần nhất', '30d': '30 ngày gần nhất', '90d': '90 ngày gần nhất', '1y': '12 tháng gần nhất', '5y': '5 năm gần nhất' };
export const recommendedRanges: Record<RevenueGranularity, RevenueRange> = { day: '30d', week: '90d', month: '1y', year: '5y' };
export const revenueDefinition = 'Doanh thu đơn đã thanh toán, theo ngày đặt hàng (giờ Việt Nam).';
export function displayReportDate(iso: string) { return iso.split('-').reverse().join('/'); }
const isoDate = (date: Date) => date.toISOString().slice(0, 10);
function parseDate(value: string) {
  const date = new Date(`${value}T00:00:00Z`);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value) || !Number.isFinite(date.getTime()) || isoDate(date) !== value) throw new Error('Ngày báo cáo không hợp lệ.');
  return date;
}
function addAmount(left: number, right: number) {
  const result = left + right;
  if (!Number.isSafeInteger(result)) throw new Error('Doanh thu vượt giới hạn số nguyên an toàn.');
  return result;
}
function periodKey(date: Date, granularity: RevenueGranularity) {
  if (granularity === 'year') return isoDate(date).slice(0, 4);
  if (granularity === 'month') return isoDate(date).slice(0, 7);
  if (granularity === 'week') {
    const monday = new Date(date);
    monday.setUTCDate(monday.getUTCDate() - (monday.getUTCDay() + 6) % 7);
    return isoDate(monday);
  }
  return isoDate(date);
}
function periodLabel(key: string, granularity: RevenueGranularity) {
  if (granularity === 'year') return key;
  if (granularity === 'month') return key.split('-').reverse().join('/');
  return (granularity === 'week' ? 'Tuần ' : '') + displayReportDate(key);
}
/** Groups local-calendar dates from the API without converting them to the browser timezone. */
export function buildRevenueReport(days: readonly RevenueDay[], granularity: RevenueGranularity): RevenueReport {
  if (!Object.hasOwn(granularityLabels, granularity)) throw new Error('Mốc thời gian không hợp lệ.');
  const amounts = new Map<string, number>();
  for (const day of days) {
    parseDate(day.date);
    if (!Number.isSafeInteger(day.revenue) || day.revenue < 0) throw new Error('Doanh thu phải là số nguyên VND không âm.');
    amounts.set(day.date, addAmount(amounts.get(day.date) ?? 0, day.revenue));
  }
  const dates = [...amounts.keys()].sort();
  if (!dates.length) return { granularity, from: '', to: '', total: 0, periods: [] };
  const first = dates[0]!, last = dates.at(-1)!;
  if ((parseDate(last).getTime() - parseDate(first).getTime()) / 86400000 > 5 * 366) throw new Error('Khoảng báo cáo tối đa 5 năm.');
  const periods: RevenuePeriod[] = [];
  let total = 0;
  for (const cursor = parseDate(first); isoDate(cursor) <= last; cursor.setUTCDate(cursor.getUTCDate() + 1)) {
    const date = isoDate(cursor), key = periodKey(cursor, granularity), revenue = amounts.get(date) ?? 0;
    let period = periods.at(-1);
    if (!period || period.key !== key) {
      period = { key, label: periodLabel(key, granularity), startDate: date, endDate: date, revenue: 0 };
      periods.push(period);
    }
    period.endDate = date; period.revenue = addAmount(period.revenue, revenue); total = addAmount(total, revenue);
  }
  return { granularity, from: first, to: last, total, periods };
}
function csvCell(value: string | number) {
  if (typeof value === 'number') return String(value);
  // Keep text as text when a CSV is opened in Excel, including future dynamic labels.
  const safe = /^[\s]*[=+@-]/.test(value) ? "'" + value : value;
  return '"' + safe.replaceAll('"', '""') + '"';
}
export function revenueCsv(report: RevenueReport) {
  const rows: Array<Array<string | number>> = [
    ['ShopFlow — Báo cáo doanh thu'], ['Từ ngày', report.from, 'Đến ngày', report.to],
    ['Mốc thời gian', granularityLabels[report.granularity]], ['Cơ sở tính', revenueDefinition],
    ['Ghi chú', 'Kỳ đầu và kỳ cuối chỉ bao gồm các ngày trong phạm vi báo cáo.'], [],
    ['Kỳ báo cáo', 'Từ ngày', 'Đến ngày', 'Doanh thu (VND)'],
    ...report.periods.map(period => [period.label, period.startDate, period.endDate, period.revenue]),
    ['Tổng cộng', '', '', report.total],
  ];
  return '\uFEFF' + rows.map(row => row.map(csvCell).join(',')).join('\r\n') + '\r\n';
}
export function revenueFilename(report: RevenueReport, extension: 'csv' | 'xlsx') {
  return `bao-cao-doanh-thu_${report.granularity}_${report.from}_${report.to}.${extension}`;
}
