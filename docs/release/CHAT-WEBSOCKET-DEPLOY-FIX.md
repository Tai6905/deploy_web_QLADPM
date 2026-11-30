# Sửa kết nối chat WebSocket khi triển khai

## Phạm vi

- Giữ các API HTTP đi qua `/backend`; chỉ WebSocket kết nối trực tiếp tới backend.
- Người dùng đã đăng nhập và có quyền vào phòng xin một vé có hiệu lực 30 giây, dùng một lần. Vé được gửi trong thông điệp WebSocket đầu tiên, không nằm trong URL.
- Backend đóng kết nối không xác thực sau 10 giây, giới hạn số kết nối và tiếp tục kiểm tra session, vai trò, quyền vào phòng. Tin và ảnh vẫn dùng API và dữ liệu chat hiện tại.

## Điều kiện triển khai

1. Chạy một instance backend: vé và session hiện được giữ trong bộ nhớ instance. Khởi động lại sẽ làm mất vé chưa dùng; frontend sẽ xin vé mới khi kết nối lại.
2. Không bật log nội dung thông điệp WebSocket, cookie hay vé. Vé không xuất hiện trên URL nhưng vẫn là thông tin xác thực.
3. Backend Railway cần cho phép origin `https://deploy-web-qladpm.vercel.app`. Kiểm tra lại nếu domain frontend thay đổi.
4. Frontend build với `VITE_API_BASE_URL=/backend` và `VITE_CHAT_WS_URL=wss://deploywebqladpm-production.up.railway.app/ws/support`. `vercel.json` khai báo cả hai biến trong `build.env` để Vite nhận được lúc build; đối chiếu cấu hình dự án trên Vercel để tránh dùng giá trị khác.

## Thứ tự thử nghiệm

1. Deploy backend của nhánh này trước; kiểm tra API đã chạy.
2. Deploy frontend cùng nhánh. Nếu có môi trường preview, dùng preview trước; khi đó backend phải cho phép đúng origin preview.
3. Dùng hai tài khoản test khách và chủ shop: gửi tin và ảnh hai chiều, đo thời gian nhận, tải lại lịch sử, kiểm tra badge, mất mạng/kết nối lại và đăng xuất.
4. Kiểm tra công cụ mạng: WebSocket kết nối tới Railway, URL không chứa vé; người không có quyền không xem được phòng. Không chụp hoặc chia sẻ thông điệp xác thực.
5. Nếu thất bại, rollback cả frontend và backend về bản trước; frontend cũ có cơ chế lấy tin định kỳ, nhưng không được coi là realtime.

Kết quả local không thay thế kiểm thử trên môi trường deploy. Không ghi là QC đã nghiệm thu cho tới khi chạy lại các bước trên.


## Công cụ kiểm tra bản deploy

`backend/tools/VerifyDeployedSupportSocket.java` đọc tài khoản thử nghiệm từ `WS_TEST_EMAIL` và `WS_TEST_PASSWORD` trong môi trường của tiến trình, không lưu tài khoản vào file và không in cookie/vé. Công cụ kết nối hai socket WSS không có cookie Railway, gửi đúng một tin có nhãn KIỂM THỬ WEBSOCKET, kiểm tra cả hai nhận cùng tin qua socket, vé không dùng lại được, origin lạ bị từ chối và đăng xuất đóng các kết nối. Chỉ chạy với tài khoản thử nghiệm đã được cho phép và có phòng hỗ trợ sẵn.
