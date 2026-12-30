# Biên bản kiểm thử kết nối Firebase Spark thật — 30/12/2026

**Phạm vi:** kiểm tra connectivity và tình trạng mặc định khóa; không phải kiểm thử
TV điều khiển qua mạng, không deploy Security Rules dự án. Chủ dự án đã cho phép
kiểm tra kết nối project thật. Firebase Console xác nhận Spark, Firestore Standard
Singapore, Email/Password và Anonymous Enabled.

## Kết quả live

| Bước | Kết quả |
|---|---|
| GET family ID ngẫu nhiên không có Auth | PASS — HTTP 403, `PERMISSION_DENIED`, Missing or insufficient permissions |
| Đăng ký anonymous thông qua Firebase Auth REST | PASS — HTTP 200 |
| GET family ID ngẫu nhiên bằng ID token của anonymous TV | PASS — HTTP 403 permission denied |
| GET binding của chính TV tạm bằng ID token | PASS — HTTP 403 permission denied (staged Rules chưa mở quyền) |
| Xóa đúng tài khoản anonymous vừa tạo bằng token của tài khoản đó | PASS — HTTP 200 |

Probe ban đầu chạy thành công, sau đó kiểm tra lại với các đường dẫn schema thật
ở trên để xác nhận phạm vi. Cả hai tài khoản thử nghiệm đều được xóa (HTTP 200);
không tạo, ghi hay đọc dữ liệu gia đình/thiết bị thật. Không có quota đột biến,
không bật Billing, không thêm Service Account, không thay đổi Rules.

## Tái lập (chỉ trên môi trường riêng)

Cần Python 3, mạng HTTPS đến các API chính thức của Firebase, file client config
đã tải cho đúng package/project giữ ở đường dẫn ignored. Không chạy trên CI.

Từ root repository:

```sh
python3 infra/firebase/tools/production_smoke.py \
  --config apps/tv-android/app/src/firebaseDebug/assets/google-services.json \
  --project nhac-con-multi-tv --confirm-live
```

Chỉ chạy với project còn khóa và khi chủ dự án đồng ý tạo/xóa một tài khoản Auth
tạm. Nếu đã triển khai staged Rules, probe binding có thể trả 404 thay vì 403:
đây là expected fail của phép thử **locked mode**, không tự sửa Rules. Script
không retry đăng ký, không in API key/UID/token/raw response, xóa tài khoản
vừa tạo trong finally. Nếu network đứt ngay khi đăng ký hoặc cleanup thất bại,
kiểm tra danh sách Auth Users trước khi chạy lại. Không dùng khóa admin.

Unit tests mô phỏng HTTP: validation config/project/package, không chấp nhận
403 từ proxy, kiểm tra đúng đường dẫn, cleanup khi read fail, báo fail nếu
cleanup lỗi. Các bài này không tạo tài khoản hoặc đọc project thật.

## Giới hạn và bước tiếp theo

- Email/Password đã Enabled trong Console; chưa đăng ký tài khoản admin thật,
  chưa kiểm thử SMTP/xác minh email production.
- REST live kiểm tra Auth/Firestore endpoints và rules deny, không phải Android
  SDK thực thi lệnh. SDK compile/lint/unit + Firebase Auth/Firestore Emulator
  đã xanh ở PR #12. Android instrumentation, kết hợp SQLite/Pairing, Mobile,
  LAN/Cloud fallback, retention và thử TV vật lý vẫn là gate tiếp theo.
- Giữ production locked cho đến khi toàn bộ gate bảo mật/runtime qua.

API chính thức:
- https://firebase.google.com/docs/reference/rest/auth/
- https://firebase.google.com/docs/firestore/use-rest-api
