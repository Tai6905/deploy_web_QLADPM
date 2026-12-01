# Hướng dẫn sử dụng ShopFlow

Tài liệu này giới thiệu thao tác chính theo vai trò dựa trên mã nguồn và tài liệu hiện có. Tên nút, dữ liệu và quyền hiển thị có thể thay đổi theo phiên bản triển khai; nhóm cần kiểm tra lại với tài khoản thử trước khi nộp. Không ghi mật khẩu tài khoản vào tài liệu hoặc video.

## 1. Chuẩn bị

Truy cập địa chỉ website do nhóm cung cấp. Đăng nhập bằng tài khoản được cấp; khách mới có thể dùng chức năng đăng ký. Để demo chat, chuẩn bị hai tài khoản khác nhau và hai phiên trình duyệt độc lập. Đăng nhập lại cùng một tài khoản có thể làm phiên cũ hết hiệu lực.

## 2. Khách hàng

1. Ở cửa hàng, nhập từ khóa hoặc chọn danh mục để tìm sản phẩm. Chọn một sản phẩm để xem giá, hình ảnh và thông tin chi tiết.
2. Chọn sản phẩm và thêm vào giỏ. Giỏ hiện lưu ở trình duyệt; không mặc định rằng nó đồng bộ giữa các thiết bị.
3. Vào giỏ, kiểm tra số lượng và chọn **Tiến hành đặt hàng**. Đăng nhập nếu được yêu cầu, điền thông tin nhận hàng, chọn phương thức và kiểm tra tổng tiền trước khi xác nhận.
4. Vào **Đơn mua** để xem lịch sử, chi tiết và trạng thái đơn. Chức năng hủy hoặc đổi trả chỉ xuất hiện/được chấp nhận khi đơn đáp ứng điều kiện nghiệp vụ.
5. Mở **Chat hỗ trợ** để gửi tin cho cửa hàng và xem lại cuộc trò chuyện. Không đưa thông tin nhạy cảm vào tin demo.
6. Trong trang sản phẩm, sử dụng phần đánh giá khi tài khoản đủ điều kiện theo hệ thống.

Thanh toán thẻ và chuyển khoản trong bản dự án là **mô phỏng**. Tạo đơn và gửi tin trên bản triển khai có thể ghi dữ liệu thật của nhóm; chỉ dùng tài khoản và dữ liệu thử đã thống nhất.

## 3. Chủ cửa hàng

Sau khi đăng nhập tài khoản chủ cửa hàng, mở khu vực quản trị để xem sản phẩm, danh mục, đơn hàng, tồn kho và báo cáo. Tùy chức năng, chủ cửa hàng có thể tạo/cập nhật danh mục hoặc sản phẩm, xử lý đơn và trao đổi với khách qua chat. Cần kiểm tra thông tin trước khi lưu vì thay đổi có thể ảnh hưởng dữ liệu chung.

Ở dashboard, chọn khoảng thời gian và loại báo cáo nếu giao diện hỗ trợ; xem và xuất dữ liệu theo tùy chọn hiện có. Không dùng ảnh báo cáo cũ để khẳng định số liệu hiện tại.

## 4. Nhân viên và kho

- **Nhân viên bán hàng:** mở danh sách đơn, kiểm tra thông tin và xử lý các thao tác được cấp quyền; có thể dùng chat hỗ trợ nếu vai trò được cấu hình.
- **Nhân viên kho:** mở các màn hình tồn kho, nhập hàng hoặc giao nhận theo quyền tài khoản. Không phải mọi vai trò đều truy cập được chức năng quản trị nhân sự hay dashboard.

Nếu thao tác bị từ chối, kiểm tra đã đăng nhập đúng tài khoản và vai trò; không chia sẻ cookie hoặc token khi nhờ hỗ trợ.

## 5. Tài liệu liên quan

- Cài đặt và chạy: [README](../README.md).
- Cấu hình triển khai: [Vercel + Railway](deploy-vercel-railway.md).
- Các bước checkout và giới hạn thanh toán mô phỏng: [checkout](checkout.md).
- Quy tắc và trạng thái hủy đơn: [hủy đơn](order-cancellations.md).
- Nội dung kỹ thuật để đưa vào báo cáo nhóm: [báo cáo backend](bao-cao-backend.md).
