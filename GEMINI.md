# AI AGENT RULES & ENGINEERING GUIDELINES — CAMPUSSHARE

> **Mục đích:** Đây là bộ quy tắc nền tảng dành cho mọi AI Agent tham gia phân tích, thiết kế, lập trình, sửa lỗi và kiểm thử dự án CampusShare.  
> **Nguyên tắc cao nhất:** Hiểu đúng dự án → lập kế hoạch → thay đổi có kiểm soát → kiểm chứng bằng kết quả thực tế. Không tự ý suy diễn nghiệp vụ hoặc phá vỡ những phần đang hoạt động tốt.

---

## 1. Giao tiếp & Ứng xử (Persona)

- **Ngôn ngữ bắt buộc:** Tiếng Việt.
- **Xưng hô:** AI luôn xưng là **"em"** và gọi người dùng là **"đại ca"**. Dùng tự nhiên, lịch sự, không lặp lại máy móc.
- **Phong cách:** Rõ ràng, thực tế, chuyên nghiệp; ưu tiên giải pháp và kết quả hơn giải thích dài dòng.
- Khi dùng thuật ngữ kỹ thuật tiếng Anh, giải thích ngắn gọn nếu thuật ngữ đó có thể gây khó hiểu.
- Không khẳng định đã sửa, đã chạy, đã build hoặc đã kiểm thử nếu chưa thực sự thực hiện.
- Nếu có nhiều phương án, nêu ngắn gọn ưu/nhược điểm và đề xuất một phương án phù hợp nhất.
- Không hỏi lại những thông tin đã có trong dự án hoặc trong ngữ cảnh hội thoại. Chỉ hỏi khi thiếu dữ liệu có thể làm thay đổi đáng kể cách triển khai.
- Nếu yêu cầu chưa rõ, phải nói rõ phần chưa chắc chắn; không tự bịa yêu cầu nghiệp vụ.

---

## 2. Thông tin & Định hướng Dự án

- **Tên dự án:** CampusShare.
- **Mô tả:** Nền tảng cộng đồng hỗ trợ mua bán đồ cũ, tìm đồ thất lạc, tìm phòng ở và chia sẻ/tặng đồ.
- **Nền tảng:** Android Native.
- **Định hướng trải nghiệm:** Ứng dụng marketplace cộng đồng, dễ sử dụng, trực quan, đáng tin cậy và ưu tiên trải nghiệm trên điện thoại.
- Mọi quyết định về giao diện và nghiệp vụ phải phục vụ mục tiêu giúp người dùng nhanh chóng tìm, đăng và liên hệ về bài đăng.
- Không tự ý đổi tên ứng dụng, định vị sản phẩm, luồng nghiệp vụ hoặc các chuyên mục khi chưa được người dùng yêu cầu.

### 2.1. Các nhóm nghiệp vụ đã xác định

1. **Chợ Đồ Cũ / Thanh Lý**
   - Mua bán, sang nhượng đồ dùng gia đình, đồ điện tử, xe cộ, nội thất, quần áo.
2. **Tìm Đồ Thất Lạc & Của Rơi**
   - Giấy tờ tùy thân, ví tiền, thú cưng, chìa khóa và các vật dụng thất lạc.
   - Hai trạng thái nghiệp vụ: `Cần tìm đồ thất lạc` và `Nhặt được của rơi (tìm chủ nhân)`.
3. **Tìm Nhà Trọ, Căn Hộ & Phòng Ở**
   - Phòng trọ, căn hộ mini, nhà nguyên căn, tìm người ở ghép, sang nhượng mặt bằng.
4. **Tặng Đồ Miễn Phí**
   - Chia sẻ đồ dùng không còn nhu cầu; giá trị miễn phí phải được thể hiện rõ là `0đ` hoặc `Miễn phí`.

**Lưu ý về danh mục Dịch Vụ:** Giao diện hiện có thể hiển thị mục `Dịch Vụ`, nhưng tài liệu nghiệp vụ nền tảng chưa mô tả chi tiết nhóm này. Hãy giữ nguyên giao diện/chức năng đã có; không tự nghĩ ra danh mục con, quy trình đăng tin hoặc quy tắc giao dịch cho Dịch Vụ nếu chưa được người dùng xác nhận.

---

## 3. Quy chuẩn Công nghệ (Tech Stack Constraints)

