# Task 131 — Chat giữa khách hàng và cửa hàng

Người thực hiện: Hồ Anh Dũng. Kiểm thử ngày 30/11/2026 trên máy, dùng cơ sở dữ liệu PostgreSQL riêng và dữ liệu mẫu.

## Chức năng

- Khách hàng và chủ shop hoặc nhân viên hỗ trợ trao đổi trong cùng một cuộc trò chuyện.
- Tin mới được đẩy tới màn hình qua WebSocket; lịch sử tiếp tục được lưu và truy xuất qua REST API.
- Có thể gửi ảnh JPEG, PNG hoặc WebP, tối đa 3 MiB mỗi ảnh. Chỉ thành viên được phép vào hội thoại mới xem được ảnh.
- Số tin chưa đọc hiển thị ở liên kết chat. Khi người dùng mở hội thoại và xem tin, hệ thống đánh dấu đến tin cuối đang thấy là đã đọc.

## Ví dụ sử dụng API

Đăng nhập và giữ cookie phiên. Các lệnh POST cần thêm token CSRF từ API phiên đăng nhập.

```http
POST /api/chat/rooms
Content-Type: application/json

{"subject":"Tư vấn mua hàng"}
```

Ví dụ kết quả `200`: `{"id":1,"subject":"Tư vấn mua hàng", ...}`. Lấy lịch sử bằng `GET /api/chat/rooms/1/messages`.

Kết nối WebSocket `/ws/support?roomId=1&afterId=0` bằng phiên đăng nhập. Khi một tin nhắn được gửi, ví dụ sự kiện nhận được:

```json
{"type":"message","message":{"id":5,"roomId":1,"body":"Xin chào cửa hàng"}}
```

`POST /api/chat/rooms/1/media` nhận nội dung ảnh với `Content-Type` tương ứng, trả `201` và `attachmentUrl`. `GET /api/chat/unread` trả số tin chưa đọc; `POST /api/chat/rooms/1/read` với `{"lastMessageId":5}` đánh dấu đã đọc đến tin số 5.

## Kết quả kiểm thử

- Hai phiên trình duyệt khách và chủ shop gửi, nhận tin; trình duyệt nhận sự kiện WebSocket.
- Một lượt đo trên máy: khoảng 596 ms từ lúc gửi đến khi trình duyệt khách nhận sự kiện. Đây là kết quả của một lần thử trong môi trường local.
- Gửi ảnh và xem lại lịch sử sau khi tải lại trang; dữ liệu ảnh được lưu trong database thử.
- Kiểm tra badge chưa đọc; kiểm thử API từ chối khách không thuộc hội thoại, ảnh không hợp lệ và ảnh quá giới hạn.
- Có kiểm thử di chuyển dữ liệu trên PostgreSQL riêng, chạy lại migration và giữ tin nhắn cũ.

Quy tắc đọc tin cần đối chiếu tài liệu BA khi nhóm cung cấp. Môi trường deploy và độ trễ trên mạng thực tế cần được QC kiểm tra sau khi triển khai.

![Cuộc trò chuyện thử giữa khách và chủ shop](evidence/task-131.png)
