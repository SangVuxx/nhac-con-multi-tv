# Cloud v1.0: Firebase Spark (ADR-001)

**Quyết định**: 30/12/2026, chủ dự án đã duyệt dùng Google Firebase Spark miễn phí trong hạn mức cho Nhắc Con Multi-TV. Thay backend FastAPI/PostgreSQL dự kiến; không thay phạm vi tính năng TV/Mobile/LAN. TV vẫn là nguồn quyết định policy/usage và tự chạy khi Cloud không khả dụng. Cloud opt-in, không cần VPN/port forwarding. Tự host trở thành adapter tùy chọn sau v1.

## Dịch vụ và giới hạn
- Firebase Authentication: parent email/password đã xác minh hoặc Google; TV anonymous UID riêng, không chia sẻ credential parent.
- Cloud Firestore: một database miễn phí/project, 1 GiB, 50.000 reads/ngày, 20.000 writes/ngày, 20.000 deletes/ngày, 10 GiB truyền ra/tháng (quota theo tài liệu Google; kiểm tra lại khi deploy).
- Không link Cloud Billing; không Cloud Functions/Cloud Run/Cloud SQL, FCM sender, scheduled job, TTL auto-delete, paid backup/PITR. **Không phải SLA và không miễn phí vô hạn**; khi quota hết, Cloud có thể gián đoạn trong khi LAN và TV tiếp tục.
- Nguồn: https://firebase.google.com/docs/firestore/quotas ; https://firebase.google.com/docs/projects/billing/firebase-pricing-plans.
- Cấu hình project/database location và consent trước pilot, ưu tiên region gần VN nếu phù hợp/quota và quyền riêng tư. Không ghi PII hay tên video/lịch sử nội dung, PIN, LAN key, token hoặc service-account lên Firestore.

## Mô hình Firestore — gate A (nền tảng rules, chưa runtime)

| Path | Nội dung và quyền |
|---|---|
| families/{ownerUid} | owner đã xác minh tạo/đổi tên; owner/admin đọc; không list toàn hệ thống |
| families/{ownerUid}/members/{parentUid} | role=admin, active; chỉ owner quản trị, owner/admin đọc; TV active chỉ get UID cụ thể để xác minh actor |
| families/{ownerUid}/enrollments/{tvUid} | owner tạo offer có UUID và TTL tối đa 120s, TV anonymous đúng UID đọc, không sửa |
| tvBindings/{tvUid} | TV UID tự tạo cùng device doc bằng batch; family_uid + device_id bất biến, không thể ghi/lấy binding của TV khác |
| families/{ownerUid}/devices/{tvUid} | UUID ổn định từ local TV, name, active, created_at; owner/admin đọc, TV đúng UID tạo sau offer; owner hoặc TV tự revoke, không bật lại UID revoked |
| .../devices/{tvUid}/commands/{commandId} | actor_uid, created_at serverTimestamp, command map theo contracts/v1; verified owner/admin mới tạo và đúng TV active; bất biến |
| .../devices/{tvUid}/receipts/{commandId} | received_at serverTimestamp, receipt map; chỉ TV đã bound active ghi receipt terminal có command tương ứng; bất biến |
| .../devices/{tvUid}/state/current | server timestamp và số liệu usage tổng hợp tối thiểu; TV ghi, owner/admin đọc |

Đề xuất v1 ưu tiên owner quản lý enrollment/membership/revoke; admin điều khiển TV đã đăng ký. UID random Firebase không phải bí mật xác thực. Rules default-deny tất cả path/field chưa triển khai; query list bắt buộc limit ≤50. TV UID binding ngăn một Firebase identity ghi vào nhiều family; khi rotate UID, local phải bảo đảm không trùng UUID active và UI không nhầm TV, revoke UID cũ trước. Cloud owner và TV là trust principals; Firebase không chứng thực phần cứng TV.

### Ghép nối và xác thực (runtime cần phát triển)

1. Mobile đã đăng nhập Firebase parent verified, TV tự đăng nhập anonymous khi owner bật Cloud. TV tuyệt đối không nhận mật khẩu/refresh token của parent.
2. Dùng local QR + TLS pinning + proof-of-possession + xác nhận trên TV (khi LAN hoàn chỉnh). Trao đổi chính xác ownerUid, tvUid, UUID thiết bị, và liên kết Firebase parent UID với controller identity đã xác thực. Không dùng UID danh nghĩa nhập tay hoặc tên thiết bị để chứng minh quyền.
3. Owner tạo offer chỉ cho tvUid; TV xác minh offer từ server, đúng ownerUid/UUID đã được xác nhận tại TV và còn hạn. Batch tạo binding + device. Rules kiểm tra offer, principal, hai doc đồng thời, cấm bind lại cùng UID. Owner xóa offer sau thành công. Chỉ owner đã xác nhận tại TV được tạo cloud association.
4. Cho nhiều parent, owner thêm member sau xác minh UID/đồng ý của người được mời; phần UX lời mời và mapping controller là gate tiếp theo. Cấm dùng member tự gán role, TV tự phong owner, hoặc admin credential chung. Một tài khoản nhiều điện thoại chia sẻ cloud identity; quản lý thu hồi từng controller LAN riêng, không hứa revoke riêng phiên Firebase của cùng account trên Spark.

