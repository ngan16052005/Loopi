# Loopi — thiết lập lưu ảnh bằng Cloudinary Free

Ngày chuẩn bị: 17/11/2026. Cập nhật tích hợp bản chính: 19/11/2026.

## Trạng thái hiện tại — xóa tài khoản ngày 19/11/2026

Worker production hiện ở version `b300111a-4821-4521-a8ac-0b8f72be1c6f`; production
Rules ruleset `550fca61-9327-4971-99dc-9c69a07b5e58` đã được đọc lại và khớp source.
Gateway đạt **59/59 mỗi cấu hình**, Rules đạt **164/164 mỗi source**. Live
production xóa tài khoản đạt **8/8**: dọn cả ảnh ACTIVE/PENDING vừa tải và tin
nhắn của người xóa, giữ tin nhắn đối phương, xóa Auth sau cùng; cả hai URL ảnh
thử thật trả HTTP 404. Xem bằng chứng, phạm vi giữ lại và cách tiếp tục tại
[ACCOUNT_DELETION.md](ACCOUNT_DELETION.md).

Upload hiện có lease riêng trước khi gọi provider. Lease hết hạn không được tự
coi là upload đã hủy; outcome không rõ chặn xóa tài khoản bằng 409 và cần
reconciliation có bằng chứng. Luồng xóa tài khoản được phép dọn PENDING mới tải;
grace bảy ngày và cleanup tối đa năm ảnh bên dưới mô tả cleanup thông thường.
Không có scheduler tự hoàn tất xóa tài khoản khi đóng app. Các mốc ảnh/chat và
version Worker cũ ở phần tiếp theo được giữ như **lịch sử**, không phải trạng
thái triển khai mới nhất.

> **Lưu ý phạm vi Rules sau đợt ảnh:** Source hardening chat ngày 19/11 chủ động
> quarantine năm cây legacy `users/posts/conversations/notifications/reviews`
> bằng deny-all và giữ nguyên dữ liệu. Những câu “giữ nguyên quyền cũ” hoặc kết
> quả 95 Rules tests bên dưới mô tả giai đoạn tích hợp ảnh trước đó; không phải
> cam kết tiếp tục mở quyền legacy. Các khối `listings`, `photoAssets`,
> `userProfiles` và vòng đời ảnh không đổi trong đợt chat. Trạng thái deploy/live
> chat và kết quả kiểm thử mới theo [CHAT_BACKEND_SETUP.md](CHAT_BACKEND_SETUP.md).

Đợt chat đã build main mới lúc **11:37:06 ngày 19/11/2026**, đạt **58/58 unit**,
**25/25 Android local** và deploy production Rules thành công, remote khớp source.
Live chat production đạt **1/1 trong 13,219 giây**; tin đăng, ba tài khoản Auth,
một phòng và hai messages của ca chat đã được dọn, có kiểm tra hậu cleanup.
Các kết quả 23 local và APK 10:53:40 bên dưới là mốc kiểm chứng ảnh trước đợt
chat, không phải metadata APK mới nhất.

## Mốc kiểm chứng ảnh trước đợt xóa tài khoản — lịch sử 19/11/2026

**Bản Loopi chính đã được cấu hình dùng backend ảnh production riêng.** Firebase
Authentication/Firestore tiếp tục dùng project `campusshare-bfa0b`; Cloudinary dùng
cloud `py4nfxxx`, namespace `loopi/campusshare-bfa0b/listing-images/...`.

