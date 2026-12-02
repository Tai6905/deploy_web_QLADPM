# Chạy ShopFlow trên Vercel + Render + Aiven

Backend dùng Docker Java 21, gói Render Free ở Singapore. Frontend giữ trên
Vercel và database giữ trên Aiven. Dockerfile giới hạn bộ nhớ JVM cho máy512MB.

## Tạo backend

Mở [Deploy to Render](https://render.com/deploy?repo=https://github.com/Tai6905/deploy_web_QLADPM)
và dùng Blueprint `render.yaml` trên nhánh `main`. Chọn gói **Free**.
Điền `DB_URL` (JDBC PostgreSQL có `sslmode=require`), `DB_USERNAME` và
`DB_PASSWORD` từ cấu hình Aiven hiện tại vào biến môi trường riêng của Render.
Không đưa mật khẩu vào Git.

Database hiện tại đã có schema ShopFlow nên Blueprint đặt
`APP_SCHEMA_INITIALIZER_ENABLED=false`. Chỉ dùng cấu hình này với database đã
migrate. Backend mới vẫn dùng cookie Secure và origin
`https://deploy-web-qladpm.vercel.app`.

## Chuyển frontend sau khi backend Live

Lấy URL thực tế trên trang service Render rồi chạy:

```sh
node scripts/set-backend-host.mjs https://YOUR-SERVICE.onrender.com
npm run build
```

Commit và push `vercel.json` lên GitHub `main` để Vercel deploy lại. Script giữ
`VITE_API_BASE_URL=/backend` và trỏ `VITE_CHAT_WS_URL` trực tiếp đến
`wss://YOUR-SERVICE.onrender.com/ws/support`. WebSocket không đi qua proxy Vercel.

Sau khi deploy, chạy:

```sh
node scripts/check-deployment.mjs https://deploy-web-qladpm.vercel.app
```

Kiểm tra đăng nhập, sản phẩm, đơn hàng và chat hai client. Chat dùng ticket một
lần và session trong RAM, vì vậy giữ một instance backend. Restart/deploy lại
sẽ yêu cầu người dùng đăng nhập lại; tin nhắn và đơn hàng vẫn lưu trong Aiven.

Trước buổi báo cáo, mở web và đăng nhập sớm để backend khởi động xong. Render
Free có thể ngủ sau15phút không có request hoặc tin nhắn WebSocket và khởi động
lại khi có truy cập. Xem [giới hạn Free](https://render.com/docs/free) và
[WebSocket](https://render.com/docs/websocket).
