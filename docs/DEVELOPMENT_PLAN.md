# KẾ HOẠCH PHÁT TRIỂN — NHẮC CON MULTI-TV
**Bản kế hoạch 1.1 — 30/12/2026 — Firebase Spark (chủ dự án đã duyệt)**
**Nguồn kế thừa:** Nhắc Con • YouTube Guard v1.3.2, GitHub `lekkmphi/nhac-con-youtube-guard`, commit `e79e0c26cbd08fc2de36356ca20bd64783e8e82d` (84 tệp đã đối chiếu hash). Giấy phép MIT, tác giả Lê Kim Phi.

## 1. Mục tiêu và nguyên tắc

Tạo dự án độc lập gồm Android TV Agent, Admin Mobile (Android/iOS) và Cloud tùy chọn bằng Firebase Spark. Bố mẹ có thể quản lý nhiều TV từ một điện thoại, dùng đồng thời Wi-Fi nội bộ và Cloud. Không làm gián đoạn chức năng cũ. TV luôn là nơi quyết định thi hành quy tắc và ghi nhận lượng sử dụng; hoạt động không cần tài khoản hoặc Internet ở chế độ độc lập/LAN.

- Giữ mã nguồn gốc, thông báo bản quyền và giấy phép MIT. Không sửa trực tiếp repo upstream.
- Nhắc Con Multi-TV; repo Public `SangVuxx/nhac-con-multi-tv` theo xác nhận của chủ dự án; TV app ID `vn.nhaccon.multitv.tv`.
- Phạm vi v1.0: nhiều TV trong một gia đình, nhiều điện thoại bố mẹ, mỗi TV có hạn mức riêng; nhóm TV và áp lịch chung. Hạn mức chung cho một trẻ trên nhiều TV đồng thời là tính năng mở rộng vì cần cơ chế ngân sách phân tán khi offline.
- Không mở cổng từ Internet vào TV; không dùng ADB như đường quản lý vận hành hằng ngày.
- Không thu thập video, màn hình, âm thanh, lịch sử tìm kiếm hoặc dữ liệu cá nhân không cần thiết. Cloud là tùy chọn, chỉ đồng bộ dữ liệu khi bố mẹ ghép nối và đồng ý.
- Không tự thay đổi quyền, lịch, gỡ ứng dụng cũ hoặc triển khai có chi phí trước khi được phê duyệt.

## 2. Ma trận giữ tính năng từ bản TV gốc

| Nhóm | Yêu cầu phải giữ | Điều kiện nghiệm thu |
|---|---|---|
| Hạn mức | Mặc định 90 phút/ngày; 15–360 phút bước 15; 0 = không giới hạn; lịch 7 ngày; ngày lễ hôm nay/dài ngày | So sánh hành vi bản gốc, ngày mới, thay đổi giờ |
| Khung giờ | Giờ ngủ 21:00–07:00, trưa 12:00–13:30, học tối 19:00–20:30; mặc định chưa bật; chỉnh 15 phút; qua nửa đêm; bỏ qua ngày lễ | Kiểm thử biên, trùng giờ và qua ngày |
| Quy tắc | Ưu tiên tạm khóa > khung giờ cấm > hết hạn mức > nghỉ mắt; thứ tự khung ngủ > học tối > trưa | Không phá ưu tiên khi nhận lệnh từ Mobile |
| Nghỉ mắt | 15/30/45/60 phút, nghỉ 1/3/5/10 phút, bật/tắt, kết thúc sớm có xác thực | Đếm đúng và không gia hạn nhầm |
| App | YouTube, Kids, Music mặc định; chọn app phù hợp đã cài; chung hạn mức; loại trừ app hệ thống quan trọng | Không khóa Home, Settings, app quản lý |
| Tính giờ | Chỉ tính khi màn hình tương tác và app được chọn ở foreground, gồm khi duyệt/pause; dừng ở Home/app khác | Kiểm tra chuyển app, màn hình tắt, ngày mới |
| Giao diện | Dashboard, đồng hồ góc tùy vị trí/cỡ/độ mờ, hiện dưới 10 phút tùy chọn; remote và tiếng Việt | So sánh trên TV độ phân giải phổ biến |
| Nhắc | Nhắc trước 3/5/10 phút hoặc tắt; ẩn 3/5/8/10 giây; 10 lời nhắc, 7 lời hết giờ không lặp trong vòng | Giữ nội dung và tùy chọn gốc |
| Khóa | Màn khóa; khóa rồi Home 10 giây nếu tắt tự khóa màn hình; chỉ nhắc nhẹ; tự khóa màn hình 30/60 giây nếu có quyền; fallback Home | Xác minh ưu tiên timer và khôi phục âm thanh |
| Bố mẹ | PIN động 4 số ba quy luật; ân hạn 0/10/20 giây; khóa thử lại 30 giây sau 3/5 lần sai; grant 15/30/60 phút hoặc cả ngày | Không cấp quyền chỉ bằng đăng nhập Mobile chưa ghép nối |
| Hệ thống | Tạm khóa ngày, reset lượt xem giữ nguyên thưởng/lịch/quy tắc khác; kiểm tra quyền; gỡ an toàn có xác nhận | Reset đúng ngày kể cả mở hộp xác nhận qua nửa đêm |
| Offline | Foreground service, BootReceiver, dữ liệu lưu cục bộ, không bắt buộc Cloud | Tắt Internet/server, khởi động lại, dùng bình thường |