- Worker production `loopi-photos` đã triển khai tại
  `https://loopi-photos.loopi-firestore-tests.workers.dev` với đủ
  `FIREBASE_WEB_API_KEY`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET`.
  `/health` trả 200 `configured`; gọi cleanup không đăng nhập trả 401.
- Rules production cho `listings` và `photoAssets` đã triển khai, giữ nguyên các
  block quyền/hồ sơ cũ. **95/95 Rules tests** đạt trên demo emulator; gateway đạt
  **42/42 cho staging và 42/42 cho production**, không bỏ qua.
- Ba composite indexes production đã deploy và đều xác nhận **READY**.
- URL gateway của Android main đã bật. IDE build thành công; **58/58 unit tests**,
  **23/23 Android local regression tests** và **1/1 Android production live test**
  đạt, không bỏ qua. Ca live chạy trên QA `emulator-5556` trong **37,521 giây**,
  gồm tải ảnh thật, đăng/đọc/sửa tin, gỡ ảnh và kiểm tra xóa CDN thật.
- Worker production ở mốc kiểm chứng ảnh này là version `3b71ee16-6244-418b-bfe9-8d8401bec2cf`.
  Luồng Android production thật đã đạt. Script REST bổ sung đã kiểm tra cú pháp,
  chưa thực thi do automatic approval review hết thời gian chờ trước khi chạy;
  không có tài khoản/ảnh QA từ lượt REST này và đây không phải blocker của kết
  quả Android production.

APK ở mốc kiểm chứng ảnh: `app/build/outputs/apk/debug/app-debug.apk`, package
`com.campus.share`, **39.125.305 bytes**, build ngày **19/11/2026 lúc 10:53:40** giờ
địa phương. Thiết bị người dùng 5554 không bị thao tác; cần cài/cập nhật APK mới
để dùng luồng ảnh này. Staging vẫn dùng project `loopi-staging`, Worker
`loopi-photos-staging` và namespace riêng; các kết quả upload ngày 17/11 dưới đây
là lịch sử staging, không phải kết quả kiểm chứng vòng đời ảnh production mới.

Registry ảnh dùng `PENDING -> ACTIVE -> RETIRED -> DELETED`. App kích hoạt/ngừng
dùng ảnh cùng transaction đăng/sửa/xóa tin; Worker xóa bằng `assetId` đã đối chiếu
metadata. Cleanup theo chủ tài khoản, tối đa năm ảnh/lượt; PENDING không còn tham
chiếu chỉ đủ điều kiện retire sau bảy ngày. Chạy khi chủ tài khoản quay lại app
hoặc hoàn tất thao tác tin, **chưa có tác vụ dọn toàn hệ thống theo lịch**.

## 1. Tạo tài khoản

1. Mở [đăng ký Cloudinary Free](https://cloudinary.com/users/register/free).
2. Chọn **Image & Video APIs — Free**, xác minh email nếu được yêu cầu.
3. Kiểm tra gói đang dùng là Free trong Console. Gói này không yêu cầu thẻ theo
   [bảng giá chính thức](https://cloudinary.com/pricing).
4. Cloud name hiện tại của Loopi là **`py4nfxxx`**.

**API Secret** chỉ được đặt trong cấu hình bí mật của Worker. Không gửi qua chat,
không đưa vào APK, XML resources, BuildConfig, Git hoặc cấu hình Firebase Android.
Chưa cần tạo unsigned upload preset để thực hiện bước đăng ký này.

## 2. Cách kết nối hiện tại

- **Android:** giữ Java/XML, luồng chọn tối đa 5 ảnh, nén JPEG cạnh dài tối đa
  1600 px và tối đa 2 MiB, sắp xếp ảnh bìa, tiến trình tải, giữ nháp và thử lại.
  Đây là giới hạn tối đa hiện có; chưa bảo đảm mỗi ảnh chỉ còn 200–500 KB.
- **Firebase Auth:** tiếp tục xác thực người dùng và cấp ID token.
- **Cloudflare Worker production riêng (đã triển khai và bật):** kiểm tra Firebase ID token,
  xác định UID đã xác thực và quyền với tin đăng, kiểm tra bytes/kích thước/hash,
  rồi tải ảnh lên Cloudinary bằng yêu cầu ký riêng trên máy chủ. API Secret không
  vào Android. Có đọc/xác nhận, tải ảnh và xóa/dọn theo registry. Rate bindings
  production tách staging. Ca Android production thật đã đạt như mục 7; ảnh đúng 2 MiB
  từng được thử trên staging. Chưa đo CPU hoặc tải đồng thời để bảo đảm hạn
  mức cho lượng người dùng lớn.
- **Cloudinary:** nhận ảnh và phân phối ảnh qua HTTPS.
- **Firestore:** giữ dữ liệu tin đăng và tham chiếu ảnh đã xác nhận. Không lưu file
  ảnh, API Secret hoặc URI ảnh cục bộ trong tài liệu công khai.

[Cloudinary yêu cầu tạo chữ ký trên backend cho signed uploads Android](https://cloudinary.com/documentation/android_image_and_video_upload#signed_upload).
Đăng ký Cloudinary một mình chưa hoàn thành phần máy chủ này.

## 3. Các phần source đã chuẩn bị

1. Tách `ListingPhotoEncoder` dùng chung cho Firebase và `CloudinaryPhotoRepository`.
2. `CreatePostActivity` dùng dịch vụ ảnh mới; fixture debug riêng tiếp tục dùng
   Firebase Emulator. Gateway rỗng báo chưa sẵn sàng và giữ nháp; tin không ảnh
   vẫn dùng schema cũ nếu chưa từng có tham chiếu Cloudinary.
3. Bổ sung `ListingPhotoRef` có provider, public ID và phiên bản; vẫn đọc
   được `imagePaths` Firebase cũ. Điều chỉnh lưu/đọc trong `PostItem`,
   `MarketplaceListingRepository` và Firestore Rules cùng nhau. Gallery `photos`
   mới chứa cả ảnh Firebase cũ nếu cần; khi ghi gallery mới, `imagePaths` được đặt
   rỗng để tránh hai danh sách khác nhau. Rules chỉ áp dụng sau khi triển khai.
4. Chỉ công bố tin sau khi ảnh đã tải và được xác nhận. Thử lại dùng cùng ảnh bất
   biến; không ghi đè ảnh của tin đã công bố. Bộ hiển thị Glide hiện hỗ trợ HTTPS.
5. Tách cấu hình Worker staging/production và namespace tương ứng. Android main
   dùng URL production; kiểm thử thật có opt-in riêng cho từng môi trường.

## 4. Xóa ảnh và kiểm soát hạn mức

- Xóa tin qua app retire ảnh trong cùng transaction; Worker cleanup thực hiện xóa
  Cloudinary và ghi DELETED để thử lại khi dịch vụ tạm lỗi. Xóa trực tiếp một tài
  liệu Firestore không tự kích hoạt tác vụ máy chủ hoặc giải phóng storage.
- Asset còn tham chiếu không được retire; ảnh RETIRED/DELETED không thể gắn lại.
  Không xóa ngay khi người dùng gỡ ảnh khỏi nháp. Ca production thật đã kiểm chứng
  gỡ một ảnh: `RETIRED -> DELETED`, ảnh còn dùng vẫn ACTIVE và CDN ảnh xóa trả 404.
  Khi cleanup cuối ca, cả hai registry đã DELETED và hai CDN được kiểm tra độc lập
  đều trả 404; bằng chứng `.freebuff/production-photo-live-cdn-cleanup.json`.
- PENDING bỏ dở có grace bảy ngày và kiểm tra tham chiếu trong transaction trước
  khi retire. SOLD giữ ảnh. ACTIVE orphan do client ngoài luồng, upload đã tới
  Cloudinary nhưng chưa ghi registry, và ba ảnh QA cũ trước registry cần đối soát
  riêng; chưa có global sweep tự giải quyết các trường hợp này.
- Dùng API xóa có `invalidate=true` khi cần làm mất hiệu lực cache CDN; ghi nhận
  chính sách backup vì các bản sao lưu còn giữ vẫn tính vào storage.
- 25 credits dùng chung: 1 GB storage, 1 GB băng thông ảnh hoặc 1.000 lần xử lý
  tương đương 1 credit. Storage tính theo dữ liệu còn lưu; băng thông và xử lý ở gói
  Free tính trong 30 ngày gần nhất. Xóa ảnh không hoàn lại hai phần đã dùng đó.

Nguồn: [Billing and plans](https://cloudinary.com/documentation/billing_and_plans),
[Delete assets](https://cloudinary.com/documentation/delete_assets).

## 5. Điều kiện kiểm chứng trước khi sử dụng

- Tải ảnh trên staging; tài khoản thứ hai xem được ảnh bằng HTTPS.
- Mất mạng/thử lại/đổi phiên đăng nhập không làm mất nháp hoặc đăng nhầm tài khoản.
- Người khác không được cấp quyền ghi/xóa ảnh của chủ tin; máy chủ có hạn mức tải
  và kiểm tra định dạng/kích thước, không chỉ dựa vào kiểm tra phía Android.
- Tin Firebase cũ vẫn đọc và sửa được; các kiểm thử Emulator hiện có vẫn đạt.
- Xóa/gỡ ảnh thật được thử trong Cloudinary staging; kiểm tra lỗi xóa và retry,
  đồng thời sửa tin và cleanup; đối chiếu storage trong Console.
- Không gọi là hoàn tất chỉ dựa trên build thành công hoặc ảnh mẫu hiển thị được.

## 6. Kết quả kiểm chứng ngày 17/11/2026

- Build `assembleDebug`, `assembleDebugAndroidTest`, `assembleStaging` thành công.
- 45 unit tests Android đạt; 78 Firestore Rules tests đạt trên demo emulator.
  Ca gallery 5 ảnh kiểm tra cả tạo mới và cập nhật thứ tự.
- 26 gateway tests đạt, gồm chặn redirect và timeout upstream/body ảnh.
- **21/21 Android Auth/Firestore/Storage/Cloudinary emulator tests đạt** trên AVD QA
  riêng `emulator-5556`, không bỏ qua; log `.freebuff/account-profile-regression.log`.
  Đã sửa lỗi hồ sơ lưu nhanh rồi quay lại màn tài khoản chưa tải lại: chuyển refresh
  sang `onResume`; ca hồi quy riêng 1/1 đạt, sau đó chạy lại đầy đủ 21/21.
- Wrangler 4.164.0 đã xác nhận phiên đăng nhập; dry-run Worker thành công.
- Worker `loopi-photos-staging` hiện `ENABLE_UPLOADS=true`, version
  `7017c708-a2db-487d-9ce8-a9dba501a890`; `/health` trả 200 `configured`.
- Đã kiểm tra tên đủ `FIREBASE_WEB_API_KEY`, `CLOUDINARY_API_KEY`,
  `CLOUDINARY_API_SECRET`, không đọc/in giá trị. Backend xác thực token staging
  thật thành công; không thay đổi restrictions của API key Android.
- Lượt thật đầu phát hiện Workers không hỗ trợ `redirect:error`. Đã sửa sang
  `manual`, chủ động từ chối 3xx để không chuyển tiếp credentials, thêm tests rồi
  deploy lại. Lượt sau đạt toàn bộ với hai ảnh; tài khoản và tin tạm đã xóa.
- Deploy **chỉ** Firestore Rules staging, đối chiếu baseline trước và source sau
  thành công (`.freebuff/cloudinary-rules-before.json`, `cloudinary-rules-after.json`).
  Không deploy indexes, Storage Rules hoặc Rules production.
- Không bật billing, không thêm dịch vụ trả phí, không gửi email thật, không thay
  đổi phiên đăng nhập app của người dùng.

## 7. Kiểm thử bản chính ngày 19/11/2026

Mở Terminal mới tại root dự án; không đặt đồng thời opt-in staging và production:

```powershell
powershell.exe -NoProfile -File backend/cloudinary/test/create-fixtures.ps1
$env:LOOPI_LIVE_PRODUCTION = 'campusshare-bfa0b'
node.exe backend/cloudinary/test/live-production.mjs
```

REST smoke tạo tài khoản/tin/ảnh QA riêng trên production, kiểm tra quyền khác
người bán và dọn đúng fixtures. Không gửi email xác minh, không dùng phiên Android
mặc định; nếu cleanup lỗi, báo cáo giữ dấu vết để xử lý thay vì báo thành công.
**Script REST bổ sung:** đã kiểm tra cú pháp, chưa thực thi vì automatic approval
review hết thời gian chờ trước khi process bắt đầu; không phát sinh tài khoản,
tin hoặc ảnh QA từ lượt này. Đây là kiểm tra bổ sung, không thay thế hoặc phủ
nhận ca Android production thật đã đạt bên dưới.

Ca Android `CloudinaryProductionIntegrationTest` yêu cầu đồng thời
`loopiLiveProduction=true` và `loopiLivePhotos=true`, không có `loopiLiveStaging`.
Sau build/cài APK main và APK test lên đúng QA5556:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -s emulator-5556 shell am instrument -w -r `
  -e class com.campus.share.data.CloudinaryProductionIntegrationTest `
  -e loopiLiveProduction true -e loopiLivePhotos true `
  com.campus.share.test/androidx.test.runner.AndroidJUnitRunner
