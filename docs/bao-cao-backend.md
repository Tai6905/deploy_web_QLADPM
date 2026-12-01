# Nội dung backend cho báo cáo cuối kỳ ShopFlow

Tài liệu này là phần kỹ thuật để nhóm chọn lọc và đưa vào báo cáo chung, không thay thế báo cáo quản lý dự án. Nguồn: mã nguồn nhánh `final` tại commit `fc365b15a57a9cc185e3bb4410cc1a30aec31dd9`. Ảnh, thời gian và kết quả triển khai cần đối chiếu lại trước khi nộp.

## 1. Vai trò và kiến trúc

ShopFlow là website bán nhạc cụ. Backend cung cấp dữ liệu sản phẩm và danh mục, tài khoản, giỏ/đặt hàng, vận hành đơn, đánh giá và chat hỗ trợ. Các chức năng này được phân quyền theo vai trò. Giỏ storefront hiện lưu trên trình duyệt; không mô tả đó là giỏ đồng bộ server.

Giao diện Vue chạy trên Vercel. Request REST có tiền tố `/backend` được chuyển đến ứng dụng Spring Boot trên Railway; ứng dụng đọc và ghi PostgreSQL. Chat dùng thêm kết nối WebSocket trực tiếp đến backend, với vé ngắn hạn để xác thực. Cấu hình và phiên bản triển khai thực tế do người quản lý môi trường xác nhận.

## 2. Công nghệ và dữ liệu

Backend sử dụng Java 21, Spring Boot, Spring Security, Spring Data JPA và JDBC; PostgreSQL lưu trữ dữ liệu. Springdoc cung cấp OpenAPI/Swagger. Schema khởi tạo từ các tệp trong `db/migrations/`; thứ tự và lịch sử áp dụng do schema initializer quản lý.

Ví dụ quan hệ: danh mục–sản phẩm–biến thể–tồn kho; đơn hàng–dòng đơn–giữ hàng; người dùng–phòng hỗ trợ–tin nhắn. Sơ đồ trích từ migration không phải toàn bộ ERD; đối chiếu với database triển khai trước khi gọi đó là schema production.

## 3. API và bảo mật

Ví dụ API công khai: `GET /products`, `GET /products/{id}`, `GET /categories`. Checkout trên website dùng `/api/checkout/orders` và yêu cầu đăng nhập. Trong cấu hình code, `POST /orders` là endpoint riêng cho phép khách chưa đăng nhập và vẫn chịu kiểm tra CSRF; đây không phải bằng chứng khách vãng lai đặt được qua giao diện checkout.

Mật khẩu được băm bằng BCrypt. Hệ thống sử dụng phiên, cookie, CSRF cho request ghi (trừ đăng ký/đăng nhập) và kiểm soát quyền theo vai trò. Chức năng quản trị và dữ liệu cá nhân cần được kiểm tra với từng vai trò; HTTP 401 chỉ thể hiện chưa xác thực, không thay cho bằng chứng HTTP 403 khi thiếu quyền.

## 4. Hai luồng kỹ thuật

**Chat hỗ trợ:** frontend gửi tin qua REST; backend lưu tin, kiểm tra tin mới định kỳ và đẩy về các kết nối qua WebSocket. Frontend còn đồng bộ qua REST. Lịch sử chat được lưu để tải lại. Không coi khoảng kiểm tra là cam kết độ trễ tối đa.

**Đặt hàng:** backend kiểm tra dữ liệu và tồn kho, ghi thông tin đơn và giữ hàng trong giao dịch. `checkoutKey` hỗ trợ chống lặp lại yêu cầu. Thẻ/chuyển khoản ở bản đồ án là mô phỏng, không phải tích hợp thanh toán ngân hàng thật.

RabbitMQ không có trong baseline `final` được rà. Thiết kế cũ có sử dụng RabbitMQ cho yêu cầu giữ tồn kho; không mô tả thành thành phần đang chạy nếu chưa có bằng chứng triển khai.

## 5. Kiểm thử và minh chứng

- Bộ `AuthHttpIntegrationTest` đã chạy ngày 01/12/2026 với H2 cô lập: 41 test, 0 thất bại, 0 lỗi, 0 bỏ qua. Lần chạy dùng commit `9b20bd4`; so với `fc365b1`, mã nghiệp vụ backend không đổi, nhưng điều này không thay cho test trên deployment.
- Kiểm tra từ clone `fc365b1`: frontend 70 test đạt và build thành công; backend 74 test không lỗi, trong đó 3 test PostgreSQL mặc định bỏ qua. Chạy riêng 3 test đó trên PostgreSQL 16 cô lập: cả 3 đạt. Backend khởi tạo 21 migration trên DB trống; Vite proxy trả sản phẩm mẫu qua API. Chưa kiểm thử toàn bộ giao diện hoặc luồng mua hàng trên database mới.
- Tài liệu API triển khai đã trả HTTP 200 khi chưa đăng nhập trong lần kiểm tra ngày 01/12/2026. Ảnh `401` chứng minh chặn request chưa đăng nhập, không chứng minh phân quyền giữa các vai trò.
- Bổ sung vào báo cáo chung các ảnh thực tế có nguồn và thời điểm: giao diện sản phẩm và response API, chat hai phiên, đơn thử và kết quả test phân quyền. Không dùng ảnh cũ như thể là kết quả demo hiện tại.

## 6. Phạm vi bàn giao và việc cần xác nhận

- Nộp source đúng commit được nhóm chốt, các migration, hướng dẫn cài đặt và hướng dẫn sử dụng. Không đưa password, token, cookie hoặc bản sao dữ liệu thật vào tài liệu hay repository.
- Trước khi khởi chạy, cấu hình database riêng cho môi trường kiểm thử. Cấu hình mặc định có thể trỏ tới dịch vụ database của nhóm; không chạy migration hoặc seed trên cơ sở dữ liệu dùng chung khi chưa kiểm tra.
- Các báo cáo sprint, giờ công, roadmap, phân công và retrospective là phần báo cáo quản lý dự án do nhóm tổng hợp từ Azure DevOps, không thể suy ra từ mã nguồn.

Xem thêm: [README](../README.md), [hướng dẫn sử dụng](huong-dan-su-dung.md), [checkout](checkout.md), [tài liệu triển khai](deploy-vercel-railway.md), [báo cáo theo task](release/).