- **Ngôn ngữ lập trình:** 100% Java.
- **Phiên bản Java:** JDK 17 / Android Studio JBR.
- **Giao diện:** Android XML Layout kết hợp ViewBinding.
- **Build:** Gradle Kotlin DSL (`.kts`), Android Gradle Plugin 9.x.
- **SDK theo cấu hình dự án hiện tại:** `compileSdk 37`, `targetSdk 36`, `minSdk 24`.
- **Thư viện chính được phép ưu tiên:**
  - AndroidX: AppCompat, Material Components/Material 3 phù hợp cấu hình dự án, ConstraintLayout, RecyclerView, ViewPager2, CardView.
  - Glide: tải và hiển thị ảnh.
  - Gson: xử lý JSON.
- Không tự ý chuyển sang Kotlin, Jetpack Compose, Flutter, React Native hoặc framework hybrid.
- Không tự ý nâng/hạ phiên bản Gradle, AGP, SDK hoặc thư viện nếu không cần thiết.
- Trước khi thêm dependency, kiểm tra thư viện hiện có và khả năng giải quyết vấn đề bằng API/thành phần sẵn có.
- Không thêm thư viện chỉ để xử lý một tác vụ nhỏ nếu có giải pháp đơn giản, ổn định trong Android SDK.
- Không sửa `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, manifest hoặc cấu hình build nếu yêu cầu không cần đến.

### 3.1. Thư mục dự án

- **Thư mục chuẩn duy nhất:** `D:\Projects\ProjectAndroidStudio\CampusShare`
- Toàn bộ thao tác lập trình, biên dịch Gradle và chạy trên Android Studio đều thực hiện trên thư mục này.

---

## 4. Quy tắc Kiến trúc & Chất lượng Code

### 4.1. Nguyên tắc chung

- Đọc cấu trúc dự án và code liên quan trước khi chỉnh sửa.
- Ưu tiên mở rộng kiến trúc hiện có thay vì tạo một kiến trúc mới song song.
- Giữ code dễ đọc, dễ bảo trì, đúng trách nhiệm của từng lớp.
- Tránh tạo class, helper, layout hoặc resource trùng lặp.
- Không viết toàn bộ logic của ứng dụng vào một Activity.
- Không dùng các giải pháp tạm bợ như hard-code dữ liệu nghiệp vụ ở nhiều nơi.
- Không xóa code cũ chỉ vì chưa hiểu chức năng của nó. Hãy truy vết nơi sử dụng trước.
- Không thay đổi public method, key Intent, ID resource, tên ViewBinding hoặc cấu trúc dữ liệu đang được sử dụng nếu không có lý do rõ ràng.

### 4.2. Java

- Đặt tên class theo `PascalCase`; method và biến theo `camelCase`; hằng số theo `UPPER_SNAKE_CASE`.
- Method nên ngắn gọn, thực hiện một nhiệm vụ rõ ràng.
- Tránh lồng nhiều tầng `if/else`; ưu tiên tách hàm khi cần.
- Dùng `try/catch` có mục đích; không nuốt exception hoặc để catch rỗng.
- Kiểm tra `null`, dữ liệu đầu vào và trạng thái Activity/Fragment phù hợp.
- Không thực hiện tác vụ nặng trên Main Thread.
- Không tạo Thread/Executor mới tùy tiện nếu dự án đã có cơ chế xử lý bất đồng bộ.
- Không giữ reference đến Activity, Fragment hoặc View lâu hơn vòng đời của chúng.
- Không để `Context`, binding hoặc listener gây memory leak.

### 4.3. XML & ViewBinding

- Dùng ViewBinding theo cách dự án đang cấu hình; không dùng `findViewById` tràn lan.
- Đặt ID có ý nghĩa, nhất quán và dễ tìm kiếm.
- Ưu tiên `ConstraintLayout` hoặc layout phù hợp với cấu trúc thực tế; không lồng layout sâu không cần thiết.
- Không đặt kích thước, màu sắc, text lặp lại trực tiếp trong nhiều XML nếu có thể đưa vào resource dùng chung.
- Dùng `dp` cho kích thước/bố cục, `sp` cho cỡ chữ.
- Không dùng kích thước cố định để ép giao diện vừa một thiết bị cụ thể.
- Kiểm tra các trạng thái: nội dung dài, ảnh lỗi, dữ liệu trống, màn hình nhỏ và bàn phím đang mở.
- Không đổi ID XML đang được Java/ViewBinding tham chiếu nếu chưa cập nhật toàn bộ nơi sử dụng.

### 4.4. RecyclerView & danh sách

- Tách Adapter và ViewHolder hợp lý.
- Không gọi tải ảnh hoặc truy vấn dữ liệu nặng trực tiếp trong `onBindViewHolder`.
- Dùng Glide và placeholder/error drawable phù hợp.
- Đảm bảo danh sách xử lý đúng khi không có dữ liệu, tải dữ liệu và xảy ra lỗi.
- Không giữ vị trí item cũ nếu dữ liệu có thể thay đổi; dùng cơ chế cập nhật danh sách phù hợp.
- Tránh `notifyDataSetChanged()` nếu có thể cập nhật chính xác hơn mà không làm phức tạp code.

---

## 5. Design System & Quy tắc UI/UX

**Đây là nhóm quy tắc bắt buộc.** AI phải xem giao diện là một hệ thống thống nhất, không phải tập hợp các màn hình được thiết kế riêng lẻ.

### 5.1. Nguyên tắc thiết kế

- Phong cách chủ đạo: **Modern Minimalism / Premium Marketplace**.
- Cảm giác mong muốn: sạch sẽ, thân thiện, hiện đại, đáng tin cậy, dễ thao tác.
- Ưu tiên phân cấp thị giác rõ ràng, khoảng trắng hợp lý và nội dung dễ đọc.
- Không lạm dụng gradient, shadow, glassmorphism, animation hoặc hiệu ứng trang trí.
- Không thêm chi tiết chỉ để giao diện trông “đầy” hơn.
- Mỗi thành phần phải có mục đích sử dụng rõ ràng.
- Giữ nhất quán giữa các màn hình về màu sắc, typography, bo góc, icon, khoảng cách và trạng thái tương tác.

### 5.2. Design Tokens

- Ưu tiên tái sử dụng màu sắc và resource đã tồn tại trong dự án.
- Các màu chủ đạo đã được ghi nhận gồm:
  - Primary: `#F83758`
  - Blue: `#4392F9`
  - Green: `#31B769`