```

**Android production thật đã đạt 1/1, không bỏ qua, trong 37,521 giây** trên QA5556.
Ca dùng hai ảnh thật và kiểm chứng encoder nén cạnh dài 1600 px, SHA-256, HTTPS và
Bitmap decode; upload/retry/giữ ảnh; đăng/đọc bằng tài khoản người mua; từ chối
khác chủ; gỡ một ảnh và chuyển `RETIRED -> DELETED`; giữ ảnh còn dùng ACTIVE;
từ chối gallery cũ gắn lại ảnh đã retire; CDN ảnh xóa trả 404. Cleanup cuối ca đã
xóa đúng tin, hai tài khoản Auth; hai registry DELETED và hai CDN đều trả 404
qua kiểm tra độc lập trong `.freebuff/production-photo-live-cdn-cleanup.json`.
Ca dùng named Firebase sessions riêng, giữ phiên mặc định và không thao tác máy
người dùng 5554. IDE build, 58/58 unit và 23/23 local regression đều đạt. Test live
bị skip vì thiếu opt-in không tính là đã đạt.

## 8. Lịch sử kiểm chứng staging ngày 17/11 và giới hạn còn lại

Xem lệnh tạo fixture và live REST test có opt-in ở
[`backend/cloudinary/README.md`](backend/cloudinary/README.md). Test tạo ảnh thử trên
Cloudinary thật; cần tính cả file QA còn lưu khi đối chiếu storage.

Đã bổ sung `CloudinaryStagingIntegrationTest` cho encoder/repository Android thật,
retry/giữ ảnh, đăng/đọc tin, giải mã Bitmap HTTPS và từ chối khác chủ. Chỉ chạy khi
build/test trên staging với cả `loopiLiveStaging=true` và `loopiLivePhotos=true`.
Firebase app có tên riêng giữ nguyên phiên mặc định; cleanup đúng tin/tài khoản/file
cục bộ do test tạo. Public ID ảnh QA được ghi trong log để dọn qua Console.

**Android staging thật đã đạt:** `CloudinaryStagingIntegrationTest` **1/1**, không
bỏ qua, trong **21,165 giây** trên QA `emulator-5556`. Kiểm chứng encoder nén ảnh
2400×1700 xuống cạnh dài 1600px, tiến trình tải, local retry, giữ ảnh Cloudinary,
đăng/đọc tin bằng hai tài khoản, HTTPS/SHA-256/Bitmap decode và từ chối khác chủ.
Test xác nhận phiên mặc định không thay đổi; cleanup đúng tin/tài khoản/file cục
bộ. Một file ảnh QA Cloudinary còn lại; public ID ở
`.freebuff/cloudinary-staging-assets.log`. Log test:
`.freebuff/cloudinary-staging-android.log`, kết thúc `OK (1 test)`.

**Build Android staging đã đạt:** `assembleStaging`, `assembleStagingAndroidTest`
và **45/45 `testStagingUnitTest`** thành công, APK mới được tạo ngày 17/11/2026 lúc
21:17 (giờ Việt Nam). Các lượt build đầu bị automatic permission review hết thời
gian chờ; sandbox cũng bị từ chối đọc SDK. Sau khi chủ dự án cho phép, dùng wrapper
chuẩn với `JAVA_HOME=D:\AndroidStudio\jbr` đã build được; không cần hạ compileSdk
hay đổi SDK. APK và test APK mới đã cài thành công lên QA5556 trước lượt test thật.

Chạy từ Terminal Android Studio tại thư mục dự án khi cần hoàn tất:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .freebuff/build-cloudinary-staging.ps1
```

