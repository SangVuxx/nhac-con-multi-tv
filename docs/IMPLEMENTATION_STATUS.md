# Trạng thái triển khai — 30/12/2026 (Asia/Saigon)

## Đã hoàn thành trên main
- Dự án độc lập Public theo xác nhận chủ dự án: `SangVuxx/nhac-con-multi-tv`, từ upstream `e79e0c26cbd08fc2de36356ca20bd64783e8e82d`. Giữ MIT/credit, app ID `vn.nhaccon.multitv.tv`, 26 Kotlin unit tests gốc dưới CI. Không thay đổi repository tác giả.
- [PR #1](https://github.com/SangVuxx/nhac-con-multi-tv/pull/1) Android CI, build lint và APK debug; [PR #2](https://github.com/SangVuxx/nhac-con-multi-tv/pull/2) lõi 5 lệnh theo ngày (chưa nối runtime).
- [CI main 42739f0](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52681986141) thành công: Android build/lint/unit, 33 Python tests, 19 JVM tests; APK debug có trong Artifacts. Chưa phải bản release, chưa thử TV vật lý.
- Không mở quyền mạng TV trong baseline; không có Cloud bắt buộc.
- [PR #10](https://github.com/SangVuxx/nhac-con-multi-tv/pull/10) đã merge: plan v1.1 Firebase Spark, Firestore rules/SDK-neutral DailyWireCodec. [CI Android/JVM/Python](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52696615766) và [Firestore Emulator CI](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52696615808) xanh: 15 Rules tests, 9 wire-codec tests, giữ 33 Python + 19 command JVM. Không có runtime SDK hoặc project production.

## Nhánh phát triển chưa kích hoạt runtime
- [PR #8](https://github.com/SangVuxx/nhac-con-multi-tv/pull/8): SQLite transaction adapter. [CI](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52682375800) và [Android instrumentation](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52682375874) thành công; Store.kt, GuardService và Settings chưa chuyển sang cùng kho transactional.
- [PR #9](https://github.com/SangVuxx/nhac-con-multi-tv/pull/9): lõi pairing QR. [CI](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52682654081) thành công; chưa có UI QR, TLS, discovery, LAN endpoint hoặc credential persistence.
- Chủ dự án đã duyệt Firebase Spark miễn phí, thay FastAPI/PostgreSQL trong kế hoạch v1. Rules/Emulator và codec Cloud chỉ hỗ trợ 5 loại lệnh đã có lõi; chưa nối SDK vào app hoặc deploy project thật. [PR #11](https://github.com/SangVuxx/nhac-con-multi-tv/pull/11) đã merge: thêm test tích hợp Auth + Firestore SDK Emulator với tài khoản fixture và hai anonymous TV, tổng 16/16 Firebase tests đạt CI; không coi receipt fixture là TV đã thi hành.

- Android Firebase SDK gate phát triển: biến thể `firebaseDebug` tách khỏi debug/release offline, parser config và bridge SDK nội bộ (không có entrypoint), kiểm tra server-only. Chủ dự án đã đăng ký project Spark + Android; file client config giữ private/ignored. Xem [hướng dẫn](ANDROID_FIREBASE_SETUP.md).

## Xác minh Firebase thật — 30/12/2026
- Console: Spark 0 đồng/tháng, Standard `(default)` Singapore, Production; Email/Password + Anonymous Enabled.
- [PR #12](https://github.com/SangVuxx/nhac-con-multi-tv/pull/12) đã merge vào main tại `758853a`; CI SDK ban đầu xanh tại head `3877fa3`: [Android Firebase build/lint/unit và manifest](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52701373149), [CI baseline](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52701373197), [Auth/Firestore Emulator](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52701373083).
- Probe REST bằng config Android đã xác minh: 5/5 checks thành công, tài khoản Auth tạm đã xóa. Firestore vẫn chặn đọc tới họ đường dẫn family ngẫu nhiên và chính binding của TV chưa đăng ký; không ghi document. [Biên bản chi tiết](FIREBASE_PRODUCTION_SMOKE.md).
- Không cấp quyền Firestore app runtime, không deploy staged Rules, không kiểm thử end-to-end trên thiết bị vật lý. Không có config, UID, token, response body hoặc khóa nào trong commit.

## Tiến độ tiếp theo
- [PR #13](https://github.com/SangVuxx/nhac-con-multi-tv/pull/13) đã merge tại `ca9720f`; [Android SDK integration](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52705465422) chạy thật một integration test trên API 30 với hai UID TV, enrollment, candidate và revoke. Chưa thi hành lệnh hoặc ghi Store từ Cloud.
- [PR #14](https://github.com/SangVuxx/nhac-con-multi-tv/pull/14) thử nối kho SQLite với Store trong package `.transaction` riêng, baseline và Firebase dev vẫn dùng SharedPreferences. [CI 52705336316](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52705336316) 10/10 Android tests xanh trước khi đồng bộ lại với #13; kiểm lại CI đúng head sau khi đồng bộ.
- [PR #15](https://github.com/SangVuxx/nhac-con-multi-tv/pull/15) khởi tạo Flutter Admin cho demo emulator: auth, danh sách TV và thao tác 5 lệnh, trạng thái receipt. Cần Flutter CI + Android/iOS scaffold, thử SDK trên thiết bị. Không có APK hoặc tính năng production.
- Local 42 Python, 29 JVM trên nhánh SQLite và 16/16 Auth/Firestore Emulator pass; smoke REST thật 5/5. Không bật Billing, không deploy Firestore Rules app.

## Gate kế tiếp
1. Nghiệm thu hồi quy baseline trên TV thật; tích hợp SQLite với mọi local writers, migration/rollback và durable receipt (TV-02).
2. Ghép nối QR/trust local, TLS và LAN endpoint trên cùng processor; test offline (TV-03/04).
3. Flutter Admin Mobile và settings parity, group, app catalog và báo cáo (MOB-01/02/03).
4. Firebase enrollment/UID binding đã xác nhận tại TV, cloud transport SDK với fresh membership check, transactional replay, dual route, kiểm thử Emulator và pilot Spark.
5. Giữ hạn mức riêng TV, lịch nhóm; export/xóa và quota gate; không Billing hoặc publish APK release trước phê duyệt/nghiệm thu.