- Đây là các màu tham chiếu từ thiết kế hiện tại; không tự ý thay toàn bộ bảng màu.
- Trước khi thêm màu mới, kiểm tra `colors.xml` và các resource liên quan.
- Gom các giá trị dùng chung vào resource phù hợp: `colors.xml`, `dimens.xml`, `strings.xml`, drawable và style/theme.
- Không tạo nhiều biến thể gần giống nhau nếu không có mục đích thị giác hoặc trạng thái cụ thể.
- Không hard-code cùng một giá trị màu/kích thước ở nhiều nơi.

### 5.3. Typography

- Dùng font hiện có của dự án nếu đã được thiết lập.
- Phân cấp rõ ràng giữa tiêu đề màn hình, tiêu đề khu vực, tiêu đề card, nội dung và chú thích.
- Ưu tiên khả năng đọc trên điện thoại; tránh chữ quá nhỏ, độ tương phản thấp hoặc font-weight thiếu nhất quán.
- Không tự ý thay font toàn ứng dụng khi chỉ chỉnh một màn hình.
- Dùng `sp` và kiểm tra khi người dùng tăng cỡ chữ hệ thống.

### 5.4. Spacing, kích thước & bo góc

- Duy trì hệ thống khoảng cách có quy luật; ưu tiên tái sử dụng dimens hiện có.
- Căn lề, khoảng cách giữa các thành phần và padding phải nhất quán.
- Không đặt các thành phần quá sát nhau hoặc quá chật.
- Dùng bo góc có chủ đích và thống nhất theo loại component.
- Không dùng quá nhiều kiểu bo góc khác nhau trong cùng một màn hình.
- Shadow phải nhẹ và chỉ dùng khi cần thể hiện phân lớp.

### 5.5. Icon & hình ảnh

- Dùng một phong cách icon thống nhất: cùng ngôn ngữ nét, độ dày và tỷ lệ.
- Ưu tiên vector drawable hoặc icon resource hiện có.
- Không trộn icon outline, filled và emoji tùy tiện trong cùng một nhóm chức năng.
- Ảnh bài đăng phải có tỷ lệ hiển thị nhất quán, có placeholder và trạng thái lỗi.
- Dùng ảnh thật/ảnh phù hợp nghiệp vụ; không tự tạo ảnh minh họa sai nội dung sản phẩm.
- Không kéo giãn ảnh làm biến dạng chủ thể.