Hoặc lệnh wrapper chuẩn đã chạy thành công trong Terminal PowerShell:

```powershell
$env:JAVA_HOME = 'D:\AndroidStudio\jbr'
$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=D:/Projects/ProjectAndroidStudio/CampusShare/.freebuff/nio'
.\gradlew.bat :app:assembleStaging :app:assembleStagingAndroidTest :app:testStagingUnitTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging --console=plain
```

Script build `assembleStaging`, `assembleStagingAndroidTest`, `testStagingUnitTest`
với `-PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging`. Thuộc tính
testBuildType staging phải đi với task unit test staging; không dùng
`testDebugUnitTest` trong cùng lệnh này. Sau build thành công và QA `emulator-5556`
đã kết nối, chạy script `.freebuff/run-cloudinary-live-android.ps1` để cài hai APK
và chạy riêng test ảnh thật. Script chỉ target máy QA5556, không dùng5554. Log kết
quả và public ID ảnh nằm ở `.freebuff/cloudinary-staging-android.log` và
`.freebuff/cloudinary-staging-assets.log`. Một ảnh Cloudinary QA mới sẽ cần dọn
qua Console; script chỉ tự dọn tài khoản/tin/file cục bộ do test tạo.

APK staging của lượt17/11: `app/build/outputs/apk/staging/app-staging.apk`. Lượt này
không cài lên máy người dùng5554; endpoint main khi đó còn rỗng. Ba ảnh thử
Cloudinary từ REST/Android tổng khoảng 2,05 MiB còn lưu, cần dọn qua Console khi
đối chiếu storage. Không có tài khoản/tin QA còn lại theo kết quả cleanup.

Production đã có Worker/Rules riêng, 3/3 indexes READY, main URL đã bật và Android
live đạt như trên. Vòng đời mới trên staging chưa được live-test; không dùng kết
quả ngày 17/11 thay thế kiểm chứng đó. REST bổ sung chưa chạy không phải blocker
của luồng Android production đã đạt. Trước khi kết luận sẵn sàng phát hành cần
kiểm soát quota, kiểm thử tải và cơ chế đối soát
các orphan chưa nằm trong cleanup giới hạn theo chủ tài khoản.