Định nghĩa giữ tính năng: không bỏ hoặc làm thay đổi hành vi của các lựa chọn cũ trừ khi có thay đổi đã duyệt. Nhãn giao diện sửa nếu cần để phản ánh nhiều app thay vì chỉ YouTube. 26 bài unit test hiện có là điểm xuất phát, chưa phải kết quả kiểm thử của phiên bản mới. Mã PIN động cũ giữ như tùy chọn vì dễ đoán; đề xuất bổ sung PIN riêng (lưu an toàn) và bước xác nhận TV khi ghép nối. Không coi PIN động là bí mật xác thực mạng.

## 3. Kiến trúc và cấu trúc dự án

```
nhac-con-multi-tv/
  apps/tv-android/       Kotlin + XML Views, kế thừa source v1.3.2
  apps/admin-mobile/     Flutter/Dart (Android, iOS)
  services/api/         Tài liệu mở rộng self-host sau v1 (không triển khai v1)
  contracts/            JSON Schema sự kiện/lệnh có version, hợp đồng LAN/Cloud
  infra/firebase/       Firestore Rules, indexes, Emulator Suite, hướng dẫn Spark
  tests/                Contract, integration, E2E, test device
  docs/                 Kiến trúc, threat model, migration, vận hành
  LICENSE               MIT + giữ ghi nhận nguồn
  NOTICE.md
```

TV: tách logic GuardLogic/Schedule thành lớp domain không phụ thuộc mạng. GuardService tiếp tục quan sát foreground, LockActivity/LockPanel và PauseAudio giữ xử lý gốc. Thêm các lớp PolicyRepository, DeviceIdentity, LocalTransport, CloudTransport, CommandProcessor, EventOutbox. Đề xuất chuyển dữ liệu cần cam kết đồng thời sang SQLite/Room có migration hoặc một kho transactional tương đương; đảm bảo cấu hình, đếm thời gian, lệnh đã áp dụng, phiên bản và outbox không mâu thuẫn khi mất điện. Chọn chính xác trong pha baseline, không thay storage hàng loạt trước khi có regression test.

Admin: các màn hình tổng quan, thiết bị, ghép nối, chi tiết TV, lịch, ứng dụng, báo cáo, cấu hình/kết nối và quyền quản trị. Giao diện chỉ hiện thành công khi có xác nhận đã thi hành của TV. Trạng thái online phải kèm thời điểm cuối cùng; không coi TV mất kết nối chắc chắn là đã tắt.

Cloud v1: Firebase Authentication + Cloud Firestore trực tiếp qua SDK client TLS; quy tắc phân quyền default-deny và thử với Emulator Suite. Không cần VPS, FastAPI, PostgreSQL, Cloud Run, Cloud Functions, dịch vụ định kỳ trả phí hoặc khóa service account trong client. Mặc định Spark, không liên kết Billing; không chuyển Blaze nếu chưa duyệt. Tách CloudTransport khỏi LocalTransport để có thể thêm backend self-host sau v1. Dung lượng, đọc, ghi, băng thông phải được theo dõi; không coi quota là cam kết SLA. Xem [kiến trúc Firebase](FIREBASE_SPARK.md).

