# Nhắc Con Phone – phát triển mở rộng giám sát thời lượng tự nguyện

Chủ dự án yêu cầu nhận diện game, mạng xã hội phổ biến ở Việt Nam và hạn mức ngày riêng. Ứng dụng Phone chạy trên điện thoại Android của thành viên đồng ý tham gia; Admin hiện tại sẽ quản lý TV + Phone ở bản tiếp theo. Không làm thay đổi cơ chế TV đang nghiệm thu.

| Giai đoạn | Phạm vi | Điều kiện chuyển giai đoạn |
|---|---|---|
| v0.3 local pilot | Phân loại, duyệt app, quỹ ngày theo nhóm/cá thể, báo cáo, bảng nhắc offline | Test unit, Android SDK build/lint, emulator, nghiệm thu thiết bị thật |
| v0.4 LAN Admin | Thêm loại thiết bị Phone; QR theo phiên, TLS pin, policy/version, ACK, báo cáo, giao diện thống nhất; lịch ngày/giờ và cấp thêm giờ | Test phân quyền, replay, quyền bị rút, tương thích TV v0.2, kiểm thử 2 điện thoại |
| v0.5 Cloud opt-in | Firebase Spark, Auth và Rules giới hạn household/device, tổng thời lượng tối thiểu cần thiết; local vẫn thực thi không mạng | Review Rules/emulator, quota/free tier, nghiệm thu cloud thực tế |

Ngày giới hạn tính theo ngày địa phương của thiết bị; mỗi thiết bị và nhóm độc lập. Không thu nội dung cá nhân. Không mặc định chặn ứng dụng chưa xác nhận. Không tự bật giám sát, không khóa app thiết yếu, không thiết kế chạy ẩn/anti-uninstall. Bản v0.3 là local pilot, không gọi là quản lý từ xa.

Hợp đồng dự kiến cho v0.4 (chưa phải runtime): deviceKind=phone, capabilities (read_usage, edit_group_limits, edit_app_rules), policy revision, báo cáo 7 ngày; các mutation có command ID + expected revision, ACK từ agent và replay protection. Không tái sử dụng các lệnh riêng của TV làm thay thế giới hạn nhóm Phone. Mã hóa dữ liệu trên đường truyền và xác nhận ghép nối tại Phone. Không đồng bộ toàn bộ danh sách app chưa duyệt.