### Command/receipt và dual transport

- Gate A chỉ allowlist **GRANT_MINUTES, FREE_TODAY, SET_MANUAL_LOCK, RESET_TODAY, END_BREAK** (lõi DailyCommand đã có); toàn bộ settings, app catalog, group và báo cáo vẫn nằm roadmap M2/M3. Không cho loại chưa có TV processor.
- Mobile tạo canonical v1 command một lần và giữ UUID/issued_at/expires_at/payload/actor mapping khi retry LAN→Cloud. TTL tối đa 120s, clock lệch tương lai tối đa 30s; Rules kiểm tra thời gian server khi ghi. TV xác minh ngày Gregorian/ngày tính quota của TV và validate bằng typed decoder.
- Chỉ nhận từ snapshot server mới (không isFromCache/pending local writes). Trước khi gọi processor, kiểm tra binding/device active và actor quyền mới từ server, không dựa membership cache; nếu mất kết nối/permission denied/revoked thì fail closed. Owner verified được chứng minh khi tạo command, membership admin phải còn active tại thời điểm TV đọc. TV xử lý lại qua local registry; một principal đã mapping có cùng actor ID trên cả LAN/Cloud. Không có cách đảm bảo revoke chặn lệnh đã bắt đầu commit; ghi rõ race và không tự retry stale.
- Receipt do TV ghi sau commit local duy nhất; ứng dụng hiển thị pending khi Firestore chỉ chấp nhận command; applied chỉ từ receipt đã đồng bộ từ server. Nếu gửi lại command doc đã tồn tại, đọc và so canonical actor/content; không sửa doc, không sinh UUID mới tự động. Nếu LAN đã thi hành và gặp fallback, processor trả receipt từ SQLite thay vì grant lần nữa. Nếu Cloud không ghi nhận được receipt, đối chiếu lại với TV; không hứa đã áp dụng.
- Device queue query theo `command.expires_at > cutoff`, giới hạn 50, phân trang có thứ tự xác định, refresh query khi cần; server không bảo đảm clock TV nên processor vẫn tự kiểm tra TTL. Commands/receipts bất biến trong gate A: **chưa có retention/delete hoặc lịch sử đầy đủ**. Không deploy với dữ liệu thật trước khi có luồng xóa, export, dọn bounded command/receipt và kiểm thử replay sau cleanup.
- Không đẩy PIN, dữ liệu video, full app history vào snapshot. SDK Firebase Android/Flutter sẽ nằm lớp CloudTransport tách LAN (chưa thêm SDK hoặc INTERNET vào app). Ưu tiên LAN đã ghép đôi, Cloud chỉ khi opt-in và LAN không khả dụng.

## Quota / vận hành

Heartbeat khoảng 120s khi hoạt động, chậm hơn khi idle; ghi ngay chuyển trạng thái quan trọng có debounce, không mỗi giây. Với giả định 5 TV online 24h, heartbeat đơn thuần = 5 × 720 = 3.600 writes/ngày; 10 TV = 7.200. Chưa tính command, receipt, ảnh hưởng auth/rules reads, reconnect, index/metadata, admin dashboard listeners, reports, hoặc nhiều gia đình dùng chung project. Đơn vị read/write thực tế phải đo trước pilot; không suy ra số TV tối đa chỉ từ phép tính. Dùng listener giới hạn, tạm dừng khi màn admin rời foreground, báo trạng thái stale sau ~5 phút, backoff khi RESOURCE_EXHAUSTED/UNAVAILABLE. Cloud báo unavailable, không ảnh hưởng quota local, không bỏ qua time limit vì Cloud lỗi.

Trước pilot: Security Rules Emulator test và Auth+Firestore SDK Emulator flow đã có (fixture receipt, không phải Android execution); vẫn cần real TV/LAN gate, Auth/Firestore SDK Android & Flutter integration, Google Sign-In thực tế, review abuse/billing giới hạn Spark, App Check khả dụng, retention/delete/export, privacy consent, offline/backoff/reconnect E2E. Không commit project credentials; CI dùng demo project. Không publish app hoặc deploy rules production cho đến khi gate qua.

## Tài liệu chính thức
- https://firebase.google.com/docs/emulator-suite/connect_firestore
- https://firebase.google.com/docs/firestore/security/test-rules-emulator
- https://firebase.google.com/docs/firestore/security/rules-query
- https://firebase.google.com/docs/auth/android/anonymous-auth
- https://firebase.google.com/docs/projects/billing/firebase-pricing-plans