## 4. LAN và Cloud

### LAN-only
1. Bố mẹ vào mục ghép nối trên TV sau khi xác thực local.
2. TV tạo phiên ghép nối ngắn hạn, hiển thị QR/mã. Mobile tìm TV qua mDNS/NSD (nếu mạng cho phép), hoặc nhập IP và quét QR khi discovery không hoạt động.
3. QR chứa định danh, token ngẫu nhiên dùng một lần, fingerprint/khóa công khai; màn TV yêu cầu bố mẹ xác nhận thiết bị. Mã ngắn cần giao thức bắt tay chống đoán (ví dụ PAKE) hoặc xác nhận fingerprint, không dùng mã ngắn đơn thuần bảo vệ HTTP.
4. Thiết lập khóa/credential riêng cho điện thoại và TV, truyền có mã hóa và kiểm tra danh tính. Cache các TV đã ghép nối vào kho bảo mật điện thoại.
5. Mobile yêu cầu snapshot và gửi lệnh trực tiếp. TV xác thực từng lệnh. Không quảng bá PIN, dữ liệu sử dụng hay token lên discovery.
6. Tên thiết bị, IP có thể đổi; ID bền vững và khóa mới là định danh. Giới hạn truy cập cổng LAN; không tự port-forward. TV có thể tắt LAN management, thu hồi admin tại TV.

### Cloud (Firebase Spark)
1. Bố mẹ đăng ký/đăng nhập bằng email đã xác minh hoặc Google; owner tạo gia đình, bổ sung/thu hồi quyền admin theo UID đã xác minh.
2. TV dùng Firebase Auth anonymous riêng (không dùng tài khoản bố mẹ). Sau ghép nối LAN có xác thực và người đứng trước TV xác nhận, trao đổi UID/UUID; owner tạo lời mời ngắn hạn, TV tự xác nhận bằng batch enrollment có kiểm tra Rules. Không coi UID, tên hoặc code ngắn là bằng chứng sở hữu TV.
3. TV chỉ kết nối ra Firebase qua TLS; không mở WAN port. Duy trì trạng thái tổng hợp, timestamp server, revision/ngày; không gửi dữ liệu thô hoặc token LAN lên Firestore.
4. Parent gửi command bất biến có creator UID xác thực, UUID, TTL và mục tiêu. Firestore Rules giới hạn đúng gia đình/TV và schema được hỗ trợ. TV kiểm tra lại thông tin server mới, membership/thu hồi và quyền local, TTL/ngày/revision trước khi chạy; receipt chỉ do TV tạo sau commit local.
5. LAN/Cloud dùng cùng `device_id`, `command_id`, fingerprint và actor nội bộ đã được liên kết an toàn với Firebase UID. Cấm tạo actor từ trường tùy ý chưa xác thực. Cloud chỉ kích hoạt khi liên kết qua local pairing đã xác minh.
6. Nếu mất Internet/hết quota, TV tự thực hiện lịch và LAN vẫn hoạt động. Không thực thi lệnh từ cache/offline; lấy lại command còn hạn và kiểm tra quyền mới khi reconnect. Không hứa online tức thời/không bị giới hạn nền Android.

### Lựa chọn đường truyền
- Mobile ưu tiên LAN đã xác thực đang khả dụng, rồi Cloud nếu đã đăng ký. Cho phép chỉ LAN.
- Một thao tác sinh một command_id, giữ nguyên khi fallback để tránh cộng giờ hai lần. TV trả acknowledgement thực tế. Lệnh timeout hiển thị chưa xác định, truy vấn receipt trước khi gửi thao tác mới.
- Khi mạng cô lập client hoặc không cùng subnet, discovery có thể thất bại. Hiện trợ giúp nhập IP hoặc dùng Cloud, không hứa LAN luôn khả dụng.
- Không thể wake TV đã tắt hẳn hoặc xác nhận TV hoạt động khi không có kết nối. Device Admin/factory settings khác nhau theo hãng; khóa màn hình không bảo đảm tắt nguồn vật lý.

## 5. Hợp đồng dữ liệu và an toàn đồng bộ

