# KẾ HOẠCH PHÁT TRIỂN DỰ ÁN CAMPUSSHARE (LỘ TRÌNH TOÀN DIỆN 15 GIAI ĐOẠN)

Dự án: **CampusShare** — Ứng dụng Chợ Đồ Cũ, Tìm Đồ Thất Lạc & Tìm Nhà Trọ Cho Mọi Người.  
Công nghệ: **100% Android Native (Java + XML ViewBinding)**

---

## 🧭 Lộ Trình Phát Triển Tổng Thể (Roadmap)

```
[ GIAI ĐOẠN 1 - 5: CORE FOUNDATION — ĐÃ HOÀN THÀNH ✅ ]
├── Giai đoạn 1: Tái cấu trúc Dữ liệu & Trang chủ chuẩn Chợ & Tiện ích ✅
├── Giai đoạn 2: Nút giữa [+] & Luồng Đăng tin mới đa chuyên mục ✅
├── Giai đoạn 3: Chi tiết bài đăng, Liên hệ Gọi điện / Nhắn tin / Bản đồ ✅
├── Giai đoạn 4: Bộ lọc đa tiêu chí (Tỉnh/Thành, Chuyên mục, Khoảng giá) ✅
└── Giai đoạn 5: Lưu trữ dữ liệu bền vững & Quản lý bài đăng của tôi ✅
                     │
                     ▼
[ GIAI ĐOẠN 6 - 10: PRODUCTION READY & ADVANCED FEATURES — ĐÃ HOÀN THÀNH ✅ ]
├── Giai đoạn 6: Chọn ảnh thật từ thiết bị (Gallery & Camera Image Picker) ✅
├── Giai đoạn 7: Nhắn tin & Trò chuyện trực tiếp trong ứng dụng (In-app Chat) ✅
├── Giai đoạn 8: Bản đồ & Tìm kiếm tin đăng quanh đây (Nearby Map View) ✅
├── Giai đoạn 9: Đánh giá uy tín & Xác minh người dùng (Trust & Verification) ✅
└── Giai đoạn 10: Thông báo & Cảnh báo của rơi theo khu vực (Smart Alerts) ✅
                     │
                     ▼
[ GIAI ĐOẠN 11 - 15: COMMERCIAL GRADE & SMART PLATFORM — ĐÃ HOÀN THÀNH ✅ ]
├── Giai đoạn 11: Trung tâm Hộp thư & Quản lý danh sách hội thoại (Chat Inbox) ✅
├── Giai đoạn 12: Đẩy tin lên đầu, Huy hiệu Tin VIP & Thống kê lượt xem (Post Boost & Analytics) ✅
├── Giai đoạn 13: Mục "Vừa xem gần đây" & Lưu trữ lịch sử lướt tin (Recently Viewed History) ✅
├── Giai đoạn 14: Thuật toán đối chiếu Đồ thất lạc thông minh 2 chiều (Smart Auto-Matching Engine) ✅
└── Giai đoạn 15: Quản lý Tài khoản, Phiên đăng nhập thực tế & Đổi mật khẩu (Real Auth & Profile Security) ✅
```

---

## 📌 Chi Tiết Các Giai Đoạn Đã Hoàn Thành (1 - 10)

- **Giai đoạn 1 - 5:** Bộ nhận diện pastel squircle 18dp, Trang chủ 3 khối Chợ đồ cũ - Tìm đồ thất lạc - Phòng trọ & Gian hàng 0đ; Form đăng tin mới tự động hóa; Chi tiết sản phẩm với Gọi điện / Nhắn tin / Bản đồ / Lưu tin; Bộ lọc đa tiêu chí; Lưu trữ bền vững SharedPreferences + Gson & Quản lý bài đăng của tôi.
- **Giai đoạn 6 - 10:** Tải ảnh thật từ thư viện máy bằng PhotoPicker + Glide đa ảnh; Phòng chat 1-1 với phản hồi ngữ cảnh tự động và gợi ý tin nhắn nhanh; Bản đồ tin đăng quanh vị trí với lọc bán kính < 1km, 2km, 3km; Trang hồ sơ uy tín người bán công khai, đánh giá sao, báo cáo vi phạm; Đăng ký theo dõi từ khóa thất lạc và bắn thông báo Android NotificationCompat.

