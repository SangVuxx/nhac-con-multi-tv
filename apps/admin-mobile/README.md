# Nhắc Con Admin Mobile

Giai đoạn LAN sẽ tạo Flutter app Android/iOS tại đây. Chưa có bản Mobile thực thi; không tuyên bố quản lý TV cho đến khi pairing, mã hóa, xác thực và acknowledgement từ TV được kiểm thử.

Cloud opt-in dùng Firebase Auth (email đã xác minh/Google) và Firestore qua adapter
riêng; LAN không cần tài khoản. Phải lấy snapshot mới và hiển thị trạng thái
pending/applied/rejected/expired từ receipt, không đánh dấu thành công vì đã ghi
document. Xem [hợp đồng Spark](../../docs/FIREBASE_SPARK.md).