Mô hình: Family, User, Membership, ParentController, TVDevice, PairingSession, DevicePolicy, DailyUsage, AppUsageEvent (bổ sung), UsageSnapshot, Command, CommandReceipt, AuditEvent.

Lệnh chuẩn hóa:
```
command_id (UUID), device_id, actor_id, issued_at, expires_at,
expected_policy_revision, target_local_date (cho thao tác theo ngày),
type, payload, schema_version
```

Những lệnh v1: GET_STATUS, GET_APPS, UPDATE_POLICY, GRANT_MINUTES, FREE_TODAY, SET_MANUAL_LOCK, RESET_TODAY, END_BREAK, SET_APP_ENABLED, SHOW_REMINDER (nếu có UI rõ ràng), REVOKE_CONTROLLER. Không tạo lệnh shell tùy ý hay cấp hệ thống từ xa. Giá trị grant đúng danh sách gốc; reset có xác nhận; mở khóa tạm khóa không bỏ qua quy tắc khác.

- TV là nguồn chuẩn của state và policy_revision; cập nhật local từ remote TV cũng tăng revision. Mỗi cập nhật có compare-and-swap và receipt bền vững. Mismatch trả conflict và yêu cầu tải lại; không dùng last-write-wins cho thao tác ảnh hưởng hạn mức.
- Ngày tính quota theo giờ TV/local date. Lệnh có ngày đích nên yêu cầu lại nếu đã qua ngày hoặc giờ TV sai đáng kể. Phiên đếm sử dụng monotonic time, chia ngày dựa local time như baseline.
- Lệnh cấp giờ/reset là operation idempotent; journal đảm bảo restart/fallback không thực thi lại; kiểm soát actor, quyền và TTL. Lệnh ngắn như khóa/gia hạn chỉ chạy trong thời hạn được quy định, không tự gửi lệnh cũ ngày hôm sau.
- TV gửi sự kiện bằng event_id/sequence bền vững; ghi nhận Cloud theo unique key device_id + event_id. Đồng bộ Firestore retry an toàn, Mobile nhận snapshot có timestamp/revision; không ghi lại trạng thái đếm mỗi giây.
- Multi-TV là từng TV độc lập. Một thao tác nhóm tạo lệnh con theo từng TV, hiện kết quả từng thiết bị; không giả vờ giao dịch all-or-nothing qua mạng.
- Cloud lưu lượng sử dụng tổng hợp theo ngày/app khi được đồng ý; không ghi nhận nội dung video. Đề xuất 90 ngày dữ liệu tổng hợp theo ngày khi có cơ chế dọn dữ liệu miễn phí, xóa và export đã kiểm thử; không dùng Firestore TTL trả phí. Chưa đưa lịch sử chi tiết lên cloud nếu chưa có retention/delete an toàn.
- Mốc kỹ thuật ban đầu: heartbeat khoảng 120 giây khi GuardService hoạt động, giảm khi idle, ghi ngay thay đổi quan trọng có chống ghi dồn; trạng thái stale khoảng 5 phút (tinh chỉnh theo thiết bị và quota), số liệu mới nhất ghi rõ timestamp. Mục tiêu lệnh LAN p95 dưới 2 giây, Cloud p95 dưới 5 giây trong môi trường mạng kiểm thử ổn định; chưa là cam kết ngoài thực tế.

## 6. Bảo mật, quyền riêng tư và chống lỗi