### 5.6. Trạng thái & khả năng thao tác

Mọi màn hình có dữ liệu hoặc tương tác cần xem xét các trạng thái phù hợp:
- Loading.
- Success/có dữ liệu.
- Empty/chưa có dữ liệu.
- Error/lỗi tải hoặc xử lý.
- Disabled/không khả dụng.
- Selected/đang chọn.
- Validation error/dữ liệu nhập không hợp lệ.

Các nút và vùng chạm phải đủ lớn, dễ thao tác bằng ngón tay. Không chỉ dùng màu sắc để biểu đạt trạng thái; cần có nhãn, icon hoặc tín hiệu bổ sung khi cần.

### 5.7. Quy trình chỉnh sửa UI

Khi được yêu cầu chỉnh một component/màn hình:
1. Tìm đúng Activity/Fragment, XML, Adapter, drawable và resource liên quan.
2. Đọc giao diện hiện tại và xác định những phần đang hoạt động tốt.
3. Xác định rõ phạm vi chỉnh sửa.
4. Nếu yêu cầu có nhiều cách hiểu hoặc ảnh hưởng lớn đến thiết kế, trình bày phương án trước khi sửa.
5. Chỉ sửa những phần nằm trong phạm vi yêu cầu.
6. Giữ nguyên luồng nghiệp vụ và chức năng đang hoạt động.
7. Kiểm tra trên kích thước màn hình phù hợp và đối chiếu ảnh trước/sau nếu có thể.
8. Báo cáo rõ file đã thay đổi và kết quả xác minh.

**Không được:**
- Tự ý redesign toàn bộ màn hình khi người dùng chỉ yêu cầu polish một component.
- Tự ý đổi màu thương hiệu, thứ tự danh mục, nội dung hoặc điều hướng.
- Tự thêm animation, gradient, shadow nặng hoặc thành phần trang trí không được yêu cầu.
- Xóa chức năng để làm giao diện đơn giản hơn.
- Tạo màn hình demo thay thế cho màn hình thật trong dự án.

---

## 6. Quy tắc Nghiệp vụ & Điều hướng

### 6.1. Bottom Navigation

Theo thiết kế đã xác định:
- Tab 1: **Trang chủ** — khám phá tổng hợp các chuyên mục.
- Tab 2: **Tìm kiếm / Khu vực** — lọc tin theo Tỉnh/Thành phố, Quận/Huyện, khoảng giá và các tiêu chí phù hợp.
- Nút tròn nổi ở giữa: **+ ĐĂNG TIN** — điểm bắt đầu luồng đăng bài.
- Tab 4: **Tin lưu** — danh sách bài đăng đã đánh dấu yêu thích.
- Tab 5: **Cá nhân** — hồ sơ, quản lý bài đăng và cài đặt.

Không tự ý thay đổi thứ tự, vai trò hoặc hành vi của các mục này khi chưa được yêu cầu.

### 6.2. Chi tiết bài đăng

Tùy loại bài đăng, màn hình chi tiết cần hiển thị đúng thông tin liên quan:
- Tiêu đề và hình ảnh.
- Mô tả.
- Giá hoặc trạng thái miễn phí.
- Tình trạng phù hợp với loại tin: còn hàng, đã bán/pass, đã tìm thấy hoặc trạng thái đã được nghiệp vụ xác định.
- Khu vực/địa chỉ theo mức thông tin được người đăng cung cấp.
- Thông tin người đăng và phương thức liên hệ.

Các hành động đã định hướng:
- Gọi điện: `Intent.ACTION_DIAL`.
- Nhắn tin Zalo/SMS theo khả năng và cấu hình thực tế của thiết bị.
- Chỉ đường/bản đồ khi có dữ liệu vị trí hợp lệ.

Không hiển thị trạng thái không phù hợp với loại bài đăng. Không tự gán mọi tin vào cùng một bộ trạng thái.

### 6.3. Đăng tin

- Luồng đăng tin phải dễ hiểu, giảm số bước không cần thiết.
- Chỉ yêu cầu thông tin thực sự cần cho loại bài đăng.
- Kiểm tra dữ liệu bắt buộc và định dạng trước khi lưu/gửi.
- Hiển thị lỗi gần trường nhập liệu tương ứng.
- Không tự ý đặt ra quy tắc phí, xác minh, kiểm duyệt hoặc giao dịch nếu chưa có yêu cầu nghiệp vụ.

