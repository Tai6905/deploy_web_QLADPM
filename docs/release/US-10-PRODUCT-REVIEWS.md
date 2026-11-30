# US-10 — Đánh giá sản phẩm

## Mục đích

Khách hàng đánh giá nhạc cụ sau khi đã mua và nhận hàng. Mỗi dòng sản phẩm trong đơn chỉ được đánh giá một lần bằng API tạo mới. API nhận số sao từ 1 đến 5 và bình luận; khách có thể đính kèm hình ảnh hoặc video.

## Điều kiện và xác thực

- Đăng nhập bằng tài khoản `CUSTOMER`; lệnh thay đổi dữ liệu cần session và `X-XSRF-TOKEN`.
- Dòng đơn thuộc chính tài khoản, đúng sản phẩm; đơn ở trạng thái `PAID` và giao hàng `DELIVERED`.
- Mỗi `orderItemId` chỉ tạo một đánh giá. Trạng thái không hợp lệ hoặc đã đánh giá trả `409`.
- Xem đánh giá, danh sách và nội dung tệp được công khai.

## Tạo đánh giá

`POST /products/7/reviews`

Request ví dụ:

```json
{
  "orderItemId": 550,
  "rating": 5,
  "comment": "Âm thanh tốt"
}
```

Response `201 Created` ví dụ:

```json
{
  "id": 98,
  "productId": 7,
  "rating": 5,
  "comment": "Âm thanh tốt",
  "status": "VISIBLE",
  "adminReply": null,
  "createdAt": "2026-11-04T09:00:00+07:00"
}
```

Gửi lại cùng dòng đơn trả `409`, mã lỗi `REVIEW_ALREADY_EXISTS`. Thiếu đăng nhập trả `401`, không có quyền trả `403`, dữ liệu sai trả `400`, sản phẩm không tồn tại trả `404`.

## Ảnh và video

Sau khi tạo đánh giá, gửi file nhị phân trực tiếp: `POST /products/7/reviews/98/media`. Ví dụ:

```bash
curl -X POST 'http://localhost:18081/products/7/reviews/98/media' \
  -H 'Content-Type: image/png' -H 'X-XSRF-TOKEN: <csrf>' \
  -b 'JSESSIONID=<session>' --data-binary '@anh.png'
```

Response `201` ví dụ:

```json
{
  "id": 5,
  "contentType": "image/png",
  "url": "/products/7/reviews/98/media/5"
}
```

Chấp nhận JPEG, PNG, WebP, MP4, WebM; tối đa 5 MiB/file và 3 file/đánh giá. Server kiểm tra chữ ký đầu file, giới hạn kích thước và quyền tác giả. File được lưu trong database; kiểm tra dung lượng/lưu trữ và chính sách quét nội dung trước triển khai thực tế.

`GET /products/7/reviews/98/media` liệt kê file; `GET .../media/5` trả file. Chỉ tác giả xóa được bằng `DELETE .../media/5`, thành công trả `204`.

## Danh sách và điểm trung bình

`GET /products/7/reviews?page=0&size=10` trả danh sách review phân trang. API chi tiết sản phẩm `GET /products/7` tính `averageRating` và `reviewCount` từ các đánh giá hiện có. Trigger PostgreSQL cũng tự cập nhật điểm và số lượng review lưu trên sản phẩm khi thêm, sửa hoặc xóa review. Ví dụ một review 5 sao và một review 3 sao cho `averageRating` bằng 4.

Để giao diện hiện tại tiếp tục hoạt động, API `PUT /products/7/reviews` và `GET /products/7/review-eligibility` vẫn được giữ. PUT chỉnh review gần nhất của khách đối với sản phẩm. Nếu khách đã có review cũ chưa gắn dòng đơn, POST trả `409`; tiếp tục dùng review cũ cho đến khi nhóm thống nhất cách chuyển dữ liệu lịch sử.

## Kiểm thử và sơ đồ

Kiểm thử HTTP dùng session/CSRF kiểm tra điều kiện giao hàng, đúng chủ đơn, giới hạn sao, đánh giá trùng, điểm trung bình, tải và xóa ảnh. Dữ liệu ví dụ trong tài liệu là dữ liệu thử nghiệm.

```text
Khách -> POST review -> kiểm tra đơn đã giao -> lưu review
      -> POST media  -> kiểm tra tác giả và file -> lưu file
Khách -> GET sản phẩm / review -> điểm trung bình và danh sách
```