- Firebase Authentication quản lý token/refresh; chỉ tài khoản phụ huynh đã xác minh và TV anonymous có UID riêng. Không lưu mật khẩu/service-account trong ứng dụng. Cache thông tin nhạy cảm trên Mobile/TV bằng kho bảo mật; kiểm tra revoke live khi nhận command. App Check là lớp bổ sung nếu SDK/TV hỗ trợ, không thay Rules/role.
- Firestore SDK TLS và LAN management xác thực, mã hóa, chống replay; scope theo family/device/controller; kiểm tra quyền ở Rules lẫn TV. Pairing mã một lần, hết hạn, giới hạn thử, xác nhận người đứng trước TV.
- Không dựa vào giờ TV làm khóa mạng. Bổ sung PIN cố định cục bộ tùy chọn và rate limit; bảo vệ mở cài đặt, pairing, đổi PIN, reset. Nếu legacy PIN bật, giải thích hạn chế.
- Owner có thể thu hồi điện thoại, hủy ghép nối và xóa thiết bị. Thu hồi cloud chặn các truy cập/lệnh mới tại Rules; TV phải xác minh lại từ server, nhưng không hứa thu hồi tức thì lệnh đã bắt đầu commit; với LAN-only còn offline phải thu hồi trên TV hoặc đồng bộ danh sách thu hồi lúc thiết bị kết nối, không hứa chặn tức thì khi cô lập.
- Tách secrets theo môi trường, không commit mật khẩu/keystore/refresh token. Log không chứa mã ghép nối, token, PIN, nội dung video. Audit actor, action, device, kết quả, thời điểm.
- Dữ liệu offline/Cloud không trộn giữa gia đình. Export/restore cục bộ có kiểm thử và xóa dữ liệu Cloud có phân quyền; không dùng Firestore backup/PITR trả phí trong Spark. Xóa tài khoản/ngừng Cloud không xóa lịch local ngoài ý muốn.
- Các giới hạn Android hiện hành (overlay, usage stats, foreground service, boot, lockNow, hạn chế background) phải kiểm tra trên emulator và thiết bị thật; không giả định chống gỡ tuyệt đối. Android TV vẫn có thể bị force-stop, thu hồi quyền hoặc hệ thống giới hạn.
- Nâng cấp không đè bản tác giả với package mới; nếu muốn nhập dữ liệu cũ thì thiết kế export/import người dùng tự thao tác, chỉ áp dụng nếu có đường xuất dữ liệu hợp lệ. Không yêu cầu root hay truy cập sandbox ứng dụng khác.
- Quyền mạng mới chỉ bật phục vụ LAN/Cloud; nếu người dùng chọn hoàn toàn offline, các dịch vụ mạng tắt.

## 7. Roadmap và điều kiện qua cổng (gated release)

| Mốc | Công việc | Điều kiện hoàn tất |
|---|---|---|
| M0 – Baseline (0.1.0) | Repo độc lập, MIT/NOTICE, build toolchain, chạy 26 test gốc, lưu APK baseline và checklist chức năng | Build Android TV + lint + unit tests đạt; tự cài/test trên TV hoặc emulator có hỗ trợ, ghi giới hạn |
| M1 – LAN (0.2.0) | Tách kho dữ liệu/command processor, ID và pairing, LAN discovery, kết nối mã hóa, Mobile Android danh sách/chi tiết TV/khóa/gia hạn/lịch | Hai TV và một điện thoại, mất Internet vẫn quản lý; thử giả mạo/ghép nối sai, retry không cộng trùng; không phá baseline |
| M2 – Full settings & multi-TV (0.3.0) | Toàn bộ cấu hình TV, app catalog, nhóm TV, thao tác hàng loạt, nhiều controller, báo cáo local, iOS build kiểm thử khi có môi trường | Kiểm tra tất cả tính năng tương đương remote TV, conflict policy, từng TV có quota độc lập |
| M3 – Cloud beta (0.4.0) | Firebase Spark Auth, Firestore Rules, enrollment, command/receipt, audit, tổng hợp báo cáo, export/xóa, quota; FCM chỉ khi có kiến trúc gửi an toàn không phí | Firestore Emulator + Firebase project Spark thử nghiệm, E2E điện thoại mạng khác, phân quyền, mất Cloud/hết quota không ảnh hưởng LAN, không mất/nhân đôi command |
| M4 – Hardening (0.9.0) | Mạng chập chờn, qua ngày, reboot, restore; kiểm thử real TV/Mobile; security checklist; hướng dẫn cài, changelog; đóng gói | Không còn lỗi nghiêm trọng; test matrix có bằng chứng, checkpoint và rollback |
| M5 – Release (1.0.0) | Ký APK, phân phối Mobile Android; iOS qua kênh được cấp quyền phù hợp; Cloud deploy nếu duyệt; vận hành/monitoring | Chủ dự án nghiệm thu; bản release gắn commit và checksum; tài liệu, backup/restore, danh sách hạn chế thiết bị |

