# Cài và kiểm thử Nhắc Con Multi-TV – LAN Pilot
Bản APK phát triển, không phải v1.0. TV Android/Google TV 6+ (API 23), điện thoại Android 6+; chưa hỗ trợ Samsung Tizen, LG webOS hoặc iOS. Không có cấu hình Firebase thật trong hai APK.

## Tải
Trong Pull Request Pilot, mở Checks → Installable LAN pilot APKs → Artifacts, tải hai ZIP, giải nén thành nhac-con-tv.apk và nhac-con-admin.apk. Chỉ dùng artifact của lần chạy đúng commit đã kiểm tra chữ ký. Chữ ký debug; lần build sau có thể khác, cần gỡ bản Pilot trước khi cài mới (mất dữ liệu Pilot). TV có package .pilot và dữ liệu độc lập. Không chạy hai dịch vụ guard đồng thời.

## Cài
- TV: sao chép APK vào USB hoặc chuyển file qua LAN từ điện thoại. Mở trình quản lý tệp trên TV, cho phép cài ứng dụng từ nguồn này khi Android hỏi, rồi cài. Không cấp quyền cho app tải từ nguồn không đáng tin.
- Mở TV Pilot, thiết lập quyền theo hướng dẫn trong app (Truy cập dữ liệu sử dụng, hiển thị trên ứng dụng khác, thông báo khi cần). Chống gỡ chỉ tùy TV; không bật chống gỡ trong đợt thử nghiệm nếu muốn dễ gỡ.
- Điện thoại Android: mở APK, cho phép cài từ nguồn này tạm thời và cài; cấp camera khi quét QR. Sau khi cài có thể tắt lại quyền cài nguồn ngoài.

## Ghép nối và test
1. Cùng Wi-Fi/LAN riêng, IPv4 cùng subnet, không guest Wi-Fi cách ly thiết bị, không VPN. TV bật giờ tự động.
2. Trên TV: Cài đặt → nhập mã phụ huynh theo quy tắc hiện tại → Hệ thống → Admin Mobile · Wi-Fi → Bật phiên thử. Chỉ quét QR của chính TV; không gửi ảnh QR.
3. Trên điện thoại: Thêm TV → quét QR trong 2 phút. QR dùng một lần; Admin xác minh chứng chỉ TLS tạm thời của TV từ QR, sau đó cấp token RAM tối đa 60 phút. Có thể đóng hộp QR, không dừng phiên.
4. Mở YouTube và xem ít phút; làm mới Admin, đối chiếu số đã dùng/còn lại. Thử +15 phút, tạm khóa và bỏ tạm khóa, ghi nhận trạng thái thực. Miễn hạn mức không vô hiệu khung giờ/tạm khóa. Đặt lại hôm nay và kết thúc nghỉ phải được xác nhận.
5. Lặp lại ghép nối TV thứ hai; kiểm tra cộng giờ vào TV A không ảnh hưởng B.
6. Trên TV vào lại Admin Mobile · Wi-Fi → Dừng phiên, xác nhận điện thoại không còn điều khiển được. Phiên cũng tự hết hạn, không khôi phục sau khi TV/điện thoại khởi động lại/ứng dụng bị hệ điều hành dừng. Kết nối lại cần QR mới.
7. Nếu lỗi, gửi model, Android version, bước lỗi và ảnh màn hình không có QR/mã ghép nối hoặc thông tin cá nhân.

## Giới hạn
Chỉ LAN pilot, chưa sử dụng Firebase Spark thật, chưa có lịch nhóm, chỉnh đầy đủ cài đặt từ điện thoại, khám phá/mDNS, ghép nối P-256 lâu dài, lưu credentials an toàn, đồng bộ offline/cloud, kiểm thử đa TV vật lý hoặc bản phát hành ký chính thức. Không mở port trên router. Phiên bearer ngắn hạn có phạm vi hạn chế; không thay thế thiết kế P-256 dự kiến. Hạn mức mặc định TV Pilot 90 phút thay vì bản debug 2 phút. DB SQLite thử nghiệm dùng chung state/receipt với các điều khiển địa phương; phải đo hiệu năng trên TV thực tế.

## v0.2.0 – Dashboard và thống kê sử dụng
- Admin có Tổng quan, Thống kê và Thiết bị; chọn từng TV, xem hạn mức, đồng bộ tự động 20 giây khi Admin mở, điều khiển nhanh.
- TV có báo cáo 7 ngày địa phương, thời gian được ghi nhận trên từng ứng dụng đã chọn quản lý. Chỉ ghi thời lượng các khoảng đang được bộ đếm GuardService tính; không thu URL, nội dung video, lịch sử tìm kiếm hoặc ứng dụng ngoài danh sách quản lý. Không suy diễn tổng thời gian bật TV.
- Thời lượng được đo theo tick của dịch vụ hiện có và có thể dao động khi chuyển app nhanh. Báo cáo bắt đầu khi cài v0.2.0, không dựng lại lịch sử cũ. Ngày chưa có dữ liệu khác ngày 0 phút. Báo cáo lưu trên TV, tự dọn dữ liệu quá 7 ngày khi dịch vụ hoạt động hoặc khi mở báo cáo, tối đa 40 định danh/ngày; top 10 ứng dụng + nhóm khác giữ nguyên tổng.
- Đặt lại hạn mức hôm nay không xóa báo cáo. Phụ huynh có thể xóa báo cáo tại TV → Cài đặt (Bố mẹ) → Hệ thống → Xóa lịch sử thống kê; không thay đổi hạn mức.
- Admin v0.2.0 vẫn điều khiển TV Pilot cũ, nhưng biểu đồ yêu cầu APK TV v0.2.0. Kiểm thử: mở một app đã chọn trên Ace 2 khoảng 1–2 phút, đổi sang app thứ hai, xem biểu đồ trên Vivo X200 Pro; so sánh tổng với từng app; đặt lại hạn mức và kiểm tra lịch sử vẫn còn.
- APK dùng khóa debug trên máy CI; nếu Android từ chối cập nhật vì khác chữ ký, không tự gỡ bản cũ. Gỡ bản Pilot làm mất cấu hình/dữ liệu thử nghiệm và phải ghép nối lại.