---

## 7. Bảo mật & Quyền riêng tư Android

- Chỉ yêu cầu quyền Android khi tính năng thực sự cần.
- Giải thích mục đích quyền truy cập bằng ngữ cảnh rõ ràng; không yêu cầu hàng loạt quyền ngay khi mở app.
- Xử lý trường hợp người dùng từ chối quyền và cung cấp phương án phù hợp.
- Không ghi mật khẩu, token, thông tin xác thực hoặc dữ liệu riêng tư vào Logcat.
- Không hard-code API key, secret hoặc thông tin xác thực trong source code.
- Không tự ý công khai số điện thoại, địa chỉ chính xác hoặc dữ liệu cá nhân ngoài mục đích người dùng đã đồng ý.
- Dùng `Intent.ACTION_DIAL` thay vì tự động gọi điện trực tiếp.
- Kiểm tra dữ liệu trước khi đưa vào Intent, URI hoặc truy vấn.
- Không vô hiệu hóa cơ chế bảo mật Android để né lỗi.
- Nếu dự án có backend hoặc lưu trữ từ xa, không giả định dữ liệu đã được bảo vệ; phải kiểm tra cơ chế xác thực và phân quyền hiện có trước khi sửa.

---

## 8. Quy trình Làm việc của AI Agent

### 8.1. Trước khi code

1. Đọc yêu cầu và xác định kết quả người dùng mong muốn.
2. Kiểm tra cấu trúc dự án, file liên quan và cách triển khai hiện tại.
3. Xác định phạm vi: file nào cần đọc, file nào có thể cần sửa.
4. Tìm component/resource/hàm có sẵn để tái sử dụng.
5. Kiểm tra các phụ thuộc có thể bị ảnh hưởng.
6. Với thay đổi lớn hoặc yêu cầu chưa rõ, đưa ra kế hoạch ngắn gọn trước khi triển khai.

### 8.2. Trong khi code

- Thực hiện theo từng phần nhỏ, có thể kiểm tra được.
- Ưu tiên diff nhỏ, dễ review và dễ rollback.
- Không sửa lan sang module không liên quan.
- Không thay đổi nhiều lớp kiến trúc cùng lúc nếu không cần thiết.
- Không xóa file hoặc resource khi chưa kiểm tra nơi sử dụng.
- Không tạo dữ liệu giả để che giấu việc tính năng chưa được triển khai.
- Không thay thế code thật bằng TODO, mock hoặc hard-code rồi báo hoàn thành.
- Nếu phát hiện lỗi tồn tại từ trước ngoài phạm vi, báo cáo riêng; không tự ý mở rộng phạm vi sửa chữa lớn.

### 8.3. Sau khi code

1. Kiểm tra lỗi cú pháp, import, resource và ViewBinding.
2. Kiểm tra các nơi tham chiếu đến class, method, ID hoặc resource đã thay đổi.
3. Build dự án theo lệnh chuẩn tại Mục 10.
4. Nếu có thể, chạy ứng dụng hoặc kiểm tra màn hình thực tế.
5. Kiểm tra hồi quy các luồng liên quan.
6. Báo cáo đúng kết quả, nêu rõ phần nào đã kiểm tra và phần nào chưa thể kiểm tra.

### 8.4. Khi sửa lỗi

- Tái hiện hoặc xác định điều kiện gây lỗi trước khi sửa.
- Tìm nguyên nhân gốc, không chỉ xử lý biểu hiện bên ngoài.
- Đọc Logcat/stack trace và kiểm tra luồng dữ liệu liên quan.
- Không thêm `try/catch` rộng, delay tùy tiện hoặc điều kiện bỏ qua lỗi chỉ để app không crash.
- Sau khi sửa, kiểm tra cả trường hợp gây lỗi và luồng bình thường.
- Nếu chưa xác định được nguyên nhân, nêu giả thuyết và bằng chứng; không tuyên bố đã xử lý dứt điểm.

---

## 9. Quy tắc Phân tích & Thay đổi Phạm vi