Ước lượng định hướng 7–10 tuần phát triển/kiểm thử với nguồn lực ổn định và thiết bị sẵn sàng (M0 0,5–1; M1 1,5–2; M2 1–2; M3 2–3; M4/M5 1,5–2 tuần). Không phải cam kết lịch hay chi phí; cần hiệu chỉnh sau baseline.

## 8. Backlog giao việc

| ID | Ưu tiên | Task | Phụ thuộc | Nghiệm thu |
|---|---|---|---|---|
| TV-01 | P0 | Snapshot upstream và regression suite, thay namespace/app ID độc lập | Repo được duyệt | Build + tests + giữ attribution |
| TV-02 | P0 | Kho trạng thái/version, migration và domain commands | TV-01 | Atomic, bền sau reboot; chức năng cũ giữ |
| TV-03 | P0 | TV pairing/keys/credential revoke | TV-02 | Pair xác nhận, mã hết hạn, test giả mạo |
| TV-04 | P0 | LAN endpoint mã hóa, discovery và snapshot | TV-03 | Mobile không Cloud vẫn điều khiển |
| MOB-01 | P0 | App Flutter, dashboard nhiều TV, cache secure storage | Contract | Layout responsive, build Android |
| MOB-02 | P0 | Ghép nối LAN và điều khiển tức thời | TV-04, MOB-01 | ACK/pending/offline, fallback/manual discovery |
| MOB-03 | P0 | Editor toàn bộ settings, app catalog, lịch, group | MOB-02 | Parity matrix, conflict UI |
| TV-05 | P1 | App usage events, reporting, local reminder command | TV-02 | Tổng thống kê khớp usage, opt-in |
| API-01 | P0 | Firebase Auth, schema Firestore, default-deny Rules và tenancy | Contract | Emulator test, isolate gia đình, Spark không Billing |
| API-02 | P0 | Firebase enrollment dựa local pairing, command/receipt SDK transport và durable dedupe | API-01, TV-03, TV-02 | TV UID riêng, TTL, verify server, reconnect/fallback |
| API-03 | P1 | Đồng bộ báo cáo tổng hợp, audit, xóa/export (FCM tùy chọn) | API-02, TV-05 | No duplicates, quota, retention/xóa không phí |
| MOB-04 | P0 | Cloud login, dual transport, same device identity | API-02, MOB-02 | LAN/Cloud fallback cùng command_id |
| MOB-05 | P1 | Biểu đồ dashboard, báo cáo, quản trị thành viên | API-03, MOB-03 | Ngày/tuần/tháng, vai trò và revoke |
| QA-01 | P0 | Contract tests, regression, network/fault/security tests | xuyên suốt | CI green đúng commit, test chứng cứ |
| OPS-01 | P0 | Emulator/CI, cấu hình Firebase Spark, tài liệu quota, export/restore, xóa | API-01 | Test biệt lập, cấu hình Firestore đúng project, không secrets/billing |
| QA-02 | P0 | Real-device matrix, tuyên bố compatibility, pilot | M1–M4 | Hai TV thật nếu có; Mobile Android/iOS theo khả năng |
| REL-01 | P0 | Release signing, cài đặt, migration/rollback, nghiệm thu | QA-02, OPS-01 | APK/Cloud/Mobile release đã duyệt |

P0 là điều kiện chặn release tương ứng, P1 triển khai v1 tùy độ sẵn sàng. Push notification và iOS distribution cần xác thực quyền/tài khoản và môi trường; nếu thiếu ghi rõ chưa nghiệm thu, không giả định đã hoàn chỉnh. Không đưa iOS production ra thị trường trước khi có quy trình ký/phân phối phù hợp.

## 9. Kiểm thử bắt buộc

