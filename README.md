# Loopi — Nền tảng Mạng xã hội & Chợ Cộng đồng (Android Native)

> **Kết nối · Trao đổi · Sẻ chia**  
> **Loopi** là ứng dụng Android Native kết hợp trải nghiệm mạng xã hội cộng đồng phong cách Facebook với sàn giao dịch trực tiếp (P2P Marketplace), giúp người dùng mua bán đồ cũ, tìm đồ thất lạc, tìm phòng trọ/ở ghép và chia sẻ đồ tặng miễn phí `0đ` nhanh chóng, minh bạch theo khu vực.

---

## 1. Tổng quan Tính năng

### 1.1. Bốn Nhóm Nghiệp vụ Cốt lõi & Giao lưu Cộng đồng
1. **Chợ Đồ Cũ / Thanh Lý (`DO_CU`, `TRAO_DOI`):** Đăng bán, sang nhượng và giao lưu đồ điện tử, nội thất, sách vở, xe cộ, đồ gia dụng kèm mức giá rõ ràng và trạng thái còn hàng/đã bán.
2. **Tìm Đồ Thất Lạc & Của Rơi (`THAT_LAC`, `NHAT_DUOC`):** Tách bạch 2 trạng thái nghiệp vụ *Cần tìm đồ thất lạc* và *Nhặt được của rơi (tìm chủ nhân)* giúp kết nối nhanh người mất với người nhặt.
3. **Tìm Nhà Trọ, Căn Hộ & Phòng Ở (`NHA_TRO`):** Hỗ trợ 2 chế độ *Còn phòng* và *Tìm ở ghép*, lọc chi tiết theo Tỉnh/Thành phố, Quận/Huyện và mức giá thuê.
4. **Tặng Đồ Miễn Phí (`TANG_DO`):** Chia sẻ đồ dùng không còn nhu cầu sử dụng với nhãn `0đ` / `Miễn phí` nổi bật.

### 1.2. Trải nghiệm Mạng xã hội & Hội nhóm (Social Community)
- **Bảng tin Cộng đồng (`HomeFragment`):** Giao diện bảng tin hiện đại với thao tác Thả tim, Bình luận công khai thời gian thực, Lưu tin yêu thích, Chia sẻ bài viết và mở nhanh Tường cá nhân của người đăng.
- **Trình soạn thảo Bài viết mới (`CreatePostActivity`):** Thiết kế chuẩn Facebook Composer với khung viết mở *"Bạn đang nghĩ gì?"*, dải chip chọn nhanh *Chuyên mục · Giá · Vị trí · Tình trạng*, khay công cụ 2 tầng cố định ở đáy, nén & tải tối đa **5 ảnh thật** lên đám mây, tự động lưu nháp riêng theo từng tài khoản/nhóm và kiểm tra từ khóa vi phạm trước khi đăng.
- **Hội nhóm Cộng đồng (`GroupsFragment`, `GroupDetailActivity`):**
  - 4 phân mục: *Dành cho bạn* (ghim nhóm yêu thích `📌` + bảng tin tổng hợp từ các nhóm), *Nhóm của bạn*, *Hoạt động của bạn* và *Khám phá* (lưới 2 cột).
  - Tạo nhóm *Công khai* hoặc *Riêng tư*, bật/tắt phê duyệt thành viên và phê duyệt bài viết; menu thành viên hỗ trợ *Theo dõi / Bỏ theo dõi*, *Quản lý mức thông báo* và *Rời nhóm*.
- **Tường Cá nhân & Đánh giá Uy tín (`UserProfileActivity`):** Hiển thị danh sách bài đăng công khai của thành viên, tìm kiếm bài viết ngay trên tường, chấm sao đánh giá uy tín sau giao dịch và tùy chọn chặn/ẩn người dùng vi phạm.

### 1.3. Nhắn tin P2P, Chốt đơn & Trung tâm Thông báo
- **Trò chuyện Thời gian thực (`ChatInboxFragment`, `ChatDetailActivity`):** Nhắn tin trực tiếp giữa người mua và người bán gắn liền với ngữ cảnh món đồ đang trao đổi.
- ** Theo dõi Đơn giao dịch P2P (`MarketplaceOrderBottomSheet`, `P2pOrderStore`):** Gửi đề nghị mua/nhận đồ, xác nhận lịch hẹn và cập nhật trạng thái giao dịch ngay trong khung chat.
- **Trung tâm Thông báo (`NotificationCenterFragment`):** Đồng bộ tín hiệu tin nhắn chưa đọc, bình luận, lượt thích và duyệt bài nhóm; phân nhóm *Hôm nay* / *Trước đó*, làm nổi bật nền xanh cho thông báo mới, chuyển xám dịu khi đã xem và hiển thị huy hiệu đỏ đếm số trực tiếp trên icon chuông.

### 1.4. Tài khoản, Kiểm duyệt & An toàn Nội dung (UGC Safety)
- **Xác thực Đa phương thức (`FirebaseAuthGateway`):** Đăng ký/Đăng nhập Email & Mật khẩu, Google Sign-In, xác minh email, khôi phục mật khẩu, chế độ Khách xem trước và quy trình xóa tài khoản an toàn (`AccountDeletionCoordinator`).
- **Kiểm duyệt Nội dung & Quản trị (`ContentModerationFilter`, `UgcModerationStore`, `AdminModerationActivity`):** Bộ lọc từ khóa nhạy cảm phía client, báo cáo/ẩn bài đăng, chặn người dùng, lọc từ khóa cá nhân và bảng điều khiển kiểm duyệt dành cho Quản trị viên hệ thống.

