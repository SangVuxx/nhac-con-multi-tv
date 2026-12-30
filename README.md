# Nhắc Con Multi-TV

Dự án độc lập về quản lý thời gian xem TV cho gia đình, kế thừa Nhắc Con • YouTube Guard v1.3.2 (MIT). Mục tiêu: giữ nguyên các tính năng TV, bổ sung quản lý nhiều TV từ Android/iOS qua LAN và Cloud tùy chọn. Mỗi TV có hạn mức riêng.

**Trạng thái:** phát triển trước phát hành. Phiên bản nền tảng 0.1.0 chưa được nghiệm thu; chưa có chức năng LAN/Cloud hoàn chỉnh và chưa có APK phát hành.

## Cấu trúc

- `apps/tv-android/`: Android TV, Kotlin/XML, mã ứng dụng mới `vn.nhaccon.multitv.tv`.
- `apps/admin-mobile/`: Admin Mobile (sẽ triển khai Flutter).
- `services/api/`: dịch vụ Cloud (sẽ triển khai FastAPI/PostgreSQL).
- `contracts/`: hợp đồng giao tiếp v1 và tài liệu command/receipt.
- `tests/`: mô hình giao dịch SQLite và bộ test hợp đồng; không phải runtime TV.
- `docs/IMPLEMENTATION_STATUS.md`: bằng chứng và blocker.
- `infra/`: cấu hình triển khai và kiểm thử hệ thống.
- `docs/DEVELOPMENT_PLAN.md`: kế hoạch kỹ thuật.
- `docs/upstream/`: tài liệu dự án gốc.

## Build Android TV

Cần JDK 17, Android SDK 35, Gradle Wrapper đi kèm, kết nối tới kho phụ thuộc. Trên Linux/macOS:

```sh
cd apps/tv-android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

APK debug: `apps/tv-android/app/build/outputs/apk/debug/app-debug.apk`. Debug gốc dùng giới hạn thử 2 phút; release mặc định 90 phút. Đây là ứng dụng có package khác bản gốc, không tự nhập dữ liệu riêng của bản gốc. Không cài cả hai ứng dụng cùng quản lý TV đồng thời: có thể xung đột overlay và khóa.

## Quyền và bảo mật

Giai đoạn 0.1 giữ nguyên cơ chế offline của bản gốc, không thêm quyền mạng hoặc máy chủ. Không mở cổng internet vào TV trong thiết kế. Các lệnh Mobile phải có xác thực và nhận ACK từ TV. Chức năng khóa màn hình phụ thuộc quyền và thiết bị thực tế.

## Ghi nhận / Giấy phép

Source gốc: [Nhắc Con • YouTube Guard](https://github.com/lekkmphi/nhac-con-youtube-guard), Lê Kim Phi, MIT. Xem LICENSE và NOTICE.md.