---

## 🚀 Chi Tiết Kế Hoạch 5 Giai Đoạn Mở Rộng Tiếp Theo (Giai Đoạn 11 - 15)

### 💬 Giai Đoạn 11: Trung Tâm Hộp Thư & Quản Lý Danh Sách Hội Thoại (Chat Inbox & Conversation List)
- **Mục tiêu:** Cung cấp màn hình Hộp thư tin nhắn tập trung giúp người dùng quản lý tất cả các cuộc trò chuyện mua bán / tìm đồ đang diễn ra.
- **Công việc cụ thể:**
  1. Tạo màn hình `ChatInboxActivity` (Trung tâm Hộp thư tin nhắn).
  2. Hiển thị danh sách các cuộc hội thoại: Avatar người chat, Tên người bán/mua, Tiêu đề bài đăng liên quan, Tin nhắn cuối cùng, Thời gian và Chấm đỏ thông báo tin mới chưa đọc.
  3. Bổ sung nút Icon Hộp thư (có huy hiệu số tin chưa đọc) ngay trên thanh Top App Bar tại Trang chủ và Trang cá nhân.
  4. Hỗ trợ tìm kiếm hội thoại nhanh và vuốt/chạm để xóa cuộc trò chuyện.
- **Tiêu chuẩn hoàn thành:** Mở Hộp thư thấy toàn bộ danh sách người đã nhắn tin, bấm vào chuyển ngay đến đúng phòng chat `ChatDetailActivity`.

---

### 👑 Giai Đoạn 12: Đẩy Tin Lên Đầu, Huy Hiệu Tin VIP & Thống Kê Lượt Xem (Post Boost, VIP Badges & Analytics)
- **Mục tiêu:** Tăng tương tác cho người bán thông qua cơ chế làm mới bài đăng và vinh danh bài đăng nổi bật, tương tự các sàn thương mại lớn.
- **Công việc cụ thể:**
  1. Nút **"Đẩy tin" (Làm mới bài đăng)** trong màn hình *Quản lý bài đăng của tôi*: Cập nhật mốc thời gian thành *"Vừa xong"* để bài viết tự động nhảy lên đầu Trang chủ và Bộ lọc tìm kiếm.
  2. Thêm thuộc tính `isVip` và huy hiệu **"👑 VIP / Nổi bật"** với khung viền ánh kim và thẻ tag VIP chuyên nghiệp.
  3. Khu vực hiển thị riêng hoặc dải trượt bài đăng VIP ưu tiên trên Trang chủ.
  4. Bộ đếm tương tác hiển thị minh bạch cho từng bài đăng của tôi: **Lượt xem (Views)**, **Lượt lưu (Saves)**, **Lượt liên hệ (Inquiries)**.
- **Tiêu chuẩn hoàn thành:** Người dùng bấm Đẩy tin thành công bài viết nhảy lên đầu trang; bài đăng VIP hiển thị nổi bật; thống kê lượt xem tăng lên khi có người bấm xem.

---

### 🕒 Giai Đoạn 13: Mục "Vừa Xem Gần Đây" & Lưu Trữ Lịch Sử Lướt Tin (Recently Viewed Posts History)
- **Mục tiêu:** Giúp người dùng dễ dàng tìm lại những món đồ cũ, tin thất lạc hoặc phòng trọ mình vừa xem qua mà chưa kịp lưu lại.
- **Công việc cụ thể:**
  1. Tự động ghi nhận ID bài đăng vào danh sách `recentlyViewedPosts` trong SharedPreferences mỗi khi người dùng mở xem `ProductDetailsActivity`.
  2. Thiết kế khối giao diện trượt ngang **"Đã xem gần đây"** tại Trang chủ và Trang cá nhân.
  3. Cho phép người dùng chạm để xem lại nhanh hoặc bấm nút **"Xóa lịch sử đã xem"** để bảo vệ quyền riêng tư.
  4. Giới hạn tự động lưu tối đa 20 bài đăng mới xem gần nhất (cơ chế FIFO).
