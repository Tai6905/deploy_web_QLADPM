# USA-03 — Quản lý khách hàng

## Mục đích và quyền

Chủ shop xem khách hàng và khóa hoặc mở khóa tài khoản. Các API yêu cầu đăng nhập với vai trò `SHOP_OWNER`. Request PATCH cần cookie phiên và header `X-XSRF-TOKEN`. Tài khoản khác không có quyền quản lý. Không trả mật khẩu hay password hash.

## Danh sách khách

`GET /admin/customers?page=0&size=20&q=an`

`page` bắt đầu từ 0, `size` từ 1 đến 100. `q` tìm theo email, tên hoặc số điện thoại. Ví dụ dữ liệu minh họa:

```json
{
  "items": [{
    "userId": 12, "email": "an@example.com", "displayName": "An",
    "phone": "0901234567", "role": "CUSTOMER", "active": true,
    "createdAt": "2026-10-01T09:00:00+07:00"
  }],
  "page": 0, "size": 20, "totalItems": 1, "totalPages": 1
}
```

## Chi tiết và thay đổi trạng thái

`GET /admin/customers/12` trả `customer` (thông tin như trong danh sách), `metrics` (số đơn, số đơn PAID, tổng tiền đơn PAID) và `recentOrders` (tối đa 20 đơn mới nhất). Tài khoản không phải khách hàng cũng trả 404. Tổng chi tiêu dùng trạng thái đơn hiện tại, không phải lịch sử giao dịch ngân hàng.

Ví dụ kết quả:

```json
{
  "customer": {
    "userId": 12, "email": "an@example.com", "displayName": "An",
    "phone": null, "role": "CUSTOMER", "active": true,
    "createdAt": "2026-10-01T09:00:00+07:00"
  },
  "metrics": {"orderCount": 1, "paidOrderCount": 1, "totalSpent": 50000},
  "recentOrders": [{
    "orderId": 42, "status": "PAID", "deliveryStatus": "DELIVERED",
    "totalAmount": 50000, "createdAt": "2026-10-02T10:00:00+07:00"
  }]
}
```

`PATCH /admin/customers/12/status` với body:

```json
{"active":false}
```

Thành công trả `200` và đối tượng khách có `active: false`. Gửi `{"active":true}` để mở khóa. Khi khóa, phiên đăng nhập hiện tại của khách sẽ hết hiệu lực; khách có thể đăng nhập lại sau khi mở khóa.

Ví dụ response khi khóa:

```json
{
  "userId": 12, "email": "an@example.com", "displayName": "An",
  "phone": null, "role": "CUSTOMER", "active": false,
  "createdAt": "2026-10-01T09:00:00+07:00"
}
```

Lỗi thường gặp: `400` dữ liệu sai, `401` chưa đăng nhập, `403` thiếu quyền hoặc CSRF, `404` không có khách. Danh sách và chi tiết sử dụng đường dẫn trong đặc tả API gốc; đường dẫn cập nhật trạng thái là phần bổ sung để tích hợp giao diện.

## Kiểm thử

`AuthHttpIntegrationTest.ownerManagesCustomersAndRevokesBlockedSessions` kiểm tra gọi API HTTP có phiên đăng nhập và CSRF: danh sách tìm theo email, quyền truy cập, khóa/hủy phiên và mở khóa. Test sử dụng dữ liệu H2 riêng, không tác động database của nhóm. Ví dụ ở trên minh họa định dạng; không phải dữ liệu khách thật.

## Sơ đồ

```text
Chủ shop -> API khách hàng -> kiểm tra quyền -> dữ liệu khách
                           -> khóa tài khoản -> kết thúc phiên
```
