# Loopi — Phân tích UI/UX

Ngày rà soát: 15/11/2026  
Phạm vi: cấu trúc Android hiện tại, các màn hình và luồng điều hướng, component tái sử dụng, đối chiếu với ảnh concept Loopi được đính kèm trong hội thoại. Đây là tài liệu phân tích; chưa chỉnh sửa mã giao diện hay nghiệp vụ.

> Ảnh concept trong hội thoại là nguồn tham chiếu trực quan cho báo cáo này. Đường dẫn `design/loopi-reference.png` hiện chưa tồn tại trong workspace, nên chưa thể dùng làm asset được quản lý cùng project. Không dùng ảnh concept làm nền của ứng dụng.

## Project architecture

### Công nghệ và cấu trúc

- Ứng dụng Android native, một module `app`, namespace/application ID `com.campus.share`.
- Java 17, giao diện Android XML, ViewBinding; Gradle Kotlin DSL.
- Cấu hình hiện tại: `compileSdk 37`, `targetSdk 36`, `minSdk 24`.
- Thư viện chính: AndroidX AppCompat, Material Components, ConstraintLayout, RecyclerView, CardView, ViewPager2, Glide và Gson. Không có Jetpack Compose hoặc Android Navigation Component.
- Lớp giao diện chia theo nghiệp vụ trong `ui/`: `auth`, `cart`, `chat`, `checkout`, `common`, `getstarted`, `home`, `notification`, `onboarding`, `post`, `product`, `profile`, `search`, `setting`, `splash`, `wishlist`.
- Dữ liệu chính được truy cập qua `MockDataRepository`; phần lớn tin, hồ sơ, lượt xem, lưu tin và hội thoại dùng dữ liệu cục bộ/SharedPreferences. `NotificationCenterStore` lưu trung tâm thông báo cục bộ.
- Hai model đang phục vụ hai luồng khác nhau: `PostItem` cho marketplace chính; `Product` cho luồng giỏ hàng/checkout mẫu. Đây là ranh giới cần hiểu rõ trước khi đồng bộ component hoặc thiết kế giỏ hàng.

### Khung ứng dụng và điều hướng

`MainActivity` tự quản lý năm vị trí ở thanh điều hướng bằng `FragmentTransaction` và chỉ số tab, không dùng navigation graph:

| Vị trí | Nội dung người dùng thấy | Màn hình thực tế |
|---|---|---|
| 0 | Trang chủ | `HomeFragment` |
| 1 | Khám phá | `WishlistFragment` — danh sách tin, tìm kiếm và bộ lọc |
| 2 | Đăng tin | Mở `CreatePostActivity`; đây là hành động, không phải tab giữ trạng thái |
| 3 | Tin nhắn | `ChatInboxFragment` |
| 4 | Cá nhân | `SettingFragment` |

Luồng chính hiện có:

- Khởi động: `SplashActivity` → `OnboardingActivity` → đăng nhập/đăng ký → `GetStartedActivity` → `MainActivity`.
- Trang chủ/chuyên mục → Khám phá với bộ lọc danh mục được chuyển qua `MockDataRepository`.
- Tin đăng → `ProductDetailsActivity` → gọi điện, chat, hồ sơ người đăng, bản đồ, lưu tin hoặc tin liên quan.
- Biểu tượng chuông ở trang chủ → `NotificationCenterActivity`.
- Hộp thư → `ChatDetailActivity`; có cả tab Fragment và một `ChatInboxActivity` riêng.
- Hồ sơ → chỉnh sửa hồ sơ, danh sách tin đã lưu, cài đặt cảnh báo, quản lý tin và hồ sơ người đăng.

Các tên/định tuyến nội bộ chưa phản ánh giao diện: `tabSearch` là Tin nhắn, `tabCartFloating` là nút Đăng tin, `WishlistFragment` là Khám phá, còn `SearchFragment` thực tế là danh sách tin đã lưu. `CartFragment` chưa được `MainActivity` nối vào tab; `SearchFragment` cũng không được `MainActivity` khởi tạo. Hộp thư có cả `ChatInboxFragment` và `ChatInboxActivity`. Đây là các điểm dễ gây sửa nhầm khi làm lại UI.

## Current UI assessment

### Điểm nền tảng đang có

- Nhận diện Loopi đã có logo, mascot, banner trang chủ và bảng màu xanh pastel.
- Trang chủ, danh sách tin và chi tiết tin đã có các luồng sử dụng được; danh sách hỗ trợ lọc danh mục, khu vực, giá, bán kính và sắp xếp.
- `PostAdapter` được dùng ở trang chủ, khám phá, tin đã lưu, hồ sơ người bán và tin tương tự; đây là điểm tái sử dụng tốt nhất cho marketplace.
- Có hỗ trợ ảnh thật qua Glide, lưu tin, tin vừa xem, bản nháp đăng tin, thông báo cục bộ và chat cục bộ.
- Đã có một số xử lý trợ năng/kích thước chữ và lưới thích ứng; cần giữ lại trong quá trình làm mới.