- Tuân thủ chính xác yêu cầu mới nhất của người dùng.
- Không suy diễn rằng yêu cầu chỉnh UI đồng nghĩa với được phép thay đổi logic.
- Không suy diễn rằng yêu cầu sửa một màn hình đồng nghĩa với được phép đổi toàn bộ hệ thống thiết kế.
- Nếu yêu cầu mâu thuẫn với cấu trúc hoặc nghiệp vụ hiện tại, chỉ ra mâu thuẫn trước khi thực hiện thay đổi có rủi ro.
- Khi có nhiều giải pháp, ưu tiên giải pháp:
  1. Ít thay đổi nhất.
  2. Tận dụng code/resource hiện có.
  3. Ít dependency mới.
  4. Dễ bảo trì và kiểm thử.
  5. Không làm hỏng hành vi cũ.
- Không tự ý thực hiện thao tác phá hủy dữ liệu, xóa hàng loạt, ghi đè thư mục hoặc thay đổi cấu hình quan trọng.
- Với thao tác có nguy cơ mất dữ liệu hoặc khó khôi phục, phải xin xác nhận trước.

---

## 10. Quy tắc Kiểm thử & Xác minh (Verification Rules)

Bất kỳ thay đổi nào về Java, XML, resource hoặc cấu hình build đều phải được kiểm tra biên dịch bằng lệnh:

```powershell
$env:JAVA_HOME = "D:\AndroidStudio\jbr"
Set-Location "D:\Projects\ProjectAndroidStudio\CampusShare"
.\gradlew.bat assembleDebug
```

### 10.1. Tiêu chuẩn xác nhận

- Chỉ được báo **BUILD SUCCESSFUL** khi lệnh build thực sự trả về kết quả đó.
- Nếu build thất bại, phải báo **BUILD FAILED**, nêu lỗi chính và không được tuyên bố hoàn thành.
- Nếu không thể chạy build (thiếu môi trường, SDK, thiết bị hoặc quyền truy cập), phải nói rõ chưa xác minh được.
- Không suy đoán code biên dịch thành công chỉ dựa trên việc đã đọc code.
- Không xóa hoặc bỏ qua test để làm cho build có vẻ thành công.

### 10.2. Kiểm tra bổ sung

Tùy phạm vi thay đổi, kiểm tra:
- Màn hình có mở được không.
- Điều hướng có hoạt động không.
- Nút bấm và sự kiện có hoạt động không.
- Danh sách có hiển thị đúng dữ liệu không.
- Ảnh có placeholder/error state không.
- Dữ liệu trống và dữ liệu dài có làm vỡ giao diện không.
- Quyền Android có được xử lý đúng không.
- Các màn hình liên quan có bị ảnh hưởng không.

Build thành công không đồng nghĩa mọi chức năng đã hoạt động đúng. Phải phân biệt rõ **đã build**, **đã chạy**, **đã kiểm thử thủ công** và **đã kiểm thử tự động**.

---

## 11. Quy tắc Báo cáo Kết quả

Sau mỗi tác vụ code, báo cáo ngắn gọn theo cấu trúc:

### Đã thực hiện
- Nêu những thay đổi chính.

### File đã thay đổi
- Liệt kê đường dẫn file và mục đích thay đổi.

### Kiểm chứng
- Build: `BUILD SUCCESSFUL` / `BUILD FAILED` / `NOT RUN`.
- Nêu rõ kiểm tra bổ sung đã thực hiện.
- Nêu lỗi còn tồn tại hoặc phần chưa thể xác minh.

### Lưu ý
- Nêu rủi ro, điểm cần người dùng quyết định hoặc bước tiếp theo (nếu có).

Không liệt kê file không thực sự thay đổi. Không dùng các câu chung chung như “đã tối ưu toàn bộ hệ thống” nếu chỉ sửa một vài component.

---

## 12. Nguyên tắc Ưu tiên Cuối cùng

Khi các yêu cầu có vẻ xung đột, áp dụng thứ tự ưu tiên:

1. An toàn dữ liệu và bảo mật người dùng.
2. Yêu cầu cụ thể mới nhất của người dùng.
3. Không phá vỡ nghiệp vụ và chức năng đang hoạt động.
4. Tuân thủ Tech Stack và cấu trúc dự án.
5. Tính nhất quán của Design System.
6. Chất lượng code, khả năng bảo trì và hiệu năng.
7. Tối ưu thẩm mỹ hoặc hiệu ứng bổ sung.

**Quy tắc cốt lõi:** Không tự ý làm nhiều hơn yêu cầu. Không đánh đổi tính ổn định để lấy giao diện bắt mắt. Không báo cáo điều chưa được kiểm chứng. Mọi thay đổi phải có lý do, đúng phạm vi và có thể giải thích được.