- **Tiêu chuẩn hoàn thành:** Bất kỳ bài đăng nào được mở xem sẽ xuất hiện ngay trong danh sách Đã xem gần đây, mở lại mượt mà.

---

### 🤖 Giai Đoạn 14: Thuật Toán Đối Chiếu Đồ Thất Lạc Thông Minh 2 Chiều (Smart Lost & Found Auto-Matching Engine)
- **Mục tiêu:** Tự động kết nối thông minh giữa người làm rơi đồ và người nhặt được đồ mà không cần phải tìm kiếm thủ công.
- **Công việc cụ thể:**
  1. Xây dựng thuật toán đối chiếu dữ liệu nội bộ so khớp tự động giữa nhóm tin `THAT_LAC` (Cần tìm) và `NHAT_DUOC` (Nhặt được):
     - So khớp từ khóa then chốt: Tên người trên giấy tờ, CCCD, ví tiền, chìa khóa, thú cưng, thẻ ngân hàng...
     - So khớp bán kính địa lý: Cùng Quận/Huyện, Tỉnh/Thành phố hoặc khoảng cách lân cận.
  2. Khi mở xem một tin đăng tìm đồ, nếu phát hiện có tin nhặt được tương ứng, tự động hiển thị một thẻ cảnh báo màu xanh lá nổi bật:  
     *💡 "Gợi ý thông minh: Phát hiện 1 tin nhặt được của rơi trùng khớp khu vực của bạn! [Bấm xem ngay]"*
  3. Ngược lại, người nhặt được đồ cũng nhìn thấy danh sách những người đang đăng tin tìm kiếm tương ứng để nhanh chóng liên hệ trả lại.
- **Tiêu chuẩn hoàn thành:** Khi có 2 tin đăng khớp nhau (ví dụ: mất ví ở Cầu Giấy và nhặt ví ở Cầu Giấy), hệ thống tự động đưa ra banner gợi ý dẫn link trực tiếp giữa 2 bài đăng.

---

### 🔐 Giai Đoạn 15: Quản Lý Tài Khoản, Phiên Đăng Nhập Thực Tế & Đổi Mật Khẩu (Real Auth Session & Profile Security)
- **Mục tiêu:** Đồng bộ toàn diện hệ thống xác thực người dùng, bảo mật tài khoản và cập nhật thông tin cá nhân thực tế.
- **Công việc cụ thể:**
  1. Quản lý phiên người dùng (`CurrentUserSession`) trong SharedPreferences: Lưu trữ thông tin tài khoản đăng nhập hiện tại (Tên, SĐT, Email, AvatarUri, Ngày tham gia).
  2. Màn hình **Chỉnh sửa thông tin cá nhân (`EditProfileActivity`)**: Cập nhật họ tên, số điện thoại, chọn ảnh đại diện thật từ bộ sưu tập điện thoại.
  3. Màn hình **Đổi mật khẩu (`ChangePasswordActivity`)**: Kiểm tra mật khẩu hiện tại, xác thực mật khẩu mới tối thiểu 6 ký tự, hiển thị thông báo phản hồi an toàn.
  4. Chức năng **Đăng xuất (Logout)**: Xóa phiên làm việc hiện tại, hiển thị hộp thoại xác nhận và đưa về giao diện Đăng nhập hoặc chế độ Khách.
- **Tiêu chuẩn hoàn thành:** Đăng nhập, cập nhật ảnh đại diện, đổi mật khẩu và đăng xuất hoạt động trơn tru; thông tin người dùng được đồng bộ chuẩn xác trên toàn bộ ứng dụng.