### Khác biệt so với ảnh concept

| Khu vực concept | Hiện trạng | Khoảng cách chính |
|---|---|---|
| Trang chủ | Có logo, ô tìm kiếm, banner mascot, danh mục và lưới tin | Đã gần về nhóm thành phần; thứ tự/nhịp dọc, phong cách thẻ và mức độ hữu cơ chưa đồng đều với concept. Ảnh tham chiếu ưu tiên danh mục rồi lưới gợi ý 3 cột ở màn hình minh họa. |
| Danh sách sản phẩm | Có trong `WishlistFragment` | Đây là màn khám phá tổng hợp kết quả, chip danh mục và bộ lọc; concept thể hiện trang danh mục thời trang với header, tab con và lưới 2 cột. Bộ lọc giá/trạng thái ở concept là màn hoặc lớp lọc có cấu trúc riêng, hiện phần lớn nằm trong hộp thoại. |
| Chi tiết sản phẩm | Có gallery, giá, mô tả, người đăng, tin tương tự và thanh CTA cố định | Đã có nền chức năng; phân cấp metadata, khối người bán và thao tác chưa hoàn toàn theo bố cục concept. Cần coi đây là trang chi tiết tin P2P, không tự giả định mọi tin có thể thanh toán trong app. |
| Hồ sơ | Có trang Cá nhân (`SettingFragment`), chỉnh sửa hồ sơ và hồ sơ người đăng công khai | Concept là hồ sơ tài khoản với thống kê và danh sách cài đặt. Trang hiện tại đưa quản lý tin lên cao và có thêm chỉ số/nhãn; chưa có wallet hoặc lịch sử mua thật. Không nên thêm các giá trị mẫu để lấp chỗ trống. |
| Tìm kiếm & lọc | Có tìm kiếm/lọc trong `WishlistFragment` | Chức năng đã tồn tại nhưng không thành màn lọc chuyên biệt như concept; danh sách, bộ lọc, bản đồ và trạng thái rỗng đang cùng một screen. |
| Tin nhắn | Có inbox, tìm kiếm/lọc hội thoại và chi tiết chat | Hai biến thể inbox trùng vai trò; chat có card tin ghim và chip gợi ý, khác bố cục gọn trong concept. Tin nhắn hiện lưu cục bộ, chưa phải realtime. |
| Thông báo | Có trung tâm thông báo, đánh dấu đã đọc và mở tin liên quan | Item hiện chủ yếu dùng cùng một cấu trúc; concept phân biệt loại thông báo bằng biểu tượng/màu và nhóm nội dung rõ hơn. Dữ liệu vẫn là thông báo cục bộ. |
| Giỏ hàng | Có `CartFragment` và các màn checkout | Fragment không nằm trong tab/nav hiện tại; danh sách dùng `Product`, dữ liệu mẫu tách khỏi `PostItem`. Màn chưa có checkbox, điều chỉnh số lượng hoặc tổng tiền sticky như concept. `PlaceOrderActivity` có số tiền cố định và định dạng INR, chưa phù hợp marketplace Việt Nam. |
| Đăng tin | Có chọn loại tin, ảnh, nhập liệu, bản nháp và bước xem trước | Đã có sticky CTA và vùng tải ảnh; thứ tự nhóm hiện tại vẫn khác concept, có nhiều trường liên hệ/khu vực hơn một form thương mại đơn giản. Cần giữ vì phù hợp tin P2P và các loại tin khác, nhưng phân tầng chúng rõ hơn. |

### Đánh giá hệ thống thị giác

- Palette trong `colors.xml` đã chuyển sang xanh (`loopi_forest #2E7D32`, `loopi_leaf #A5D6A7`, `loopi_mist #E8F5E9`), nhưng màu chính hiện khá đậm so với xanh tươi/lime trong concept. Nên chốt token từ ảnh tham chiếu trước khi chỉnh từng màn.
- Còn nhiều tên tài nguyên legacy như `stylish_pink`, `bg_btn_pink_*`, `bg_fab_post_pink`, `stylish_blue` đang được dùng như alias màu xanh. Tên này che ý nghĩa thiết kế và làm tăng khả năng tạo màu lệch.
- XML đang trộn `CardView`, `LinearLayout`, shape drawable và màu hard-code. Radius, spacing, typography và nền không được điều khiển từ một bộ token/component tập trung.
- Concept dùng cùng một ngôn ngữ xuyên màn: nền xanh rất nhạt, xanh lá làm hành động chính, ảnh sản phẩm rõ, card trắng bo vừa phải, icon theo ngữ cảnh và thanh hành động cố định. App hiện có một số phần đó nhưng chưa đạt độ nhất quán toàn luồng.
- Nhiều tên màn hình/layout không khớp nghĩa nghiệp vụ; component `Product` kiểu bán lẻ còn sót trong khi marketplace chính dùng `PostItem`.