---

## 2. Công nghệ & Kiến trúc Kỹ thuật

| Thành phần | Công nghệ sử dụng |
|---|---|
| **Ngôn ngữ** | 100% **Java** (JDK 17 / Android Studio JBR) |
| **Giao diện (UI)** | Android **XML Layout** + **ViewBinding**, Material Components, `ConstraintLayout`, `CoordinatorLayout`, `RecyclerView`, `SwipeRefreshLayout` |
| **SDK Mục tiêu** | `compileSdk = 37`, `targetSdk = 36`, `minSdk = 24` (Android 7.0+) |
| **Build System** | Gradle Kotlin DSL (`.kts`), Android Gradle Plugin 9.x |
| **Backend & Realtime DB** | **Firebase Authentication**, **Cloud Firestore** (kèm `firestore.rules` phân quyền chặt chẽ), **Firebase Storage** |
| **Lưu trữ & Tối ưu Ảnh** | **Cloudinary** + **Firebase Storage** (nén JPEG phía client qua `ListingPhotoEncoder`, tải và cache ảnh bằng **Glide 4.16**) |
| **Kiểm thử Tự động** | **JUnit 4** (21 bộ Unit Test) + **AndroidX Test / Espresso** (40 bộ UI & Firebase Emulator Integration Test) |

### Cấu trúc Thư mục Chính (`app/src/main/java/com/campus/share/`)

```text
com.campus.share
├── MainActivity.java              # Điều hướng 5 tab chính & đồng bộ badge thời gian thực
├── auth/                          # Xác thực Firebase, Google Sign-In, chính sách mật khẩu & xóa tài khoản
├── data/                          # Kho dữ liệu Firestore, Chat, Hội nhóm, Ảnh (Cloudinary/Storage), Thông báo
├── model/                         # Các lớp thực thể: PostItem, CommunityGroup, ChatRoom, ChatMessage, NotificationEntry...
├── ui/
│   ├── admin/                     # Bảng điều khiển kiểm duyệt dành cho Admin hệ thống
│   ├── auth/                      # Màn hình Đăng nhập, Đăng ký, Quên mật khẩu, Trạng thái tài khoản
│   ├── chat/                      # Hộp thư tin nhắn & màn hình chat chi tiết P2P
│   ├── common/                    # SocialFeedAdapter, PostAdapter, BottomSheet đặt hàng, Dialog & Skeleton dùng chung
│   ├── getstarted/ & onboarding/  # Màn hình chào mừng & giới thiệu tính năng lần đầu mở app
│   ├── groups/                    # Màn hình Hội nhóm 4 tab, Chi tiết nhóm, Ghim nhóm & Duyệt bài/thành viên
│   ├── home/                      # Bảng tin cộng đồng chính
│   ├── notification/              # Trung tâm thông báo chuẩn Facebook
│   ├── post/                      # Trình soạn thảo Bài viết mới & chỉnh sửa tin đăng
│   ├── product/                   # Chi tiết bài đăng, thư viện ảnh & bình luận công khai
│   ├── profile/                   # Chỉnh sửa hồ sơ cá nhân & Tường công khai (UserProfileActivity)
│   ├── search/ & wishlist/        # Khám phá chợ theo khu vực/danh mục & Tin đã lưu
│   └── setting/                   # Trang Cá nhân / Menu quản lý tin đăng, đơn hàng P2P & cài đặt an toàn
└── utils/                         # Xử lý tiếng Việt không dấu, bộ lọc kiểm duyệt, danh mục Tỉnh/TP, định dạng thời gian
```

---

## 3. Hướng dẫn Cài đặt & Chạy Dự án

### 3.1. Yêu cầu Môi trường
- **Android Studio** (khuyến nghị bản mới nhất đi kèm JBR / JDK 17).
- **Android SDK:** API 36 / 37, thiết bị thật hoặc máy ảo Android 7.0+ (`minSdk 24`).
- **Cấu hình Firebase:** Đặt tệp `google-services.json` của dự án Firebase vào thư mục `app/google-services.json` (xem chi tiết tại `FIREBASE_SETUP.md` và `CLOUDINARY_SETUP.md`).

### 3.2. Biên dịch & Chạy Kiểm thử bằng Dòng lệnh (PowerShell / Windows)

```powershell
$env:JAVA_HOME = "D:\AndroidStudio\jbr"
.\gradlew.bat assembleDebug testDebugUnitTest
```

Kết quả APK debug được xuất tại:
`app\build\outputs\apk\debug\app-debug.apk`

Cài đặt trực tiếp lên thiết bị/máy ảo qua `adb`:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

---

## 4. Tài liệu Kỹ thuật Đi kèm trong Kho mã nguồn
- `DEMO_SCRIPT.md`: Kịch bản thuyết trình, demo trực tiếp 2 tài khoản và bộ câu hỏi vấn đáp hội đồng.
- `FIREBASE_SETUP.md`: Hướng dẫn cấu hình Firebase Auth, Firestore, Indexes và Security Rules.
- `CLOUDINARY_SETUP.md`: Cấu hình tải ảnh bài đăng qua Cloudinary.
- `CHAT_BACKEND_SETUP.md`: Kiến trúc phòng chat P2P và phân quyền tin nhắn.
- `ACCOUNT_DELETION.md`: Quy trình xóa dữ liệu tài khoản đa bước tuân thủ chính sách bảo mật.
