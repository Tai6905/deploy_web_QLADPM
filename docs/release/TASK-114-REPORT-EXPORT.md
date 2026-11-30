# Task 114 — Thống kê và xuất dữ liệu

Các API chỉ dành cho chủ shop, ngày theo múi giờ Việt Nam; khoảng lọc bao gồm ngày đầu và cuối.

## Thống kê

`GET /admin/dashboard?from=2042-02-01&to=2042-02-02` trả tổng đơn, đơn đã trả, đơn hủy, doanh thu, AOV và tỷ lệ hủy. Ví dụ hai đơn PAID trị giá 100.000 và 200.000, một đơn CANCELLED trị giá 50.000 cho kết quả:

```json
{"revenue":300000,"orderCount":3,"paidOrderCount":2,
 "cancelledOrderCount":1,"averageOrderValue":150000,
 "cancellationRatePercent":33.333333333333336}
```

`GET /admin/analytics/top-products?from=2042-02-01&to=2042-02-02&limit=10` trả số lượng và tiền hàng theo sản phẩm. Doanh thu theo thời gian ở `/admin/analytics/revenue` hỗ trợ `groupBy=day|week|month|year`.

## Xuất file

`GET /admin/analytics/orders/export?from=2042-02-01&to=2042-02-02` trả `text/csv` UTF-8, một dòng mỗi đơn, kể cả đơn chưa trả/hủy:

```text
orderId,orderRef,createdAt,status,deliveryStatus,paymentMethod,totalVnd
1,"123e4567-e89b-12d3-a456-426614174000","2042-02-01T10:00+07:00","PAID","NONE","CARD",100000
```

File không chứa thông tin liên hệ khách hàng. API `/admin/analytics/revenue/export` vẫn xuất doanh thu tổng hợp như cũ. Tên cột của file từng đơn là đề xuất để nhóm duyệt; chưa có mẫu báo cáo chính thức.

## Cách tính và kiểm thử

Doanh thu và sản phẩm bán chạy lấy các đơn hiện có trạng thái PAID, lọc theo ngày tạo đơn; AOV = doanh thu / số đơn PAID, làm tròn đến đồng. Tỷ lệ hủy = số đơn CANCELLED / tổng số đơn trong khoảng. Các quy tắc này cần nhóm xác nhận trước nghiệm thu báo cáo tài chính.

Kiểm thử HTTP dùng ba đơn giả để đối chiếu KPI, CSV tổng hợp và CSV từng đơn, trạng thái không hợp lệ và quyền truy cập. Kiểm thử PostgreSQL sử dụng database riêng.

## Minh chứng giao diện

Ngày 30/11/2026, tài khoản chủ shop mở trang tổng quan và xem danh sách sản phẩm bán chạy từ dữ liệu đơn hàng thử. Khách hàng không được phép gọi các API báo cáo quản trị.

![Bảng sản phẩm bán chạy theo khoảng ngày](evidence/task-114.png)
