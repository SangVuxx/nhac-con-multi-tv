# Firebase Spark — Security Rules foundation (gate A)

**Không deploy Rules lên project thật ở giai đoạn hiện tại.** SDK TV chỉ dành cho phát triển, chưa có runtime tích hợp và chưa có toàn bộ policy/retention/account deletion. Không dùng production credentials trong CI.

## Test local

Cần Node 22, Java 21, npm; cài dependencies và tải Firestore Emulator (cần mạng lần đầu), Auth Emulator chạy cùng:

```sh
cd infra/firebase
npm ci --no-audit --no-fund
npm run test:emulator
```

Project `demo-nhac-con-multi-tv` chỉ chạy emulator loopback, không truy cập Firebase thật.
15 test Rules dùng mocked auth claims từ @firebase/rules-unit-testing. Thêm 1 test Auth + Firestore Emulator qua SDK thật: đăng ký parent email/password, xác minh email bằng fixture OOB code local, anonymous TV, hai TV riêng, enrollment, command/receipt, snapshot, revoke/isolation. Receipt trong test là fixture, chưa qua Android TV processor. Không test Google Sign-In/iOS thật, TLS LAN, LocalTransport, Android persistence hoặc Cloud production. CI workflow `Firebase Firestore rules` chạy cùng lệnh (cả hai emulator).

## Chuẩn bị project Spark (chưa deploy)

1. Truy cập https://console.firebase.google.com/ và dùng tài khoản của chủ dự án. Tạo project dành riêng cho app; giữ Spark, không liên kết Billing, Analytics tùy chọn không cần cho dự án.
2. Xác nhận khu vực database trước khi tạo Firestore, chọn production/locked mode. Bật Firebase Authentication: email/password + Google (cấu hình signing SHA nếu sử dụng) và Anonymous cho TV, **không SMS**.
3. Khi TV SDK/Mobile SDK sẵn sàng, đăng ký app Android TV `vn.nhaccon.multitv.tv`, Admin Mobile Android/iOS theo application ID được chốt, lấy file cấu hình SDK vào môi trường riêng. Không commit service-account JSON, token/password hoặc signing key. Firebase client config không phải khóa admin, vẫn không commit file định danh project trong repo public mặc định.
4. Chưa triển khai Rules cho project thật nếu gate runtime/retention/secure local enrollment chưa qua. Không dùng test mode mở quyền, không bật Blaze, không deploy Functions/Cloud Run. Test và pilot riêng trước release. Không gửi mật khẩu Google cho người phát triển.
5. Theo dõi Firestore Usage và Auth limits; hướng dẫn thông báo lỗi quota ngay trong Mobile, backoff thay vì polling liên tục. Xem [ADR-001](../../docs/FIREBASE_SPARK.md).

Cấu hình và SDK thử nghiệm Android TV: [ANDROID_FIREBASE_SETUP.md](../../docs/ANDROID_FIREBASE_SETUP.md).

## Kiểm tra kết nối project Spark thật (thực hiện riêng tư)

Đã xác minh Auth anonymous và Firestore locked trực tiếp bằng REST, không dùng
service account và không ghi dữ liệu Firestore. Xem
[biên bản và lệnh tái lập](../../docs/FIREBASE_PRODUCTION_SMOKE.md).
Không chạy probe production trong CI; các unit test dùng mock transport.