## Missing screens

“Thiếu” dưới đây phân biệt giữa màn chưa có, màn đã có nhưng chưa nối vào luồng, và phần chỉ xuất hiện trong concept nhưng chưa có dữ liệu nghiệp vụ.

### Đã có, cần định hình lại hoặc nối đúng luồng

- **Danh sách tin theo danh mục:** đã có trong Khám phá; nên trình bày rõ header danh mục, bộ lọc và lưới sản phẩm.
- **Tìm kiếm/lọc chuyên sâu:** logic có; chưa có màn/lớp lọc theo bố cục tham chiếu.
- **Giỏ hàng:** layout/fragment có nhưng không được nối từ `MainActivity`; cần quyết định vai trò của nó trước khi thiết kế lại.
- **Danh sách tin đã lưu:** có `SavedPostsActivity`; `SearchFragment` là một biến thể tương tự nhưng không có route chính.
- **Hộp thư:** có inbox Fragment và Activity riêng; cần thống nhất một entry point và một bố cục.
- **Quản lý bài đăng:** có danh sách trong tab Cá nhân và hộp thoại quản lý; chưa phải màn quản lý riêng như một workflow đầy đủ.

### Chưa có hoặc concept đang giả định dữ liệu/chức năng chưa tồn tại

- **Đơn mua/lịch sử giao dịch:** concept hiển thị đơn hàng; project chưa có model order gắn với `PostItem` hoặc lịch sử giao dịch thực.
- **Ví Loopi:** chỉ xuất hiện trong ảnh tham chiếu; không thấy model/số dư/giao dịch ví. Không nên dựng số dư minh họa như dữ liệu thật.
- **Địa chỉ giao nhận độc lập:** hiện địa chỉ nằm trong hồ sơ người dùng; chưa thấy danh sách địa chỉ giao nhận hoặc lựa chọn địa chỉ theo đơn.
- **Theo dõi người bán và hồ sơ review có dữ liệu tin cậy:** UI concept thể hiện nút theo dõi/thống kê review; cần backend hoặc nguồn dữ liệu thật trước khi trình bày như trạng thái xác thực.
- **Xác nhận giao dịch/thanh toán thực:** có màn `PlaceOrderActivity`/`ShippingPaymentActivity`, nhưng cấu hình hiện dùng giá mẫu cố định, tiền INR và dialog thành công cục bộ; chưa phải tích hợp thanh toán.
- **Sửa tin đăng:** có xem trước/chỉnh sửa trong bước tạo tin và quản lý tin qua dialog; cần kiểm tra khả năng sửa tin đã đăng trước khi thiết kế màn riêng.

Đối với chợ đồ cũ P2P, các mục ví/đơn hàng/thanh toán là tùy chọn nghiệp vụ, không phải điều kiện để hoàn tất UI marketplace. Có thể thay luồng “Mua ngay” bằng liên hệ/trao đổi nếu chưa định triển khai giao dịch nền tảng.

## Component architecture

### Nên giữ và tái sử dụng

- `PostAdapter` + `item_post_card.xml`: card tin chính cho đồ cũ, thất lạc, phòng trọ và tin đã lưu; tiếp tục hỗ trợ các biến thể compact/grid/horizontal bằng một API cấu hình có chủ đích.
- `CategoryAdapter` + `item_category.xml`: lưới danh mục trang chủ.
- `ConversationAdapter` + `item_conversation.xml`, `ChatAdapter` + `item_chat_message.xml`: danh sách hội thoại và bubble chat.
- `NotificationEntryAdapter` + `item_notification_entry.xml`: item thông báo.
- `CheckoutOrderAdapter` + `item_checkout_order.xml`: chỉ giữ nếu quyết định tiếp tục mô hình giỏ/checkout; không trộn model `Product` với feed tin `PostItem` một cách ngầm định.
- ViewBinding, `ListingText`, `UiSupport`, màu/shape drawable hiện có.

### Component còn thiếu ở tầng presentation

Không cần tạo design system lớn. Nên chuẩn hóa một tập nhỏ XML/drawable dùng chung:

- Token màu semantic: `primary`, `primaryContainer`, `surface`, `surfaceVariant`, `outline`, `textPrimary`, `textSecondary`, `success`, `warning`.
- Quy ước khoảng cách, radius, chiều cao chạm tối thiểu và kiểu chữ.
- Toolbar/back header, search field, category chip, filter control, primary/secondary button, status badge, empty state, seller row và bottom action bar.
- Card tin dùng `PostItem`; loại bỏ dần card retail `Product` nếu luồng mua hàng mẫu được bỏ hoặc chuyển đổi có chủ đích.
- Mỗi component có một layout gốc và biến thể rõ ràng; tránh sao chép một item layout cho `ChatInboxActivity` và `ChatInboxFragment`.

