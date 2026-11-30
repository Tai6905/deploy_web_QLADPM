# USA-05 — Dashboard và báo cáo

## Mục đích và quyền

API báo cáo dành cho `SHOP_OWNER`, sử dụng phiên đăng nhập. Các ngày đầu vào theo `yyyy-MM-dd`, bao gồm cả ngày đầu và cuối, múi giờ Việt Nam `Asia/Ho_Chi_Minh`. Khoảng tối đa 5 năm. Tiền tệ là số nguyên VND.

## KPI tổng quan

`GET /admin/dashboard?from=2042-02-01&to=2042-02-02`

Ví dụ dữ liệu kiểm thử: hai đơn PAID lần lượt 100.000 và 200.000 đồng, một đơn CANCELLED 50.000 đồng. Kết quả chính:

```json
{
  "from": "2042-02-01", "to": "2042-02-02",
  "revenue": 300000, "orderCount": 3, "paidOrderCount": 2,
  "cancelledOrderCount": 1, "averageOrderValue": 150000,
  "cancellationRatePercent": 33.333333333333336
}
```

## Doanh thu

`GET /admin/analytics/revenue?from=2042-02-01&to=2042-02-02&groupBy=day`

`groupBy` nhận `day`, `week`, `month`, `year`; tuần bắt đầu thứ Hai. Ví dụ:

```json
{
  "from": "2042-02-01", "to": "2042-02-02", "groupBy": "day",
  "items": [
    {"periodStart": "2042-02-01", "revenue": 100000},
    {"periodStart": "2042-02-02", "revenue": 200000}
  ]
}
```

`GET /admin/analytics/revenue/export` nhận cùng tham số và trả CSV, ví dụ:

```text
periodStart,revenueVnd
2042-02-01,100000
2042-02-02,200000
```

`GET /admin/analytics/orders/export?from=2042-02-01&to=2042-02-02` xuất CSV dữ liệu từng đơn, gồm mã đơn, ngày, trạng thái, phương thức thanh toán và tổng tiền. API không xuất thông tin liên hệ khách hàng.

## Sản phẩm bán chạy

`GET /admin/analytics/top-products?from=2042-02-01&to=2042-02-02&limit=10` trả danh sách `productId`, `productName`, `quantity`, `grossAmount`. `limit` từ 1 đến 100. Số tiền sản phẩm là đơn giá snapshot nhân số lượng, trước phân bổ voucher; không cộng nhầm với doanh thu sau giảm giá của đơn.

Ví dụ với 4 cây đàn đã bán:

```json
[{"productId": 7, "productName": "Guitar", "quantity": 4,
  "grossAmount": 300000}]
```

## Quy tắc hiện tại cần nhóm xác nhận

- Chọn đơn theo ngày tạo và trạng thái hiện tại: doanh thu và top sản phẩm dùng đơn `PAID`; đơn `CANCELLED` không tính doanh thu.
- AOV bằng doanh thu chia số đơn PAID, làm tròn đến đồng gần nhất. Tỷ lệ hủy = đơn CANCELLED / tất cả đơn trong khoảng × 100. Nếu mẫu số bằng 0 thì trả 0.
- Đây là báo cáo theo trạng thái hiện tại, không phải sổ doanh thu theo ngày thanh toán hay báo cáo hoàn tiền lịch sử. Thanh toán trong dự án hiện có phần mô phỏng.
- Giữ nguyên API FE hiện dùng `GET /dashboard/summary` và response của nó. Các API `/admin/...` là bổ sung; UI mới cần nhóm FE tích hợp.

## Kiểm thử

`AnalyticsHttpIntegrationTest.analyticsReturnsDeterministicTotalsAndSecuresReports` gọi HTTP với session thật và dữ liệu H2 riêng để so sánh KPI, doanh thu, số lượng bán và CSV; kiểm tra từ chối truy cập và tham số không hợp lệ. `AdminAnalyticsPostgresTest` kiểm tra truy vấn và ranh giới thời gian trên PostgreSQL riêng.

```text
Chủ shop -> API báo cáo -> lọc đơn hàng -> tổng hợp -> JSON hoặc CSV
```
