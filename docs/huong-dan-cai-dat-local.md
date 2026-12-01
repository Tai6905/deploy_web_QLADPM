# Cài đặt ShopFlow với PostgreSQL riêng

Hướng dẫn này dành cho máy thử, không kết nối đến cơ sở dữ liệu dùng chung. Cần Java 21, Node.js 22, Git, Docker và Docker Compose hoặc Docker Engine. Cổng 55439 cho PostgreSQL, 18081 cho backend và 5173 cho frontend phải còn trống. Chạy các lệnh PowerShell ở thư mục gốc của bản clone; không đưa password thật vào Git.

**Quan trọng:** mặc định cấu hình backend có thể trỏ đến database của nhóm. Phải đặt `DB_URL`, `DB_USERNAME` và `DB_PASSWORD` trong đúng cửa sổ chạy backend như bên dưới trước khi khởi động. Schema initializer có thể thay đổi schema database đích. Không trỏ các lệnh này tới database thật.

## 1. Clone và cài frontend

Clone repository Azure DevOps theo URL do nhóm cung cấp, chọn nhánh `final`, sau đó mở PowerShell tại thư mục vừa clone:

```powershell
npm.cmd install
```

Repo hiện có một số tệp `node_modules` và `.env.local` được theo dõi; chưa xem việc cài đặt trên bản clone là bằng chứng cài hoàn toàn từ thư mục dependencies rỗng. Không xóa hoặc commit thay đổi dependency khi chưa được nhóm thống nhất.

## 2. Tạo database thử

Lệnh sau tạo container mới, biệt lập, chỉ công bố cổng trên localhost. Tên và mật khẩu bên dưới chỉ dùng cho ví dụ local, không dùng cho production:

```powershell
docker run -d --name shopflow-local-db -e POSTGRES_USER=shopflow_test -e POSTGRES_PASSWORD=shopflow_local_test -e POSTGRES_DB=shopflow_test -p 127.0.0.1:55439:5432 postgres:16-alpine
docker exec shopflow-local-db pg_isready -U shopflow_test -d shopflow_test
```

Chờ thông báo `accepting connections`. Nếu trùng tên container hoặc cổng, chọn tên/cổng khác và điều chỉnh URL ở các bước sau. Không thay đổi container hay database đang có của người khác.

## 3. Khởi động backend

Trong một cửa sổ PowerShell tại thư mục gốc:

```powershell
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:55439/shopflow_test'
$env:DB_USERNAME = 'shopflow_test'
$env:DB_PASSWORD = 'shopflow_local_test'
$env:SERVER_PORT = '18081'
cd backend
.\mvnw.cmd spring-boot:run
```

Kiểm tra log báo ứng dụng khởi động và kết nối tới `127.0.0.1:55439/shopflow_test`. Khi database trống, initializer áp dụng các migration của dự án; lần kiểm tra baseline `fc365b1` ghi nhận 21 migration. Mở `http://127.0.0.1:18081/products?page=0&size=2`: database mới chưa seed sẽ trả danh sách rỗng, không phải lỗi.

Backend chạy liên tục trong cửa sổ này. Nếu có `backend/application-local.properties` từ máy cũ, kiểm tra nó không ghi đè cấu hình database riêng; tuyệt đối không gửi file chứa bí mật.

## 4. Nạp một sản phẩm giả (tùy chọn)

Sau khi backend đã chạy xong migration, mở cửa sổ PowerShell khác tại thư mục gốc:

```powershell
cmd /c "docker exec -i shopflow-local-db psql -U shopflow_test -d shopflow_test -v ON_ERROR_STOP=1 < db\seed\music_demo_local.sql"
```

Tệp này chỉ tạo một danh mục, một guitar giả và tồn kho mẫu. Chỉ áp dụng vào container thử ở trên, không chạy trên database nhóm. Mở lại API sản phẩm để kiểm tra dữ liệu xuất hiện. Muốn có tài khoản chủ shop để thao tác quản trị, tạo riêng theo mục `BootstrapOwner` trong README; mật khẩu nên nhập kín khi được hỏi.

## 5. Khởi động frontend

Trong cửa sổ PowerShell mới tại thư mục gốc:

```powershell
$env:VITE_DATA_SOURCE = 'api'
$env:VITE_API_BASE_URL = ''
$env:BACKEND_PROXY_URL = 'http://127.0.0.1:18081'
npm.cmd run dev
```

Mở địa chỉ Vite in ra, thông thường `http://localhost:5173`. Khi đăng nhập, giữ cùng hostname để cookie không bị tách giữa `localhost` và `127.0.0.1`. Kiểm tra cửa hàng tải được và dữ liệu API là của database local, không phải dữ liệu web deploy.

Khi chạy frontend Windows nhưng backend bên trong WSL, biến môi trường và địa chỉ localhost có thể khác nhau; kiểm tra log Vite nếu gặp proxy 500. Không dùng biến `VITE_*` chứa mật khẩu.

## 6. Kiểm tra và dừng

Trong các cửa sổ tương ứng, dùng Ctrl+C để dừng frontend và backend. Dừng container thử bằng `docker stop shopflow-local-db`; container vẫn giữ dữ liệu cho lần chạy sau. Chỉ xóa container và dữ liệu sau khi xác định đúng tên và không cần giữ kết quả thử.

Lần kiểm tra 01/12/2026 trên clone baseline `fc365b1`: frontend 70 test đạt và build thành công; backend 74 test, 3 test PostgreSQL mặc định bỏ qua. Sau đó chạy riêng 3 test PostgreSQL trên PostgreSQL 16 cô lập: cả 3 đạt. Backend áp dụng 21 migration vào database trống; `GET /products` trả 200; frontend Vite và proxy `/products` trả 200 với database trống. Chưa xác nhận đầy đủ luồng mua hàng hoặc chat qua giao diện với database mới.
