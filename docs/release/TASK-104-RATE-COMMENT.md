# Task 104 — API đánh giá và điểm trung bình

API tiếp nhận đánh giá, file đính kèm và tự cập nhật điểm trung bình trong cơ sở dữ liệu PostgreSQL.

## Tạo đánh giá

Khách đã đăng nhập, có đơn đã trả tiền và giao thành công, gửi `POST /products/7/reviews` cùng session và CSRF:

```json
{"orderItemId":550,"rating":5,"comment":"Âm thanh tốt"}
```

Ví dụ kết quả `201`:

```json
{"id":98,"productId":7,"rating":5,"comment":"Âm thanh tốt",
 "status":"VISIBLE","adminReply":null,"createdAt":"2026-11-04T09:00:00+07:00"}
```

Đánh giá trùng dòng đơn trả `409` với `code=REVIEW_ALREADY_EXISTS`. Mỗi review có tối đa 3 file ảnh/video, 5 MiB/file. Hướng dẫn tải và xem file trong tài liệu US-10 đi kèm.

## Điểm trung bình

Migration `create_product_review_rating_trigger.sql` tính lại dữ liệu đã có, rồi tự cập nhật `products.average_rating`, `review_count` và tổng điểm khi thêm, sửa hoặc xóa review. Ví dụ hai review 5 và 3 sao cho điểm trung bình 4; sửa 5 thành 1 thì trung bình là 2. API sản phẩm vẫn tính từ review như trước để giữ tương thích.

Kiểm thử PostgreSQL sử dụng bảng tạm và dữ liệu giả: tính lại điểm cũ, thêm/sửa/xóa review và trả về 0 khi xóa hết. Kiểm thử HTTP xác nhận quyền, review trùng, cập nhật điểm và file đính kèm. Migration chưa được chạy trên database của nhóm; việc áp dụng cần thực hiện theo quy trình triển khai của nhóm.

## Minh chứng giao diện

Ngày 30/11/2026, kiểm thử trên máy với PostgreSQL riêng: khách có đơn đã giao gửi đánh giá 5 sao, bình luận và ảnh. Trang sản phẩm hiển thị nội dung, ảnh và điểm trung bình; dữ liệu tồn tại trong cơ sở dữ liệu thử. Khách chưa đủ điều kiện bị từ chối khi gọi API.

![Màn hình đánh giá với nội dung và ảnh đã lưu](evidence/task-104.png)