## Design implementation plan

Giữ nguyên Android native Java/XML/ViewBinding và luồng hiện có. Không chuyển framework, không viết lại app.

1. **Chốt nghiệp vụ trước khi vẽ giỏ hàng:** chọn P2P liên hệ trực tiếp hay checkout/thu tiền trong app. Nếu chọn checkout, thống nhất model tin/đơn hàng, giá VNĐ, lựa chọn số lượng và địa chỉ. Không dùng số dư/đơn hàng mẫu như dữ liệu thật.
2. **Chốt design tokens từ ảnh concept:** xác định palette xanh/lime và nền, typography, spacing, radius, shadow, icon style. Đổi tên alias legacy dần theo component được sửa, không cần migration toàn repo một lần.
3. **Chuẩn hóa khung điều hướng và component:** thống nhất tên tab/route (`Explore`, `Inbox`, `CreatePost`, `Account`), xác nhận các màn không có route; hợp nhất inbox trùng và loại bỏ route/import không dùng sau khi kiểm tra nơi gọi.
4. **Triển khai theo thứ tự phụ thuộc:** trang danh sách + bộ lọc → chi tiết tin → hồ sơ → chat/inbox → thông báo → đăng tin → giỏ/checkout nếu nghiệp vụ đã chốt. Trang chủ đã có logo/mascot và được hiệu chỉnh cùng card/tokens.
5. **Giữ hành vi đang dùng:** lưu tin, filter, lịch sử vừa xem, bản nháp, chọn ảnh, mở chat, notification click; tiếp tục dùng adapter/repository hiện có khi phù hợp.
6. **Đối chiếu trực quan từng màn:** chạy emulator theo ảnh, kiểm tra lưới, vùng chạm, trạng thái rỗng/đầy/lỗi, bàn phím, 320dp–màn phổ biến và font scale lớn. Kiểm tra build và regression navigation sau từng nhóm.

## Những vấn đề cần xử lý theo mức độ ưu tiên

| Ưu tiên | Vấn đề | Lý do / hướng xử lý |
|---|---|---|
| P0 | Chưa chốt giỏ hàng và thanh toán có phải nghiệp vụ thật | Luồng hiện dùng model/giá mẫu riêng; quyết định này ảnh hưởng màn cart, detail CTA, profile orders và thiết kế thanh cố định. |
| P0 | Tên route không khớp: `tabSearch` là chat, `tabCartFloating` là đăng tin, `WishlistFragment` là khám phá | Dễ sửa nhầm màn hoặc nối sai thao tác. Chuẩn hóa mapping/constant trước khi mở rộng. |
| P0 | `CartFragment` và `SearchFragment` không nằm trong route chính; `ChatInbox` bị nhân đôi | Cần quyết định màn nào là entry chính và xử lý component/layout trùng trước khi thiết kế lại. |
| P1 | Ảnh tham chiếu chưa có tại `design/loopi-reference.png` trong workspace | Ảnh đính kèm dùng được cho lượt này; cần lưu reference chính thức trong project/design docs để các lượt sau đối chiếu cùng nguồn. |
| P1 | Màu và drawable còn tên pink/blue dù đang được alias sang xanh | Dọn theo từng component để semantic token rõ và tránh palette lệch. |
| P1 | Màn hiện tại được chỉnh theo từng mảng, chưa đồng bộ cấu trúc với concept | Làm theo thứ tự screen và hierarchy trong ảnh; không chỉ thay màu. |
| P1 | Hai mô hình `PostItem` và `Product` tạo ra card, adapter và checkout riêng | Chốt domain trước khi tái sử dụng; tránh hiển thị dữ liệu bán lẻ không khớp tin P2P. |
| P2 | Không có component chuẩn cho toolbar/chip/button/empty state/seller row | Tạo tập XML nhỏ và tái sử dụng, ưu tiên adapter/card tin đang có. |
| P2 | Chưa có kiểm chứng ảnh chụp tự động/ma trận màn hình cho các màn concept | Thêm bước screenshot review ở kích thước phổ biến và font scale lớn sau khi triển khai từng screen. |

### Điều kiện để duyệt kế hoạch

Trước khi code, cần duyệt hướng xử lý cart/checkout: giữ checkout trong app và chuẩn hóa dữ liệu VNĐ, hay chuyển trải nghiệm mua đồ cũ về liên hệ trực tiếp. Các phần còn lại có thể triển khai trong kiến trúc hiện có, không cần đổi framework.
