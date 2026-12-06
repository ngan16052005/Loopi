# Kết nối Firebase Authentication và Firestore cho Loopi

Cập nhật hiện trạng: **19/11/2026**. Loopi dùng Firebase Authentication cho tài
khoản email/mật khẩu, Firestore cho hồ sơ riêng `userProfiles/{uid}`, tin đăng
`listings` và registry ảnh `photoAssets`. Bản chính dùng project
`campusshare-bfa0b`, package `com.campus.share`; staging có cấu hình riêng.

**Ảnh bản chính đã hoạt động và được kiểm chứng thật:** Android main tải/đọc,
retry, đăng/sửa tin, gỡ ảnh và xác nhận xóa CDN qua Cloudinary + Worker production.
Không cần chuyển luồng ảnh hiện tại sang Firebase Storage hoặc bật billing để
hoàn tất bước đã chọn này. Xem giới hạn cleanup và bằng chứng tại
[CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md).

**Xóa tài khoản hiện có luồng dọn dữ liệu trước Auth:** Worker production version
`b300111a-4821-4521-a8ac-0b8f72be1c6f` và Rules ruleset
`550fca61-9327-4971-99dc-9c69a07b5e58` đã deploy; Rules đọc lại khớp source.
Gateway đạt **59/59 mỗi cấu hình**, Rules đạt **164/164 mỗi source**; live
production xóa tài khoản đạt **8/8**, có giữ nội dung chat của đối phương và xác
nhận cả hai URL ảnh thử thật trả 404. Người dùng mở lại dialog, nhập lại mật khẩu
để tiếp tục khi chưa xong; không có tác vụ chạy nền tự hoàn tất. Phạm vi dữ liệu
giữ lại, lỗi upload chưa rõ kết quả và bằng chứng ở
[ACCOUNT_DELETION.md](ACCOUNT_DELETION.md).

**Mốc kiểm chứng chat trước đợt xóa tài khoản:** source `chatRooms` đã có Rules giới hạn đúng hai
người tham gia, liên kết nguyên tử message/preview và quarantine collection
legacy. Rules local đạt **133/133 staging, 150/150 production**, không bỏ qua.
IDE build, **58/58 unit**, **25/25 Android local** đã đạt; Rules chat production
đã deploy và đối chiếu published Rules khớp source. **Live chat production đạt
1/1 trong 13,219 giây**; tin đăng, ba tài khoản Auth, một phòng và hai messages
của ca chat đã dọn và kiểm tra. Xem [CHAT_BACKEND_SETUP.md](CHAT_BACKEND_SETUP.md).

Các mục **kiểm chứng ngày 16–17/11** và giả định **Firebase Storage** dưới đây là
lịch sử triển khai/emulator. Storage chưa bật ở staging không còn là blocker của
luồng ảnh Cloudinary main. Không dùng số test hoặc lệnh deploy lịch sử làm trạng
thái mới nhất; report/block cục bộ chưa phải backend quản trị.

## Cấu hình dự án

1. Mở Firebase Console, chọn dự án của bạn và thêm ứng dụng Android có package **`com.campus.share`**. Package phải trùng `applicationId` trong `app/build.gradle.kts`.
2. Tải **`google-services.json`** của ứng dụng Android đó. Đặt tệp tại **`app/google-services.json`**. Giữ đúng tên, không thêm hậu tố như `(1)`.
3. Trong **Authentication → Sign-in method**, bật nhà cung cấp **Email/Password**. Trong **Templates**, kiểm tra email xác minh và email khôi phục mật khẩu; dùng địa chỉ gửi/tên hiển thị phù hợp với Loopi.
4. Sync Gradle, chạy lại app rồi kiểm tra đăng ký, gửi xác minh, đăng nhập, khôi phục mật khẩu, đổi mật khẩu sau xác thực lại và đăng xuất bằng tài khoản thử của bạn.

Không đặt khóa service account hoặc Firebase Admin SDK trong ứng dụng Android. `google-services.json` là cấu hình ứng dụng, chứa các định danh không bí mật; tệp vẫn được bỏ qua trong Git để từng môi trường tự cung cấp cấu hình. Bảo vệ dữ liệu production phụ thuộc vào Security Rules đã được rà soát và deploy; rules có trong source không tự áp dụng lên Firebase project.

## Debug và release

| Cấu hình | Debug | Release |
|---|---|---|
| Không có JSON | Dừng ở bước Google Services; cần cấu hình Firebase để build app | Dừng ở bước kiểm tra Google Services |
| Chỉ có `app/src/debug/google-services.json` | Dùng dự án debug | Dừng vì không có cấu hình release |
| Có `app/google-services.json` | Dùng cấu hình chung nếu không có cấu hình debug riêng | Dùng cấu hình chung nếu không có cấu hình release riêng |
| Có `app/src/release/google-services.json` | Cần cấu hình chung hoặc debug riêng để xác thực | Dùng cấu hình release |

Google Services kiểm tra JSON và tìm client khớp package. Cả debug và release đều yêu cầu JSON hợp lệ. JSON sai hoặc không khớp package làm build thất bại. Kiểm tra release bắt đầu từ `preReleaseBuild`; cấu hình chỉ dành cho debug không được dùng làm cấu hình release.

