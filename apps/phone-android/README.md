# Nhắc Con Phone — v0.3.0 local pilot

Android 8.0+ (API 26) · package `vn.nhaccon.multitv.phone.pilot`. Không thay đổi app TV hay Admin v0.2. Đây là pilot nội bộ, chưa có điều khiển từ xa; cài trên điện thoại người dùng với sự đồng ý của họ.

## Tính năng
- Quét app có icon mở từ launcher, gợi ý theo category Android và danh mục package ID game/mạng xã hội/video, không cần dịch vụ bên ngoài. App không xác định được có thể phân loại thủ công. Người dùng xác nhận đề xuất; app mới không tự khóa.
- Mặc định nhóm game 60 phút, mạng xã hội 45 phút, video giải trí 60 phút/ngày; cấu hình 0–1440, 0 = không có giờ. Tùy chỉnh giới hạn riêng từng app (tối đa 100 app xác nhận), áp dụng đồng thời với giới hạn nhóm. Đổi hạn mức không xóa thời lượng.
- Tổng quan, danh sách app, báo cáo theo nhóm/app trong 7 ngày địa phương. Chỉ đo app được xác nhận trong bộ đếm foreground khi màn hình mở và không khóa. Tick 2 giây gần đúng, không phục dựng lịch sử, không tính thời gian khi bảng nhắc đã chặn. Xóa dữ liệu các ngày trước không reset hôm nay.
- Hết hạn mức: bảng nhắc che app được xác nhận; chuyển Home để dùng app khác. Luôn cho phép dừng dịch vụ trong app/thông báo hoặc thu hồi quyền. Loại trừ launcher, hệ thống, ứng dụng gọi/SMS mặc định và ứng dụng có intent gọi/SMS; các app giải trí hệ thống chỉ được xét nếu package trong danh mục. Không chống gỡ, không tự chạy sau reboot.
- Không INTERNET, không QUERY_ALL_PACKAGES, không Accessibility, không thu nội dung, tin nhắn, vị trí. Dữ liệu riêng trên thiết bị, không backup tự động. Cần Usage Access, overlay, thông báo và sự đồng ý rõ ràng để khởi chạy dịch vụ.

## Build / test
Từ root repository, JDK 17, SDK 35:
```sh
./apps/tv-android/gradlew -p apps/phone-android testDebugUnitTest lintDebug assembleDebug
./apps/tv-android/gradlew -p apps/phone-android connectedDebugAndroidTest
```
APK debug: `apps/phone-android/app/build/outputs/apk/debug/app-debug.apk`; hoặc PR → Checks → Phone pilot APK → Artifacts. Debug signer thay đổi theo lần build; cần khóa ký ổn định cho bản phát hành. Không công khai khóa ký.

## Nghiệm thu trên điện thoại thật
1. Cài APK, mở Overview/Tổng quan; xem tất cả quyền và thông báo. Không bật app khác có chức năng chặn đồng thời.
2. Ứng dụng → Quét lại → xác nhận 2 game, 1 mạng xã hội, kiểm tra app không rõ category và app thiết yếu.
3. Đặt game 1 phút, mạng xã hội 2 phút; chọn giới hạn riêng một game nhỏ hơn nhóm. Bắt đầu giới hạn và đồng ý thông báo.
4. Dùng game A ~30 giây, game B ~30 giây, đối chiếu nhóm hết hạn; thử thao tác Home và chuyển sang app thiết yếu. Mạng xã hội vẫn có quỹ độc lập. App không xác nhận không bị tính hoặc chặn.
5. Kiểm tra tắt màn hình, chuyển app nhanh, chia đôi màn hình, rút quyền, dừng thông báo, reboot, đổi ngày, giới hạn thay đổi, lịch sử hôm nay vẫn giữ; thử nhiều hãng/OEM. Không tuyên bố vượt qua check này cho đến khi có bằng chứng.
6. Thống kê → kiểm tra từng ngày; xóa ngày trước không reset hôm nay. Thu hồi quyền / dừng khi kết thúc thử.

## Giới hạn rõ ràng
Độ trễ 2 giây trở lên; Android có thể lọc danh sách app, ghi event trễ, hạn chế overlay hoặc dừng service. Multi-window/PiP, web game trong trình duyệt, video ngắn bên trong app khác và thay đổi đồng hồ không được xác định chính xác. Không bảo đảm chặn 100% hoặc chống vô hiệu hóa bởi người dùng. Không khóa toàn bộ điện thoại, không mở quyền Dev Owner/Accessibility. Hạn mức do người dùng thiết lập trên máy, chưa có PIN quản trị, lịch ngủ, cấp thêm giờ từ xa hay Firebase.

## Tiếp theo – v0.4
Dùng chung Admin với TV, nhận diện loại thiết bị, ghép nối QR có xác minh TLS và consent, đọc thống kê nhóm/app, cập nhật policy có ACK, xử lý ngắt phiên và chống replay. Hạn mức riêng theo thiết bị, có thể thiết lập PIN quản trị phù hợp nhưng luôn có cách dừng minh bạch. Firebase Spark là giai đoạn sau khi LAN được nghiệm thu. Không dùng credential thật/test fixture public.

## v0.4 LAN extension
The v0.3 no-network statements above apply only to v0.3. v0.4 adds INTERNET and ACCESS_NETWORK_STATE solely for explicit LAN TLS pairing. Start local monitoring, then Tổng quan → Admin qua Wi-Fi → Ghép nối, approve and scan using Admin v0.4 on the same private Wi-Fi. Phone shows session state in app and notification. Sessions use certificates/tokens only in RAM, max 60 minutes; stop monitoring, stop session, or change network revokes access. Never expose ports or share QR images. Reports and group limits only; no remote enrollment of new apps and no cloud traffic. Read docs/PHONE_ROADMAP.md for scope and test gates.
