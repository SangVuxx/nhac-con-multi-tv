# Nhắc Con Admin Mobile — Flutter development foundation

**Chỉ môi trường demo Firebase Emulator. Chưa phải app quản lý TV thật / chưa có APK phát hành.**
Bố cục và mã Dart/Flutter: đăng ký/đăng nhập phụ huynh thử nghiệm,
bước xác minh email; đọc danh sách TV có giới hạn 50 và snapshot từ server;
hiện hạn mức riêng từng TV, không giới hạn vs hết giờ, tạm khóa, thời điểm cập nhật;
tạo 5 loại lệnh theo contract (grant 15/30/60, tự do hôm nay, tạm khóa/bỏ khóa,
reset hôm nay, kết thúc nghỉ mắt). Chỉ gửi nếu trạng thái TV còn mới.
Mỗi thao tác sinh một command ID; không tự tạo lệnh thứ hai khi timeout.
Chỉ receipt hợp lệ từ server mới hiện đã thi hành. Không dùng cache làm ACK.

## Chạy thử sau khi CI xanh

Cần Flutter 3.32.8, Android SDK và emulator. Từ thư mục app:
```sh
flutter pub get
flutter analyze
flutter test
# Tạo scaffold Android/iOS khi cần chạy UI; không ghi đè source Dart.
flutter create --platforms=android,ios --org vn.nhaccon.multitv --project-name nhac_con_admin_mobile .
```

App chỉ khởi tạo Firebase nếu build debug và truyền
`--dart-define=FIREBASE_EMULATOR=true`; hard-coded synthetic demo options
và cả hai emulator host loopback, không có đường dẫn production. Cấu hình quyền
network debug Android để chỉ cho emulator host 10.0.2.2 (cleartext exception
riêng debug, không sửa release) trước khi chạy SDK trên Android; iOS simulator
chưa nghiệm thu. Firebase CLI chạy project `demo-nhac-con-multi-tv`. Chỉ tạo
tài khoản fixture, không nhập email/mật khẩu thực. Nếu không có emulator, app
không kết nối project thật. Không đưa google-services.json/production options
vào source của Mobile.

## Giới hạn

- Đây là source Flutter/Dart mới + phân tích/test domain CI, **chưa tạo scaffold
  platform hoặc build APK/iOS**. Chưa chạy FlutterFire trên thiết bị.
- Hiện chỉ chọn family của owner. Danh sách thiết bị và lệnh chỉ hoạt động khi
  TV đã được enroll trong demo/emulator; chưa có QR, LAN, controller registry
  hoặc liên kết Cloud thật. Không cung cấp đường tắt tạo binding.
- Auto-refresh, persisted pending outbox/receipt history (hiện giữ trong RAM),
  đa admin, nhóm, lịch, danh mục app, báo cáo, retention và sync fallback là
  phần tiếp theo. Không bật Cloud production / triển khai Rules trong PR này.
- Các bài test Dart chưa xác nhận runtime SDK, xem workflow `Admin Mobile Flutter foundation`.

### Fixture hai TV (không quản lý TV thật)

Giữ Firebase emulators chạy trong terminal thứ nhất:

```sh
cd infra/firebase
npm ci
./node_modules/.bin/firebase emulators:start --only auth,firestore --project demo-nhac-con-multi-tv
```

Ở terminal thứ hai, từ `infra/firebase`:

```sh
FIRESTORE_EMULATOR_HOST=127.0.0.1:8080 FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099 node tools/seed_admin_demo.mjs
```

Script chỉ dùng demo emulator, in email/mật khẩu **fixture dùng một lần**,
tạo hai TV ảo với hạn mức khác nhau. Snapshot tươi trong 5 phút; gửi lệnh
chỉ tạo document chờ xử lý, không sinh ACK giả. Không coi fixture enrollment
là QR pairing. Dừng emulators thì dữ liệu demo biến mất.