- Unit: 26 test cũ, thêm command idempotency, revision, date targeting, giới hạn kết nối, actor và permissions. Test app selection safety, reset qua nửa đêm, khóa theo priority, countdown, PIN, expiry, holiday.
- Contract: JSON version, validation, lỗi, backward compatibility, ACK. Từ chối payload không hợp lệ, overflow, sai device_id.
- Integration: Firebase Emulator Suite thực, Rules/Auth context, schema, quota/fault simulation, restart, retry/outbox không trùng. Pilot project Spark riêng sau khi có cấu hình và kiểm thử; không dùng credentials production trong CI.
- E2E: hai TV trên LAN không WAN; điện thoại mạng di động/khác Wi-Fi qua Cloud; LAN/Cloud đồng thời; hai bố mẹ cùng sửa; mất mạng giữa grant và ACK; cloud off; TV reboot giữa giao dịch; TV sai ngày; chuyển ca nửa đêm.
- Security: unauthorized LAN request, pairing brute-force, token replay, hết hạn, family isolation, revoke; không mở WAN port hay ghi bí mật/log nhạy cảm.
- TV thực: overlay, usage access, âm thanh, khóa khi HOME/Back, Device Admin có/không, remote, thay đổi ngày giờ, foreground/boot trên các phiên bản và thiết bị sẵn có. Android 6 (minSDK baseline) đến phiên bản mục tiêu: báo chính xác phạm vi đã test, không cam kết mọi mẫu TV.
- Mobile: Android và iOS, quyền mạng nội bộ, đổi Wi-Fi/IP, mạng khác, UI khi offline/stale, background/reconnect.
- Hiệu suất: không tăng đáng kể CPU/RAM/tiêu thụ mạng trong nền; đo thực tế thay vì định lượng không có baseline.
- Điều kiện release: không lỗi P0/P1 chưa có quyết định; CI pass đúng commit, không lộ secret; chứng cứ test; chủ dự án duyệt. Duy trì bản ổn định trước đó để rollback.

## 10. Quản lý dự án và phê duyệt

Repo tách riêng, nhánh main được bảo vệ nếu thiết lập khả dụng; phát triển qua feature branches/PR. Các PR nhỏ có test và mô tả; review độc lập (nếu có hai AI hoặc người review) không tự bỏ cổng release. Mỗi mốc có checklist, changelog, issue/blocker, commit hash, APK/test report. Có thể sử dụng nhánh release/approved chỉ sau khi chủ dự án nghiệm thu.

Những quyết định cần chủ dự án chốt trước khi có tác động:
1. Tên chính thức, chủ sở hữu GitHub và repo mới (Public đã được duyệt), package/application ID và quyền cho phép tạo repository/PR.
2. Mặc định quota riêng TV như phạm vi v1 hay cần ngân sách chung nhiều TV (scope bổ sung); các trường hợp bố/mẹ, số lượng thiết bị mục tiêu.
3. Firebase Spark đã duyệt; cần chủ dự án tạo project và chốt vị trí dữ liệu trước khi tạo Firestore (vị trí DB khó đổi). Không mở Billing/tài nguyên tính phí, không triển khai production trước gate.
4. Thiết bị Android TV và điện thoại Android/iOS để kiểm thử; có nguồn lực build/ký iOS và TV hay không.
5. Chính sách lưu lịch sử, bảo mật/PIN, sao lưu; quyết định phân phối bản mới và cách chuyển từ app cũ. Không xóa/cài đè bản gốc trái phép.

Quyết định đã duyệt: repo Public, giữ hạn mức riêng TV, nhóm áp lịch chung, LAN hoạt động độc lập, Firebase Spark opt-in. Có thể chuẩn bị Rules/emulator song song với LAN; không bật runtime Cloud trước gate persistence và pairing đã xác thực.

## 11. Tiêu chí hoàn thành dự án

Bố mẹ có thể ghép nối ít nhất hai TV, dùng Mobile cấu hình đầy đủ, khóa/gia hạn an toàn, xem trạng thái/báo cáo có nguồn xác thực, quản lý qua LAN khi mất Internet và qua Cloud khi ở xa. TV không phụ thuộc máy chủ để thi hành lịch. Không nhân đôi grant khi fallback, không rò rỉ gia đình, không ghi đè cấu hình đồng thời âm thầm. Có bản APK độc lập, Mobile build, Cloud triển khai được, tài liệu, kiểm thử thực tế, ghi nhận MIT và đường lui.

**Trạng thái:** repo độc lập và CI TV đã tồn tại; xem [trạng thái triển khai](IMPLEMENTATION_STATUS.md). Bản kế hoạch 1.1 thay hạ tầng FastAPI/PostgreSQL bằng Firebase Spark cho v1, giữ nguyên ma trận tính năng và tiêu chí hoàn thành. Đây chưa phải bản phát hành.
