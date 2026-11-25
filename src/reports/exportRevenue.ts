import { granularityLabels, revenueDefinition, type RevenueReport } from './revenue';

/** Loaded only when exporting Excel, so the workbook library does not delay page entry. */
export async function createRevenueWorkbook(report: RevenueReport) {
  const module = await import('exceljs');
  const ExcelJS = module.default ?? module;
  const workbook = new ExcelJS.Workbook();
  workbook.creator = 'ShopFlow';
  workbook.calcProperties.fullCalcOnLoad = true;
  const sheet = workbook.addWorksheet('Doanh thu', {
    views: [{ state: 'frozen', ySplit: 7, showGridLines: false }],
    pageSetup: { orientation: 'landscape', fitToPage: true, fitToWidth: 1, fitToHeight: 0 },
  });
  sheet.columns = [{ width: 30 }, { width: 19 }, { width: 19 }, { width: 25 }];
  sheet.mergeCells('A1:D1'); sheet.getCell('A1').value = 'ShopFlow — Báo cáo doanh thu';
  sheet.getCell('A1').font = { name: 'Calibri', size: 18, bold: true, color: { argb: 'FF1D6957' } };
  sheet.getRow(1).height = 32;
  sheet.getRow(2).values = ['Từ ngày', report.from, 'Đến ngày', report.to];
  sheet.getRow(3).values = ['Mốc thời gian', granularityLabels[report.granularity]];
  sheet.mergeCells('B3:D3');
  sheet.mergeCells('A4:D4'); sheet.getCell('A4').value = revenueDefinition;
  sheet.mergeCells('A5:D5'); sheet.getCell('A5').value = 'Kỳ đầu và kỳ cuối chỉ bao gồm các ngày trong phạm vi báo cáo.';
  for (const row of [4, 5]) { sheet.getRow(row).height = 30; sheet.getCell(`A${row}`).alignment = { wrapText: true, vertical: 'middle' }; }
  const header = sheet.getRow(7);
  header.values = ['Kỳ báo cáo', 'Từ ngày', 'Đến ngày', 'Doanh thu (VND)'];
  header.height = 25;
  header.eachCell(cell => {
    cell.font = { bold: true, color: { argb: 'FFFFFFFF' } };
    cell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF1D6957' } };
    cell.alignment = { vertical: 'middle' };
  });
  report.periods.forEach((period, index) => {
    const row = sheet.getRow(index + 8);
    row.values = [period.label, period.startDate, period.endDate, period.revenue];
    row.height = 22;
    if (index % 2 === 0) row.eachCell(cell => { cell.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FFF0F6F2' } }; });
  });
  sheet.getColumn(4).numFmt = '#,##0" ₫"';
  const lastDataRow = 7 + report.periods.length, total = sheet.getRow(lastDataRow + 1);
  total.getCell(1).value = 'Tổng cộng';
  total.getCell(4).value = report.periods.length ? { formula: `SUM(D8:D${lastDataRow})`, result: report.total } : 0;
  total.font = { bold: true, color: { argb: 'FF1D6957' } };
  total.height = 27;
  total.eachCell(cell => { cell.border = { top: { style: 'thin', color: { argb: 'FFB9CEC1' } } }; });
  sheet.autoFilter = { from: { row: 7, column: 1 }, to: { row: Math.max(7, lastDataRow), column: 4 } };
  sheet.pageSetup.printTitlesRow = '1:7';
  return workbook;
}
export function downloadReport(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob), link = document.createElement('a');
  try {
    link.href = url; link.download = filename; link.hidden = true;
    document.body.appendChild(link); link.click();
  } finally {
    link.remove();
    // Keep the URL alive until the browser has started reading the download.
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}