Lệnh kiểm tra từ terminal đã cấu hình JDK:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:preReleaseBuild
```

Dependency Firebase hiện có `firebase-auth`, `firebase-firestore` và
`firebase-storage`. Ảnh chọn mới dùng Cloudinary qua Worker production, được
chuẩn hóa JPEG tối đa 1600 px/2 MiB trước khi tải. SDK/Rules Storage được giữ cho
ảnh Firebase cũ và kiểm thử emulator; các yêu cầu Blaze/bucket trong lịch sử
Storage không phải yêu cầu để chạy luồng Cloudinary hiện tại. Build release
thành công không chứng minh mọi chức năng đã đủ điều kiện vận hành thực tế.

## Phạm vi dữ liệu marketplace hiện tại

- Collection Firestore là **`listings`**. Mỗi tài liệu dùng ID ổn định do ứng dụng giữ trong nháp tạo tin.
- Tài liệu công khai gồm `sellerUid`, tên người bán, tiêu đề, mô tả, giá, khu vực, loại tin, trạng thái `ACTIVE`/`SOLD`, thời điểm tạo/cập nhật và tối đa năm tham chiếu ảnh. Gallery mới dùng `photos` với provider Cloudinary/Firebase; khi ghi gallery này, `imagePaths` cũ được đặt rỗng. Tin cũ chỉ có `imagePaths` vẫn đọc tương thích. Chi tiết namespace/version/lifecycle ở [CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md). Rules cho mọi người đọc tin `ACTIVE`; chỉ chủ tin được tạo, sửa, đóng hoặc xóa.
- Tài liệu `listings` công khai không chứa số điện thoại, email liên hệ, địa chỉ riêng, URI ảnh cục bộ, đường dẫn file trong máy hoặc nội dung chat. Thông tin liên hệ của tài khoản nằm riêng trong `userProfiles/{uid}`. Ảnh Cloudinary đã công bố hiển thị bằng HTTPS cho người xem; hồ sơ minh họa và ảnh avatar cục bộ không phải dữ liệu hồ sơ đã đồng bộ.
- Danh sách đã lưu vẫn lưu ID trên thiết bị. Khi mở màn Tin đã lưu, ứng dụng đọc từng ID và chỉ hiển thị tin đồ cũ còn `ACTIVE`; tin đã đóng, đã xóa hoặc ID local không được đưa vào kết quả cloud.
- Sau khi tải thành công, Trang chủ, Khám phá và Tin đã lưu dùng kết quả cloud để quyết định các tin cloud được hiển thị. Bản local của tin cloud không còn trong kết quả không được ghép trở lại; ảnh/số điện thoại trên máy vẫn được giữ để dùng cục bộ. Dữ liệu mẫu chỉ có trên máy và cơ chế dự phòng khi chưa tải được cloud vẫn được giữ. Màn quản lý tin của tôi dùng cách ghép riêng vì truy vấn chỉ lấy 50 tin đầu tiên, nên thiếu một ID trong trang đó không chứng minh tin đã bị xóa.
- Form tạo/sửa tin đồ cũ kiểm tra khu vực tối đa 160 ký tự và giá tối đa 100 tỷ đồng, khớp giới hạn Rules. Nháp có khu vực quá dài vẫn mở được để người dùng sửa; ứng dụng báo lỗi ở trường khu vực trước bước xem trước/đăng tin.
- Các lần tải mới dùng `Source.SERVER` để không coi cache Firestore là một lần đồng bộ thành công. Cache danh sách trong bộ nhớ vẫn có thời hạn 30 giây; nút **Thử lại** bỏ qua cache. Khi tải lỗi, Home/Tin đã lưu giữ nội dung sẵn có và báo rõ chưa tải được dữ liệu mới.
- Tạo/sửa/đóng/xóa tin kiểm tra đọc server trước khi chạy transaction; transaction đọc lại tài liệu để bảo vệ thay đổi đồng thời. Thêm một lượt đọc tài liệu server cho mỗi lần mutation so với transaction đơn thuần. Khi offline, yêu cầu thất bại thay vì âm thầm xếp hàng để ghi sau; form giữ nháp và gắn lại request sau xoay màn hình để phục hồi nút thử lại.
- Chọn tối đa năm ảnh sản phẩm, ảnh đầu tiên là bìa. File chọn mới tối đa 20 MiB được xử lý ngoài main thread, chuẩn hóa EXIF và nén JPEG tối đa 1600 px/2 MiB. Upload lỗi giữ form/nháp để thử lại. Gỡ/xóa ảnh Cloudinary dùng registry `PENDING -> ACTIVE -> RETIRED -> DELETED`; cleanup theo owner có giới hạn, chưa có global scheduler/reconciliation. Mô tả “chưa tự xóa ảnh Storage” ở lịch sử cũ không áp dụng cho kết quả Cloudinary production đã kiểm chứng.

## Lịch sử ảnh Firebase Storage — kiểm chứng ngày 17/11/2026

> Phần này giữ kết quả của hướng Storage/emulator trước đây. Trạng thái hiện tại
> là Cloudinary production đã kiểm chứng ngày 19/11; xem [CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md).
> Những câu “cần bật Blaze”, “chưa sẵn sàng” hoặc “chưa dọn ảnh” trong mục lịch sử
> không mô tả luồng Cloudinary main hiện tại.

Code có bộ chọn tối đa5 ảnh, ảnh bìa/sắp xếp/xóa, import ngoài main thread tối đa20MiB/ảnh, xử lý hướng EXIF và nén JPEG1600px/2MiB. Upload hoàn tất trước khi transaction ghi tin; retry dùng SHA-256 để tái sử dụng đối tượng đã tải. Firestore là nguồn chính cho ảnh đã công khai (kể cả danh sách rỗng); tin cũ chưa có trường ảnh vẫn giữ ảnh local của chủ tin. Số điện thoại, email và địa chỉ riêng không được gửi lên tài liệu công khai. Avatar chưa được đồng bộ.

Đã đạt **72/72 Firestore Rules**, **9/9 Storage Rules**, **32/32 unit tests**, **15/15 Android integration**, **7/7 UI hồi quy**, **6/6 auth/cooldown**; debug/staging/test APK build thành công. Log lần lượt `.freebuff/listing-photo-firestore-tests.log`, `.freebuff/listing-photo-storage-tests.log`, `app/build/test-results/testDebugUnitTest/`, `.freebuff/account-profile-regression.log`, `.freebuff/profile-ui-tests.log`, `.freebuff/account-completion-auth-tests.log`. Các ca Android dùng AVD QA riêng; không sửa phiên mặc định và không gửi email thật.

Chỉ triển khai **Firestore Rules staging**, sau khi đối chiếu baseline và snapshot; `.freebuff/photo-staging-after.json` xác nhận `matchesLocal=true`. Không sửa production. Kiểm tra chỉ đọc `.freebuff/photo-storage-staging-status.json` ghi `billingEnabled=false`, Storage API bị tắt và bucket rỗng. Cần chủ dự án bật Blaze/Storage, tạo bucket rồi mới deploy `storage.rules` và kiểm tra ảnh trên staging thật. [Hướng dẫn Firebase](https://firebase.google.com/docs/storage/android/start).

Giới hạn hiện tại: ảnh là sản phẩm công khai, vẫn đọc được bằng URL sau khi tin đóng/xóa; ảnh bị bỏ khỏi tin và upload chưa commit chưa được tự dọn. Chưa có tác vụ server dọn ảnh không dùng, quota theo người đăng hoặc kiểm duyệt ảnh; cần hoàn thiện trước production. Khi đổi tài khoản trong lúc upload, tác vụ upload bị chặn/hủy; chưa kiểm chứng đổi tài khoản giữa lúc Firestore commit.

## Hồ sơ riêng theo tài khoản

`UserProfileRepository` đọc và lưu đúng tài liệu **`userProfiles/{uid}`** của tài khoản Firebase đang đăng nhập. Hồ sơ không tự nhập dữ liệu minh họa của khách và không được dùng như hồ sơ người bán công khai. Tài liệu có đúng tám trường:

| Trường | Kiểu và giới hạn |
|---|---|
| `displayName` | Chuỗi bắt buộc, tối đa 80 ký tự, không chỉ có khoảng trắng. |
| `contactEmail` | Chuỗi tùy chọn, tối đa 254 ký tự; nếu có phải đúng định dạng email. |
| `phone` | Chuỗi tùy chọn; dữ liệu nhập tối đa 32 ký tự, được chuẩn hóa thành 9–11 chữ số ASCII trước khi lưu. |
| `address` | Chuỗi tùy chọn, tối đa 300 ký tự. |
| `city` | Chuỗi tùy chọn, tối đa 160 ký tự. |
| `revision` | Số nguyên bắt đầu từ 1 khi tạo và tăng đúng 1 sau mỗi lần cập nhật. |
| `createdAt` | Timestamp máy chủ khi tạo; không thay đổi khi sửa. |
| `updatedAt` | Timestamp máy chủ của lần ghi thành công gần nhất. |

Rules chỉ cho đúng UID đọc một tài liệu, tạo hoặc cập nhật hồ sơ của mình khi chưa có marker xóa tài khoản; từ chối liệt kê collection. Xóa hồ sơ chỉ được phép trong luồng có marker của đúng UID và xác thực gần đây, theo [ACCOUNT_DELETION.md](ACCOUNT_DELETION.md). Không chấp nhận trường thêm như quyền quản trị, trạng thái xác minh email, mật khẩu hoặc URI ảnh. `contactEmail` là **email liên hệ riêng**, không thay đổi email đăng nhập hay trạng thái xác minh của Firebase Authentication.

Đọc hồ sơ luôn dùng `Source.SERVER`; chỉ coi hồ sơ chưa tồn tại sau một lần đọc server thành công. Hồ sơ mới có bản nháp trống, có thể gợi ý email tài khoản vào ô email liên hệ. Lỗi tải không được coi là hồ sơ mới và không chuyển sang dữ liệu mẫu. Màn sửa khóa các trường trước lần tải thành công; khi lỗi có thao tác thử lại.

Lưu hồ sơ kiểm tra phiên đăng nhập, validation và kết nối server trước transaction; transaction đọc lại và so sánh `revision` đã tải với phiên bản hiện tại. Hai bản sửa cùng phiên bản không thể cùng ghi đè thành công. Form giữ bản nháp khi lỗi hoặc xung đột, yêu cầu người dùng xác nhận tải hồ sơ mới trước khi thay bản nháp; chỉ báo lưu thành công sau phản hồi máy chủ. ViewModel giữ request/nháp khi xoay màn hình; trạng thái phục hồi gắn với UID. Đăng xuất hoặc đổi tài khoản đóng form cũ, tránh khôi phục dữ liệu của tài khoản trước.

Màn Tài khoản dùng tên/khu vực từ hồ sơ riêng; form tạo tin có thể điền sẵn tên, điện thoại và khu vực từ hồ sơ nhưng không ghi đè ô người dùng đã sửa. Nháp tạo tin của người đăng nhập được tách theo Firebase project và UID; khách tiếp tục dùng `post_draft_v1`. Avatar vẫn là ảnh cục bộ, được lưu qua `ProfileAvatarStore` theo project/UID sau khi hồ sơ lưu thành công; không gửi URI hoặc nội dung ảnh lên Firestore. Ảnh sản phẩm chọn mới được đồng bộ qua Cloudinary; ảnh Firebase cũ giữ khả năng đọc tương thích. Avatar vẫn cục bộ, chưa có upload avatar qua backend ảnh.

Phần tích hợp này đã được kiểm thử Rules, SDK/repository và UI đăng nhập với Firebase Emulator. Rules `userProfiles` đã triển khai staging và production ngày 17/11. Khi hồ sơ chưa tải được, form hiện ngay email đăng nhập cùng trạng thái/nút thử lại; chỉ đề nghị **Tạo hồ sơ** sau khi server xác nhận chưa có tài liệu. Tên/email Auth chỉ gợi ý ban đầu, dữ liệu hồ sơ server được ưu tiên kể cả email liên hệ để trống. Nhãn hoàn thiện hồ sơ trên trang Tài khoản mở đúng form bổ sung.

Màn trạng thái tài khoản sau đăng nhập cũng đọc hồ sơ từ server: hiện **Hoàn thiện hồ sơ** khi chưa có tài liệu, hoặc tên/khu vực và **Chỉnh sửa hồ sơ** khi đã lưu. Quay về từ form sẽ tải lại thông tin; nếu tải lỗi, giữ tóm tắt vừa tải thành công trong ViewModel và hiện **Thử tải hồ sơ**. Nút hồ sơ khóa trong lúc tải/xử lý xác minh, còn người dùng có thể tiếp tục mở Loopi khi việc tải hồ sơ lỗi. Listener theo dõi phiên chỉ hoạt động lúc màn hình đang mở; đổi UID/đăng xuất đóng nội dung cũ và về đăng nhập.

Ảnh sản phẩm hiện dùng Cloudinary production đã kiểm chứng tải/đọc/gỡ/xóa thật
ngày 19/11. Storage Emulator vẫn phục vụ hồi quy ảnh Firebase cũ. Trạng thái
staging Storage chưa có billing/API/bucket là kết quả lịch sử, không phủ nhận
luồng Cloudinary main; xem [CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md).

## Rules và index Firestore

Source staging nằm ở [firestore.rules](firestore.rules),
[firestore.indexes.json](firestore.indexes.json), [firebase.json](firebase.json).
Production dùng riêng [firestore.production.rules](firestore.production.rules),
[firestore.production.indexes.json](firestore.production.indexes.json) và
[firebase.production.json](firebase.production.json). Production đã nhận schema
`listings`/`photoAssets` trong đợt Cloudinary main ngày 19/11; ba composite
indexes ảnh/tin đều READY. Source chat mới hiện đạt **133/133 staging, 150/150
production** ở local. Rules chat production đã deploy và được xác nhận
`matchesLocal=true`; live chat đạt 1/1, fixtures chat đã dọn sạch. Năm cây legacy
`users/posts/conversations/notifications/reviews` đã chuyển sang deny-all,
giữ dữ liệu; khối listing/photoAssets/userProfiles giữ nguyên.

**Không dùng cấu hình staging để ghi đè Rules production.** Các lệnh deploy
staging bên dưới được giữ từ hướng dẫn trước; không chạy lại với source mới khi
Worker staging còn vòng đời ảnh cũ. Xem quy trình đối chiếu drift, deploy chỉ
production Rules và trạng thái thực tế ở [CHAT_BACKEND_SETUP.md](CHAT_BACKEND_SETUP.md).

Trước khi deploy, mở Firebase Console và xác nhận đúng project, database Cloud Firestore ở Native mode, Authentication Email/Password đã bật, và Rules hiện được publish trên Console. Tạo database ở **Production mode** để khởi đầu từ chối truy cập, sau đó đối chiếu Rules trên Console với `firestore.rules` trong source. Deploy bằng CLI sẽ thay thế Rules hiện tại của dự án bằng Rules trong source; dừng lại nếu chúng khác nhau mà chưa được rà soát. Sau khi kiểm tra diff, đăng nhập Firebase CLI rồi chạy từ thư mục dự án:

```powershell
npx --no-install firebase login
npx --no-install firebase deploy --project loopi-staging --only firestore --non-interactive
```

Lệnh trên triển khai cả Rules và composite indexes được khai báo trong `firebase.json` lên đúng staging. Nếu chỉ cần Rules hoặc index, thay phần `--only` bằng `firestore:rules` hoặc `firestore:indexes`, vẫn giữ `--project loopi-staging`. Không đưa service account hoặc Admin SDK vào APK. Rules thay đổi có thể cần thời gian ngắn để áp dụng cho truy vấn mới; không kiểm tra quyền bằng dữ liệu production chưa được chuẩn bị.

Chạy lại bộ test local từ thư mục dự án bằng Node.js 24.12 trở lên và JDK:

```powershell
# Ví dụ trên máy phát triển hiện tại; đổi đường dẫn nếu cài JDK ở nơi khác.
$env:JAVA_HOME = 'D:\AndroidStudio\jbr'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
npm ci
npm run test:firestore
npm run audit:high
```

Lệnh dùng `firebase-tools` trong `devDependencies`, khởi động Firestore Emulator
ở `127.0.0.1:8080` rồi tự dừng. Source staging hiện có **133 ca Rules**. Để kiểm
tra source production và 17 ca quarantine legacy, đặt rõ cả ba biến
`LOOPI_CHAT_RULES_FILE`, `LOOPI_LISTING_RULES_FILE`, `LOOPI_PROFILE_RULES_FILE`
theo hướng dẫn [CHAT_BACKEND_SETUP.md](CHAT_BACKEND_SETUP.md). Tất cả test Rules
này dùng project giả, không gửi request đến production.

## Cảnh báo phụ thuộc của bộ công cụ kiểm thử

Kiểm tra ngày **16/11/2026** bằng npm registry: từ **19 cảnh báo (5 high, 14 moderate)** xuống **14 moderate, 0 high, 0 critical**. Toàn bộ gói npm ở đây là `devDependencies` phục vụ Emulator/CLI, độc lập với các thư viện Android được Gradle đóng vào APK. Kết quả này không phải một cuộc kiểm tra bảo mật APK.

`package.json` ghim override riêng `@firebase/firestore → @grpc/grpc-js@1.14.7`, thay bản gRPC `1.9.16` mà Firestore JS kéo vào. Bản mới xử lý các advisory [kiểm tra chứng chỉ](https://github.com/advisories/GHSA-m9gg-hp2v-232j) và [lộ thông báo lỗi server](https://github.com/advisories/GHSA-f596-whhp-79r4). Không hạ Firebase xuống 9.x hoặc chạy `npm audit fix --force`; Firebase JS 13.x vẫn khớp peer dependency của `@firebase/rules-unit-testing@6.0.0`.

Các nguyên nhân gốc còn lại; số cảnh báo npm còn bao gồm các gói cha bị ảnh hưởng gián tiếp:

| Gói | Advisory và phạm vi đã rà | Hướng xử lý |
|---|---|---|
| `glob@10.5.0`, `minimatch` do glob kéo vào | [Hủy truy vấn glob](https://github.com/advisories/GHSA-3g3m-2fjr-6pw4), [khuếch đại mẫu](https://github.com/advisories/GHSA-g3hv-75wg-m249); dùng trong công cụ CLI | Chờ bản nâng cấp tương thích của các gói cha. Bản vá glob từ 14.0.2 thay đổi hành vi pattern/đường dẫn Windows; không ép đổi toàn bộ minimatch vì các gói khác dùng API cũ. |
| `@opentelemetry/core@1.30.1` trong Pub/Sub | [Cấp phát bộ nhớ khi đọc baggage](https://github.com/advisories/GHSA-8988-4f7v-96qf); callsite đã rà trong Pub/Sub dùng `W3CTraceContextPropagator`, không dùng bộ đọc baggage bị nêu | Theo dõi nâng cấp Pub/Sub; bản vá core từ 2.8 yêu cầu đổi major. |
| `uuid@9.0.1` trong gaxios | [Giới hạn buffer v3/v5/v6](https://github.com/advisories/GHSA-w5hq-g745-h8pq); hai bản gaxios đã rà chỉ gọi `v4()` không truyền buffer | Theo dõi nâng cấp gaxios; bản uuid có vá đầu tiên ở nhánh 11 là 11.1.1. |

`npm run audit:high` chặn cảnh báo high/critical và vẫn in các cảnh báo moderate; mã thoát 0 không có nghĩa toàn bộ dependency đã hết advisory. Dùng `npm audit` để xem tất cả; khi audit không liên lạc được registry, kết quả không được coi là đạt. Các kiểm tra callsite trên không thay thế bản vá và không bảo đảm toàn bộ lệnh Firebase CLI không bị ảnh hưởng. Giữ các công cụ này ở môi trường phát triển tin cậy; rà lại khi cập nhật lockfile.

## Kiểm thử hai tài khoản bằng Android và Firebase Emulator

Lệnh `npm run test:android:marketplace` chạy app/repository Android thật cùng **Authentication Emulator và Firestore Emulator**, dùng project giả cố định `demo-loopi-rules`. Khác với test Rules dùng ngữ cảnh xác thực giả, bộ này tạo tài khoản bằng Android Firebase Auth SDK và dùng token Emulator để thực hiện các yêu cầu Firestore.

Điều kiện: một Android emulator đã khởi động xong, Android SDK platform-tools, Node.js/JDK như hướng dẫn ở trên và cấu hình Firebase hiện có để build debug. `ANDROID_SDK_ROOT`/`ANDROID_HOME` hoặc `sdk.dir` trong `local.properties` xác định SDK. Nếu có nhiều emulator, chọn một máy bằng `$env:ANDROID_SERIAL = 'emulator-5554'`. Runner không tự chọn thiết bị thật.

```powershell
$env:JAVA_HOME = 'D:\AndroidStudio\jbr'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
npm run test:android:marketplace
```

Runner dùng [firebase.android-tests.json](firebase.android-tests.json), xác minh project demo và ba địa chỉ `127.0.0.1:8080`/`127.0.0.1:9099`/`127.0.0.1:9199` trước khi thao tác thiết bị. Nó tạo các tuyến `adb reverse` còn thiếu, build debug/test APK và chạy unit tests, cài APK bằng `install -r`, rồi chạy các ca marketplace/hồ sơ/ảnh với argument `loopiLocalMarketplace=true`. Máy ảo được cài đè bản debug và app có thể bị dừng để chạy instrumentation; runner không xóa dữ liệu app. Không chạy song song với thao tác thủ công trên máy ảo đó.

Test dùng các Firebase app có tên riêng, cấu hình giả riêng và Firestore cache trong bộ nhớ, không đăng nhập/đăng xuất app Firebase mặc định. Ca UI đăng tin tạo đúng một bản local fixture rồi dọn theo ID riêng; không xóa kho dữ liệu app. Mười lăm ca gồm hai ca listings, bốn ca repository hồ sơ, năm ca UI hồ sơ/tóm tắt tài khoản, ba ca ảnh SDK và một ca UI ảnh:

- A tạo tin, thử lại cùng ID, B xem/lấy tin đã lưu, B bị từ chối sửa/đóng/xóa tin của A; A sửa giá/nội dung, đánh dấu đã bán và xóa; xác nhận kết quả công khai/tin lưu cập nhật và không mang theo số điện thoại/URI ảnh riêng.
- A và B giữ cache, quyền sở hữu riêng; B đang offline không được lấy cache từ app Firebase của A. Thành công của lệnh ghi chỉ được trả về sau khi cache tương ứng đã được vô hiệu hóa, để lần tải ngay sau đó không dùng cache cũ.
- Hồ sơ thuộc đúng UID, có đúng tám trường và timestamp máy chủ; tài khoản khác/khách bị từ chối đọc hoặc sửa, client không thể liệt kê/xóa; đổi phiên không được đọc hồ sơ của UID trước.
- Revision cũ bị từ chối; hai lần sửa đồng thời chỉ một lần thành công và giữ nguyên `createdAt`.
- Đọc/lưu hồ sơ offline thất bại, không tự ghi trễ khi nối mạng; người dùng có thể thử lưu lại.
- Dữ liệu tên/email/điện thoại/khu vực/revision không hợp lệ không tạo hoặc làm thay đổi hồ sơ.
- UI hiển thị email Auth trước khi tải, tạo/lưu/mở lại hồ sơ, ưu tiên dữ liệu server, giữ email liên hệ trống qua xoay màn hình và thử lại sau mất mạng. Fixture Activity chỉ có trong debug, không exported.
- Tóm tắt sau đăng nhập mở đúng form tạo hồ sơ, cập nhật tên/khu vực sau khi lưu và khi tạo lại Activity; tải lại offline giữ thông tin đã đọc, thử lại thành công không ghi thêm hồ sơ. Các thao tác được kiểm thử dùng cùng Firebase app có tên riêng; không kích hoạt đổi mật khẩu, gửi xác minh hay mở marketplace qua fixture này.

Test dọn tài khoản/tin/ảnh thử của nó. Vì Rules từ chối xóa hồ sơ từ client, tài liệu hồ sơ fixture chỉ tồn tại trong Firestore Emulator tạm thời và mất khi emulator dừng. Runner gỡ đúng các tuyến reverse do nó tạo, rồi Firebase CLI dừng Emulator. Tuyến reverse có sẵn được giữ nguyên; nếu cổng đã trỏ tới nơi khác runner dừng. Test bị bỏ qua, không chạy đủ **mười lăm ca** hoặc có lỗi đều làm lệnh thất bại. Khi chạy instrumentation thông thường không có opt-in, các ca này được bỏ qua.

**Lượt mới nhất ngày 17/11/2026:** **15/15 đạt**, không bỏ qua, trong **52,641 giây** trên AVD QA riêng `LoopiProfileUiQa` (`emulator-5556`); `.freebuff/account-profile-regression.log` ghi `OK (15 tests)`. Đã kiểm chứng ảnh được nén/đọc từ khách, retry không ghi đè, thay ảnh sau commit lỗi, thay bìa/xóa/xoay màn hình, giữ form/nháp khi thiếu file rồi đăng lại thành công. Ca SDK dùng hai named app trên một AVD, chưa thay thế kiểm tra hai thiết bị thật. Lượt 11 ca trước phần ảnh đạt trong38,654 giây.

Lượt ảnh hiện tại: **32/32 unit tests**, build debug/test/staging thành công; hồi quy form **7/7** trong **59,56 giây** (`.freebuff/profile-ui-tests.log`) và xác thực/cooldown **6/6** trong **14,235 giây** (`.freebuff/account-completion-auth-tests.log`). Sáu ca sau chỉ kiểm tra validation, request giả lập qua tái tạo Activity và thời gian gửi lại; không gọi đăng nhập thật hoặc gửi email. Firestore Rules ảnh chỉ deploy staging; Storage và production chưa deploy. APK mới được cài trên AVD QA riêng để chạy test; thiết bị dùng thường không kết nối trong lượt này nên chưa được cài bản mới.

Giới hạn kiểm chứng: ca offline tắt mạng **trước khi gọi đọc/lưu**, ca đổi tài khoản đổi phiên **trước request**. Chưa mô phỏng mất mạng trong lúc commit hoặc chờ xác nhận máy chủ, hay đổi tài khoản khi request đang thực hiện. Các kết quả này không xác nhận luồng UI hồ sơ trên Firebase staging thật.

Debug có chính sách mạng cho phép HTTP riêng với loopback để Auth Emulator hoạt động; file này ở `app/src/debug/`, không áp dụng cho release. Lệnh kiểm thử không sửa JSON Firebase hay deploy Rules lên project thật. Bộ này kiểm chứng SDK/repository, UI hồ sơ và cách ghép dữ liệu; chưa thay thế kiểm tra thao tác trên hai thiết bị hoặc kiểm tra staging/index thực tế. Firestore Emulator không xác thực việc đã tạo composite index trên dịch vụ thật.

## Kiểm tra hai tài khoản trên staging

Đã thêm build type **staging** với package **`com.campus.share.staging`**, tên hiển thị **Loopi Staging** và dữ liệu app riêng để cài cạnh Loopi hiện tại. Đăng ký đúng package này trong Firebase project staging riêng, đặt JSON tại **`app/src/staging/google-services.json`**, bật Email/Password và tạo Firestore. Hướng dẫn từng bước nằm ở [STAGING_SETUP.md](STAGING_SETUP.md).

Task `:app:validateStagingFirebaseConfig` yêu cầu file cấu hình riêng, kiểm tra package và từ chối project trùng với các cấu hình chung/debug/release hiện có. Task này chạy trước Google Services và trước build staging; có thể ghim Project ID bằng `-PloopiStagingProjectId=loopi-staging`. Build debug/release tiếp tục dùng cấu hình tương ứng của chúng.

Ngày 16/11/2026 đã xác minh Firebase CLI đăng nhập thành công, database `(default)` của **`loopi-staging`** ở **Firestore Native / Standard**, vị trí **`asia-southeast1`**, và Authentication **Email/Password đã bật**. Cấu hình Android staging khớp project/package. APK staging đã cài và mở thành công trên `emulator-5554`.

Trước deploy, `.freebuff/staging-before.json` ghi nhận Rules mặc định từ chối toàn bộ truy cập và chưa có composite index. Lệnh deploy ở phần Rules/index đã chạy thành công ngày 16/11. `.freebuff/staging-after.json` xác nhận Rules publish khớp **source tại thời điểm 16/11/2026**, trước phần `userProfiles`, và cả hai index `status + createdAt`, `sellerUid + createdAt` ở trạng thái **READY**. Các snapshot này ghi cấu hình kiểm chứng, không phải bản sao lưu dữ liệu người dùng. Không thay đổi project production `campusshare-bfa0b`.

Ngày **17/11/2026**, trước lần triển khai hồ sơ đã đối chiếu Rules đang publish với bản chuẩn ngày 16/11 và xác nhận khớp; diff source chỉ bổ sung phần `userProfiles`. Đã triển khai riêng Rules bằng `npx --no-install firebase deploy --project loopi-staging --only firestore:rules --non-interactive`, không triển khai lại indexes. Sau triển khai, `.freebuff/profile-staging-after.json` ghi project `loopi-staging` và **`matchesLocal=true`**. Chưa chạy luồng UI hồ sơ trên staging thật; không thay đổi production.

Đã build thành công cả app và APK kiểm thử bằng:

```powershell
.\gradlew.bat :app:assembleStaging :app:assembleStagingAndroidTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging
```

Ca `MarketplaceStagingIntegrationTest` chỉ chạy khi bật rõ `loopiLiveStaging=true`. Trước khi tạo tài khoản hoặc gọi Firestore, nó kiểm tra package `com.campus.share.staging`, project `loopi-staging` và từ chối các tham số Firebase Emulator. Hai Firebase app có tên riêng và cache trong bộ nhớ giữ phiên mặc định độc lập. Test tạo hai tài khoản tạm và một tin đăng; kiểm tra truy vấn công khai/tin của tôi, đọc tin lưu, từ chối sửa/đóng/xóa tin của người khác, cập nhật và xóa tin; cuối cùng dọn đúng tài khoản/ID của lượt chạy. Không gửi email xác minh hoặc khôi phục mật khẩu.

Để chạy riêng ca này trên Android emulator đã kết nối:

```powershell
.\gradlew.bat :app:connectedStagingAndroidTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging -Pandroid.testInstrumentationRunnerArguments.class=com.campus.share.data.MarketplaceStagingIntegrationTest -Pandroid.testInstrumentationRunnerArguments.loopiLiveStaging=true
```

`loopiTestBuildType` mặc định là `debug`, chỉ chấp nhận `debug` hoặc `staging`. Khi chạy thông thường không có opt-in, ca staging bị bỏ qua. Báo cáo kiểm chứng staging phải có **1 test thực sự chạy**, không lỗi/thất bại/bỏ qua; không chỉ dựa vào build thành công. Không thao tác thủ công trên emulator trong lúc instrumentation chạy.

**Kết quả ngày 16/11/2026:** cài app/test APK đều thành công trên `emulator-5554`; **1/1 test đạt**, không lỗi/thất bại/bỏ qua, thời gian 11,073 giây. `.freebuff/staging-live-test.log` ghi `numtests=1` và `OK (1 test)`. Đã xác nhận Auth hai tài khoản, hai truy vấn cần composite index, đọc dữ liệu công khai không chứa điện thoại/URI ảnh riêng, từ chối thao tác của người khác, vòng đời tạo/sửa/đánh dấu đã bán/xóa tin và cleanup tài khoản/tin thử. Lượt này chạy riêng class bằng lệnh:

```powershell
adb -s emulator-5554 shell am instrument -w -r -e class com.campus.share.data.MarketplaceStagingIntegrationTest -e loopiLiveStaging true com.campus.share.staging.test/androidx.test.runner.AndroidJUnitRunner
```

Ca này kiểm chứng SDK/repository với Firebase staging thật, không thay thế kiểm tra UI, mất mạng hoặc nhận email. Để kiểm tra giao diện, dùng hai tài khoản thử do chủ dự án kiểm soát trên hai cài đặt ứng dụng hoặc hai hồ sơ emulator:

1. Tài khoản A đăng nhập và đăng một tin **Đồ cũ**. Xác nhận tài liệu xuất hiện trong collection `listings` không có số điện thoại hay URI ảnh cục bộ.
2. Tài khoản B mở Trang chủ/Danh sách sản phẩm và thấy tin đang `ACTIVE`; B không có thao tác sửa/xóa tin của A. B lưu tin rồi mở Tin đã lưu để kiểm tra hydrate theo ID.
3. A và B cùng lưu tin của A. A sửa tiêu đề/giá/khu vực, đánh dấu `SOLD`, sau đó xóa tin. Sau mỗi bước, mở lại Trang chủ/Khám phá/Tin đã lưu để kiểm tra kết quả tải mới; cache danh sách có thời hạn 30 giây. Tin SOLD hoặc đã xóa không xuất hiện lại từ bản local của A sau khi tải thành công. Có thể đăng nhập A trên cài đặt thứ hai để kiểm tra xóa từ thiết bị khác.
4. Tắt mạng hoặc đăng xuất rồi thử lại, ghi nhận cách giao diện báo lỗi và kiểm tra tin/ảnh/nháp local không bị xóa. Không xem nội dung cloud chưa tải mới là dữ liệu đã đồng bộ; không dùng số điện thoại/ảnh local của A làm bằng chứng rằng B đã nhận được dữ liệu riêng tư.

Runner mới `tests/android/run-staging-ui.ps1` tự điều phối `MarketplaceStagingUiTest` trên hai Android emulator riêng. Phạm vi và lệnh chạy ở [STAGING_SETUP.md](STAGING_SETUP.md), mục 7. Các thao tác tạo/sửa/lưu tin dùng UI; chuyển SOLD/xóa dùng repository và kiểm tra kết quả UI phía mua. Test sao lưu preferences liên quan, mặc định từ chối thay thế phiên có sẵn và chỉ dọn đúng tài khoản/tin fixture. Tùy chọn `-BuyerUsesVerificationSession` chỉ cho máy mua dùng đúng UID/email trong marker của kiểm thử email đã xác minh; cleanup giữ tài khoản/phiên đó. Log mỗi phase cùng `summary.json` được lưu riêng; không tính phase bỏ qua là đạt.

**UI hai thiết bị chưa đạt toàn bộ luồng:** tạo tin phía bán và mở/xem/lưu tin phía mua đã được xác nhận. Các bước sau bị chặn do kết nối backend không ổn định trên emulator (`UNAVAILABLE` và Auth timeout); chưa tới kiểm tra UI sửa khi offline. Trong lần ghi tin lỗi, chẩn đoán xác nhận Activity `RESUMED`, request đã được xử lý, nút thử lại bật và nháp được giữ; không có bằng chứng để kết luận lỗi lifecycle/callback. Kết quả SDK/repository 1/1 phía trên là lượt kiểm chứng riêng trước đó.

Lượt cuối `.freebuff/staging-ui-20261116-134425` timeout ở đăng ký Auth. Sau cleanup của runner, đã rà đúng tám email fixture sinh ra trong các lượt: xóa đúng hai UID/email tạo trễ phía server và kiểm tra lại không còn fixture (`remaining=[]` và `remainingListings=[]`, `.freebuff/staging-fixture-final-audit.log`). Tài khoản xác minh email được giữ. Khi mạng ổn định, khởi động lại hai emulator và chạy runner theo mục 7 của [STAGING_SETUP.md](STAGING_SETUP.md); yêu cầu `summary.json` có `success=true` và không có phase bỏ qua.

## Sao lưu và dữ liệu cũ

Manifest khai báo cả `backup_rules.xml` cho Android 11 trở xuống và `data_extraction_rules.xml` cho Android 12 trở lên. Cả sao lưu đám mây và chuyển thiết bị chỉ cho phép ba tệp tùy chọn không chứa thông tin xác thực: `post_draft_v1.xml`, `loopi_chat_ui.xml`, `notification_center_v1.xml`.

Các tệp Firebase có tên theo ứng dụng, token, cache, cơ sở dữ liệu, tệp ảnh cục bộ và tùy chọn mới chưa được cho phép sẽ không được sao lưu. Không dùng danh sách loại trừ tên token cố định vì SDK có thể thay đổi tên lưu trữ. Không sao lưu `campus_share_data_prefs_v5.xml`: tệp cũ trộn mật khẩu với hồ sơ, tin đăng và lịch sử chat; Android không hỗ trợ loại trừ riêng một khóa trong XML sao lưu.

Chính sách này không xóa dữ liệu đang có trên máy. Hồ sơ minh họa/tin local, nháp sửa từng tin và ảnh vẫn dùng được cục bộ; chúng chưa được khôi phục qua Auto Backup. Chỉ nội dung văn bản nháp khách trong `post_draft_v1.xml` thuộc danh sách sao lưu; nháp theo project/UID và kho avatar mới không được sao lưu. Hồ sơ tài khoản được đọc lại từ Firestore sau đăng nhập khi Rules hồ sơ đã triển khai. Ảnh tin đã công khai đọc lại từ đường dẫn Storage khi dịch vụ sẵn sàng; ảnh nháp, tin local cũ và avatar vẫn cần chọn lại trên thiết bị khác.

## Luồng tài khoản đã triển khai

- Đăng nhập/đăng ký dùng Firebase Authentication, không ghi mật khẩu hoặc token vào repository dữ liệu mẫu. Các khóa mật khẩu cũ được gỡ khi khởi tạo; tin/ảnh/nháp giữ nguyên.
- Đăng ký chuyển sang màn xác minh, có gửi lại và kiểm tra trạng thái bằng `reload()`. Không đánh đồng xác minh email với xác minh danh tính người bán.
- Gửi lại email có thời gian chờ 60 giây theo UID, lưu qua recreation/khởi động lại và chỉ áp dụng sau khi gửi thành công. Lỗi gửi cho phép thử lại; kiểm tra trạng thái xác minh vẫn dùng được trong thời gian chờ. Nhãn màn tài khoản mô tả chợ có tin thật cùng nội dung minh họa.
- Khôi phục mật khẩu trả thông báo trung tính. Đổi mật khẩu yêu cầu xác thực lại bằng mật khẩu hiện tại; không có mật khẩu mặc định.
- SDK Firebase quản lý phiên. Đăng xuất gọi `signOut()`; splash mở lại trạng thái tài khoản nếu còn phiên.
- Màn tài khoản thật tách khỏi dữ liệu chợ local. Tin đồ cũ và ảnh sản phẩm có tích hợp Firestore/Storage; chỉ Rules Firestore đã triển khai staging, còn Storage thật chưa sẵn sàng. Hồ sơ riêng có Rules production. UI hồ sơ kết nối Firebase thật chưa được xác nhận bằng phiên đang đăng nhập. Tin thất lạc/nhặt được, phòng trọ và chat chưa đồng bộ. Chưa có xóa tài khoản và dữ liệu toàn hệ thống; không phát hành thương mại chỉ dựa trên đợt tích hợp này.

## Trạng thái phần hồ sơ riêng ngày 17/11/2026

**Cập nhật sau lỗi trống trên bản thường:** đã phát hiện Rules `campusshare-bfa0b` chưa có `userProfiles`. Sau khi sao lưu/đối chiếu Rules đang publish, bổ sung riêng quyền hồ sơ và triển khai bằng `--project campusshare-bfa0b --config firebase.production.json --only firestore:rules`. Snapshot `.freebuff/profile-production-after.json` xác nhận `matchesLocal=true`; các khối quyền cũ giữ nguyên. Rules production bổ sung đạt **27/27** trong 6,034 giây (`.freebuff/production-profile-rules-tests.log`); UI/SDK Emulator **9/9** trong 31,673 giây; hồi quy form **7/7** trong 51,557 giây; unit **21/21**, build debug/test thành công. Bản thường mới đã cài `install -r` lên `emulator-5554`. Ca chỉ đọc phiên thật `CurrentAccountProfileReadTest` bị bỏ qua vì bản thường không có tài khoản đang đăng nhập; không tính là đã kiểm chứng tài khoản production thật. Các kết quả bên dưới là lượt triển khai staging trước đợt sửa này.

- Đã tích hợp model/repository, Rules, màn sửa hồ sơ, thông tin tài khoản và điền sẵn liên hệ khi tạo tin; nháp/ảnh đại diện được tách theo tài khoản.
- **65/65 Rules tests và 21/21 unit tests đạt**; `:app:assembleDebug` và `:app:assembleStaging` thành công.
- Bộ Android Emulator đạt **6/6** trong **17,286 giây**, log `.freebuff/profile-android-emulator-tests.log`. Giới hạn offline trước request và đổi tài khoản trước request được nêu ở phần kiểm thử Emulator; chưa kiểm chứng mất mạng lúc commit/chờ xác nhận hoặc UI hồ sơ trên staging thật.
- Rules hồ sơ đã deploy riêng lên `loopi-staging` bằng `--only firestore:rules`; Rules publish trước deploy khớp bản ngày 16/11, diff chỉ thêm `userProfiles`, snapshot sau deploy `.freebuff/profile-staging-after.json` xác nhận `matchesLocal=true`. Production không bị thay đổi.
- Đã cài bản `app-staging.apk` mới lên `emulator-5554` bằng `adb install -r` thành công, giữ dữ liệu ứng dụng; không đăng xuất hoặc thao tác hồ sơ của phiên đang có. AVD QA riêng được tắt sau khi hoàn tất kiểm thử.
- Kiểm thử hồi quy UI trên AVD riêng `LoopiProfileUiQa` (`emulator-5556`) đạt **7/7**, không lỗi/thất bại/bỏ qua, trong **96,088 giây**; `.freebuff/profile-ui-tests.log` ghi `OK (7 tests)`. Gồm `ProfileUiTest` (1), `AccountUiTest` (2), `PostFormUiTest` (1), `EditPostUiTest` (2), `PostDraftScopeUiTest` (1). Lượt trước trên `emulator-5554` có ca bị bỏ qua để giữ phiên đang đăng nhập nên không dùng làm bằng chứng đạt; chỉ tính lượt cuối trên AVD riêng. Đây là kiểm thử UI hồi quy và phạm vi nháp, chưa kiểm chứng luồng UI hồ sơ với Firebase staging thật. Kết quả staging ngày 16/11 vẫn là lịch sử của listings/Auth.

## Lịch sử kiểm chứng ngày 15/11/2026

- Đã chọn cấu hình `app/google-services.json` khớp `com.campus.share`. Tệp mẫu debug của một phiên chỉnh sửa song song đã chuyển vào `.freebuff/firebase-config-backup/` và không được đưa vào bản build.
- Build debug thành công; sau phần marketplace Firestore, toàn bộ 15 unit tests Android đều đạt (0 lỗi/thất bại). Bộ 10 kiểm thử chức năng/giao diện đạt ở font 100% và 140%; 3 kiểm thử điều hướng/tin lưu/thông báo đạt ở cả hai cỡ chữ.
- Kiểm thử Firebase thật có chủ đích tạo một tài khoản `loopi-qa-*` duy nhất: đăng ký, giữ trạng thái chưa xác minh, đăng nhập, từ chối mật khẩu sai, giữ nguyên khoảng trắng trong mật khẩu, xác thực lại trước đổi mật khẩu và đăng xuất. Tài khoản thử được xóa trong `finally`; không gửi email.
- `FirebaseAuthIntegrationTest` chỉ chạy khi truyền instrumentation argument `loopiLiveAuth=true`; mặc định bỏ qua và luôn bỏ qua nếu thiết bị đang có phiên thật. Không chạy kiểm thử này đồng thời với thao tác tài khoản trên máy ảo.
- Chưa kiểm chứng việc nhận thư xác minh/khôi phục trong hộp thư thật hoặc thao tác bấm liên kết; cần dùng email thử do chủ dự án kiểm soát.
- Bộ Firestore Emulator Rules tests đạt 38/38 với project giả `demo-loopi-rules`; Android build và 15 unit tests đạt sau các sửa đổi lọc UID, giới hạn giá và tải tin lưu.
- Tại thời điểm 15/11 chưa deploy Rules/index lên Firebase project thật và chưa kiểm chứng luồng hai tài khoản trên project đó. Trạng thái triển khai staging mới hơn được ghi ở phần staging phía trên.

## Lịch sử kiểm chứng local ngày 16/11/2026, trước triển khai staging

- `:app:assembleDebug` và `:app:testDebugUnitTest` chạy thành công từ terminal Android Studio với JDK tại `D:\AndroidStudio\jbr`; **18/18 unit tests đạt**, không lỗi/thất bại/bỏ qua. Ba test mới kiểm tra lọc bản cloud local khi kết quả tải về rỗng, giữ bản cục bộ khi offline/phân trang và giới hạn khu vực.
- Cài lại bộ công cụ bằng `npm ci --ignore-scripts --no-fund`, sau đó chạy lại `npm run test:firestore` với gRPC override: **38/38 Rules tests đạt**, không lỗi/thất bại/bỏ qua. Emulator tự dừng sau test, chỉ dùng project giả `demo-loopi-rules`.
- Npm audit xác nhận **0 high/critical, còn 14 moderate** như phần phân tích ở trên. Không chạy sửa tự động có thay đổi major. `package-lock.json` giữ bản cài tái lập được.
- Chạy `npm run test:android:marketplace` trên `emulator-5554`: build debug và test APK thành công, **18 unit tests đạt** và **2/2 kiểm thử tích hợp Android với Auth/Firestore Emulator đạt** (không bỏ qua). Đã xác nhận không còn tuyến reverse nào của runner sau khi kết thúc. Các emulator tự dừng; không có deploy.
- Repository xác định tài khoản theo đúng Firebase app của Firestore client và tách cache theo client. Các thao tác ghi hoàn tất việc vô hiệu hóa cache của cùng project trước khi trả Task thành công. Đây là các sửa đổi được kiểm chứng qua hai ca tích hợp mới.
- `:app:processReleaseMainManifest` thành công; manifest release đã ghép không chứa chính sách HTTP loopback dành cho debug. Kiểm tra này chưa phải build APK release hoàn chỉnh.
- Trong lượt kiểm chứng local này chưa chạy hai tài khoản trên staging/production hoặc deploy Rules/index. Sau đó staging đã được triển khai như phần trạng thái phía trên. Các kết quả kiểm tra UI/font và Firebase Auth thật ngày 15/11 được giữ là lịch sử, không tính là các kiểm tra mới của ngày 16/11.

## Kiểm chứng bổ sung sau triển khai staging, ngày 16/11/2026

- Đã chạy lại unit tests debug: **18/18 đạt**, không lỗi/thất bại/bỏ qua (4 AuthErrorMessages, 2 AuthPolicy, 9 MarketplaceListingRepository, 3 ListingText).
- `npm run test:android:marketplace` với phần mở rộng offline đạt **2/2**, không bỏ qua; `.freebuff/offline-marketplace-test.log` ghi `OK (2 tests)`, 12,573 giây. Đã kiểm tra refresh bắt buộc server thất bại khi offline, client cache độc lập và các mutation offline không tự xuất hiện sau kết nối lại. Đây là kiểm thử SDK/repository với Auth/Firestore Emulator.
- Lượt cuối `EmailVerificationCooldownTest` + `FirebaseAuthUiTest` trên `emulator-5556` đạt **6/6**, không bỏ qua, 23,549 giây (`.freebuff/staging-auth-ui-final.log`): ba ca cooldown và ba ca validation/lifecycle. Lượt trước có ba ca Auth UI bị bỏ qua để giữ phiên; chỉ lấy kết quả lượt cuối làm bằng chứng sáu ca đã thực sự chạy.
- Auth smoke thật trên staging `FirebaseAuthIntegrationTest` đạt **1/1** trong 11,93 giây, log `.freebuff/staging-auth-smoke.log`. Sau đó quan sát được phiên SDK fixture cũ dù cleanup đã chạy, nên chưa xác nhận việc xóa phiên bền vững qua lần chạy mới; cần đối chiếu UID trước khi dọn. Kết quả này không xác nhận nhận email.
- `StagingEmailVerificationTest` đã đăng ký qua UI và gửi một email đến mailbox được chủ sở hữu cho phép. Người dùng xác nhận đã nhận và bấm liên kết. Phase `check` trước khi bấm đạt **1/1**, `emailVerified=false` (`.freebuff/staging-email-check.log`, 5,128 giây); sau khi bấm đạt **1/1**, `emailVerified=true` (`.freebuff/staging-email-verified.log`, 4,274 giây), badge hiển thị đã xác minh và hai nút gửi/kiểm tra được ẩn. Các lượt check không gửi email.
- Phase gửi tự động **chưa đạt**: `.freebuff/staging-email-send.log` ghi timeout chờ trạng thái UI 45 giây. Không dùng việc thư tới hộp thư để khẳng định assertion UI/cooldown/recreation của phase gửi đã qua; chưa đủ log để xác định nguyên nhân timeout. Không chạy gửi lại tự động. Marker chỉ giữ UID/email, không lưu mật khẩu; tài khoản và phiên được giữ sau khi xác minh.
- Kiểm tra UI hai thiết bị chưa đạt do kết nối backend trên emulator không ổn định; dừng lượt chạy sau khi đã đối chiếu và cleanup fixture như phần staging. Các kết quả 38 Rules tests và 1/1 lifecycle staging trước đó là lịch sử đã xác nhận, không tính là chạy lại trong lượt bổ sung này. Không thay đổi project production.

## Nguồn chính thức

- [Thêm Firebase vào Android](https://firebase.google.com/docs/android/setup)
- [Google Services và cấu hình theo build type](https://firebase.google.com/docs/android/google-services-plugin-and-file)
- [Bắt đầu với Firebase Authentication Android](https://firebase.google.com/docs/auth/android/start)
- [Bắt đầu với Cloud Firestore trên Android](https://firebase.google.com/docs/firestore/quickstart)
- [Triển khai Cloud Firestore Security Rules](https://firebase.google.com/docs/firestore/security/get-started)
- [Quản lý index Cloud Firestore](https://firebase.google.com/docs/firestore/query-data/indexing)
- [Quy tắc Android Auto Backup](https://developer.android.com/identity/data/autobackup)
- [Kết nối Authentication Emulator](https://firebase.google.com/docs/emulator-suite/connect_auth)
- [Kết nối Firestore Emulator và các khác biệt với production](https://firebase.google.com/docs/emulator-suite/connect_firestore)
