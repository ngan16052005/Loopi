# Loopi - Brand & Design Assets Kit

Thư mục này chứa toàn bộ tài nguyên thiết kế nhận diện thương hiệu chính thức cho ứng dụng **Loopi** ("Đồ cũ, giá trị mới." / "Give Things a Second Life.").

---

## 1. Vị trí các tài nguyên đang chạy trực tiếp trong App (`app/src/main/res/`)

Tất cả các tài nguyên bên dưới đã được tích hợp trực tiếp vào mã nguồn Android, nằm trong thư mục `res/drawable/` và `res/drawable-nodpi/`:

- **Banner Trang chủ Hero Card:**
  - Đường dẫn: `app/src/main/res/drawable/banner_loopi_home.png`
  - Kích thước: `1080 x 450 px` (Tỷ lệ 2.4:1), hiển thị sắc nét, chữ rõ ràng kèm linh vật và nút đăng tin.
- **Logo ngang nhận diện chính thức (App Icon + Chữ Loopi có mầm lá + Tagline):**
  - Đường dẫn: `app/src/main/res/drawable/loopi_logo_horizontal.png`
  - Đang dùng tại: Splash screen, màn hình Đăng nhập (`activity_login.xml`), Đăng ký (`activity_register.xml`), Quên mật khẩu (`activity_forgot_password.xml`).
- **Wordmark thương hiệu trên thanh Top Bar Trang chủ:**
  - Đường dẫn: `app/src/main/res/drawable/ic_loopi_brand_wordmark.png`
  - Đa mật độ: Đầy đủ từ `drawable-mdpi`, `hdpi`, `xhdpi`, `xxhdpi` đến `xxxhdpi` (972 x 424 px siêu nét).
  - Đang dùng tại: Góc trên bên trái Trang chủ (`fragment_home.xml`).
- **Linh vật Loopi Sprout Mascot:**
  - Đường dẫn: `app/src/main/res/drawable/ic_loopi_mascot_hd.png` (512 x 445 px).
- **App Icon chính thức:**
  - VectorDrawable: `app/src/main/res/drawable/ic_loopi_logo.xml`
  - PNG Squircle: `app/src/main/res/drawable/img_loopi_logo.png` (512 x 512 px).

---

## 2. Thư mục `logo_assets/` (Bộ tài nguyên gốc & Master Design Files)

Thư mục này lưu trữ file gốc để chỉnh sửa, xuất bản lên Google Play Store / App Store hoặc marketing:

### 📁 `png/` - Ảnh PNG trong suốt chất lượng cao (Master Renders)
- `loopi_app_icon_1024.png`: Icon chuẩn xuất bản Google Play Store (1024 x 1024).
- `loopi_app_icon_512.png`: Icon chuẩn 512 x 512.
- `loopi_logo_horizontal.png` & `_2x.png`: Logo ngang phối hợp chuẩn.
- `ic_loopi_brand_wordmark.png` & `_hd.png`: Chữ Loopi có mầm lá dùng cho header/nav bar.
- `loopi_mascot.png`, `_2x.png`, `_512.png`: Linh vật bé mầm Loopi ôm túi mua sắm.
- `banner_loopi_home_expanded.png` (2.4:1) & `banner_loopi_home_2x.png`, `_3x.png`: Các phiên bản banner.

### 📁 `svg/` - File Vector SVG gốc (Không vỡ hạt ở mọi kích thước)
- `loopi_app_icon.svg`: Vector icon app.
- `loopi_logo_horizontal.svg`: Vector logo ngang hoàn chỉnh.
- `loopi_icon.svg`: Vector biểu tượng mầm lá ruy-băng.

### 📁 `android/` - Adaptive Icon XML cho Android
- `ic_launcher.xml`, `ic_launcher_background.xml`, `ic_launcher_foreground.xml`: Cấu hình icon launcher động thích ứng của Android.
- `colors.xml`: Bảng mã màu nhận diện thương hiệu Loopi (`#8CD838`, `#5BBD36`, `#0E782B`, `#0B3014`, v.v.).

### 📁 `app_drawable/` - Bản sao lưu trực tiếp của các drawable đang chạy trong ứng dụng
- Lưu trữ bản sao của tất cả các file trong `res/drawable` để dễ dàng tra cứu, phục hồi.


### Cập nhật Icon Android Adaptive Full-Bleed
- loopi_app_icon_fullbleed_1024.png: Master icon 108dp tran vien gradient xanh, mark can le safe zone 72dp.
- loopi_app_icon_round_1024.png: Master round icon khong vien trang.
- Da cap nhat toan bo res/mipmap-*.

### Bộ 3 ảnh minh họa Onboarding (Mascot Loopi)
- img_spash_1.png / onboarding_marketplace_mascot.png: Mascot Loopi vui vẻ bên các món đồ cũ thân quen (laptop, máy ảnh, đàn guitar, balo, sách, chậu cây) và biểu tượng tuần hoàn xanh.
- img_spash_2.png / onboarding_connection_mascot.png: Mascot Loopi cầm smartphone nhắn tin kết nối, bong bóng chat lá xanh, trái tim, kính lúp tìm đồ.
- img_spash_3.png / onboarding_sharing_mascot.png: Mascot Loopi tươi cười trao túi tote xanh mang logo Loopi, tỏa sáng yêu thương và bảo vệ môi trường.
