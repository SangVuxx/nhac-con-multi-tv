# Trạng thái triển khai — v0.1.0-pre

Ngày: 30/12/2026 (Asia/Saigon)

## Đã làm
- Dự án độc lập từ upstream commit `e79e0c26cbd08fc2de36356ca20bd64783e8e82d`, giữ LICENSE và credit gốc; app ID `vn.nhaccon.multitv.tv`.
- Nền tảng 65 tệp ứng dụng: 40 tệp giống nguyên bản theo byte, 25 tệp chỉ thay namespace/branding/version, bổ sung loại trừ app gốc trong danh sách app được quản lý. Không có thay đổi ngoài quy định tại lần so sánh baseline; giữ đủ 26 unit test Kotlin gốc.
- Không thêm quyền Internet vào bản TV nền tảng.
- Tạo workflow CI Android build/lint/test; artifact APK chỉ khi CI build thành công.
- Hợp đồng v1 cho các lệnh Mobile/TV, policy validation, terminal receipt; mô hình giao dịch SQLite ở `tests/reference_processor.py`. 33/33 unit test Python chạy thành công trên workspace. Hai TV độc lập, chống retry trùng và sửa cấu hình đồng thời; rollback nếu không ghi được receipt.

## Chưa hoàn thành / blocker
- Android SDK 35/JDK17/Gradle chưa có đầy đủ trong workspace. Lệnh `./gradlew testDebugUnitTest lintDebug assembleDebug --no-daemon` dừng ngay khi tải Gradle 8.9 (Network is unreachable). Chưa chạy được 26 Kotlin test, lint, compile hoặc cài APK. Không đánh dấu M0 hoàn tất cho tới khi CI build/test đúng commit và thiết bị thực tế được nghiệm thu.
- GitHub đích `SangVuxx/nhac-con-multi-tv` đã được chủ dự án chọn; cần xác nhận repo private mới tồn tại và cấp quyền ghi cho kết nối trước khi push. Không sửa repo tác giả hoặc các dự án khác.
- Chưa triển khai runtime LAN, pairing/credential, Mobile Flutter, Cloud production. Mô hình SQLite chỉ dùng kiểm thử, không có server hay quyền điều khiển TV thật. Không mở network endpoint trước khi hoàn tất xác thực và persistence.
- Chưa có Android TV/điện thoại thực tế được kết nối; chưa triển khai server có phí.

## Thứ tự tiếp theo
1. Đồng bộ GitHub riêng và chạy CI baseline, xử lý lỗi nếu có; preserve features đối chiếu.
2. TV-02: thiết kế persistence transaction cho trạng thái và receipt, test migration và offline; port contract sang Kotlin có regression test.
3. TV-03/04: pairing bằng QR/token một lần, xác nhận trên TV, identity/TLS, LAN transport; không hardcode secret.
4. MOB-01/02: tạo Flutter Admin Mobile và ghép nối TV thực, kiểm tra hai thiết bị không Internet.
5. Cloud auth, PostgreSQL/WS và dual route chỉ sau LAN gate; tiến hành theo kế hoạch đầy đủ.

Các mốc là dự kiến, không tự gắn tag ổn định hoặc publish APK trước khi nghiệm thu.
