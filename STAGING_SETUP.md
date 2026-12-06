# Tạo Firebase staging cho Loopi

Ứng dụng thử nghiệm có tên **Loopi Staging**, package **`com.campus.share.staging`**. Nó có thể cài cạnh Loopi hiện tại và dùng tài khoản, dữ liệu riêng. Staging dùng Firebase project **`loopi-staging`**; project trong cấu hình chung là `campusshare-bfa0b`.

**Ảnh sản phẩm — lịch sử 17/11/2026:** đã kiểm chứng upload staging thật qua
[Cloudinary](CLOUDINARY_SETUP.md), đủ secrets và bật uploads; Rules gallery
`photos` được đối chiếu source tại thời điểm đó. Không bật Blaze. Android staging
dùng URL riêng. Phần Storage emulator bên dưới kiểm thử tương thích ảnh cũ. Lượt
này đạt staging build, 45 unit tests, 21 emulator integration tests và 1 Android
live upload test; APK ở `app/build/outputs/apk/staging/app-staging.apk`. Đây là
lịch sử upload, không chứng minh vòng đời xóa ảnh mới trên staging.

**Staging ngày 19/11/2026:** source có vòng đời ảnh và cleanup theo registry.
Đợt local staging đã đạt 42 gateway, 102 Rules, 56 unit và 23 Android emulator tests,
không bỏ qua. Index `photoAssets` đã deploy; Rules staging đã khôi phục và xác
minh về baseline tương thích Worker cũ sau lần deploy chưa hoàn tất. Vòng đời
ảnh mới **chưa live-test trên staging**; không dùng kết quả cũ thay thế.

**Tích hợp bản chính riêng ngày 19/11/2026:** Worker `loopi-photos` đã triển khai
tại `https://loopi-photos.loopi-firestore-tests.workers.dev`, project
`campusshare-bfa0b`, cloud `py4nfxxx`, namespace riêng. Rules production giữ nguyên
quyền/hồ sơ cũ, bổ sung `listings`/`photoAssets`; 3/3 indexes đã READY. Android main
đã bật URL production; IDE build, 58/58 unit, 23/23 local regression và 1/1 Android
production live trong 37,521 giây đều đạt. Live đã kiểm chứng hai ảnh thật,
upload/retry/đăng/đọc/khác chủ/gỡ một ảnh, giữ ảnh ACTIVE và xóa CDN404; cleanup
cuối ca xóa đúng tin/hai tài khoản QA, hai registry DELETED và hai CDN404 được
kiểm tra độc lập. Script REST bổ sung đã kiểm tra cú pháp nhưng chưa chạy vì
automatic approval review hết thời gian chờ trước khi process bắt đầu; không
phát sinh tài khoản QA và không phải blocker của kết quả Android live đã đạt.
Main APK cần được cập nhật trên thiết bị người dùng; QA chỉ thao tác 5556,
không thao tác máy 5554.
Xem kết quả, lệnh kiểm tra và giới hạn còn lại ở
[CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md) và
[`backend/cloudinary/README.md`](backend/cloudinary/README.md). Không dùng cấu
hình staging để deploy bản chính.

## 1. Tạo project trên Firebase Console

1. Mở [Firebase Console](https://console.firebase.google.com/) bằng tài khoản Google quản lý dự án.
2. Chọn **Create a project / Tạo dự án**, đặt tên gợi ý **Loopi Staging**.
3. Ghi lại **Project ID** Firebase hiển thị. Tên hiển thị và Project ID có thể khác nhau; Project ID staging phải khác `campusshare-bfa0b`.
4. Hoàn tất các bước tạo project. Google Analytics có thể để tắt nếu chưa dùng cho thử nghiệm.

## 2. Đăng ký ứng dụng Android staging

Trong project **Loopi Staging**, chọn biểu tượng Android hoặc **Project settings → Your apps → Add app → Android**:

- **Android package name:** `com.campus.share.staging`
- **App nickname:** `Loopi Staging`
- SHA-1 chưa cần cho phương thức Email/Password đang dùng.

Chọn **Register app**, tải **`google-services.json`** và đặt đúng tại:

```text
D:\Projects\ProjectAndroidStudio\CampusShare\app\src\staging\google-services.json
```

Giữ tên tệp như trên. Cấu hình chung `app/google-services.json` tiếp tục dành cho Loopi hiện tại. Nếu Console đưa hướng dẫn thêm plugin/SDK, source đã có plugin Google Services, Firebase Auth và Firestore; không cần thêm lần thứ hai.

## 3. Bật dịch vụ cho project staging

- **Authentication → Get started → Sign-in method:** bật **Email/Password**. Không cần bật Email link.
- **Firestore Database → Create database:** dùng Cloud Firestore Native/Standard phù hợp với Firebase SDK hiện tại; chọn vị trí lưu trữ phù hợp và bắt đầu ở **Production mode**. Đây là chế độ Rules ban đầu từ chối truy cập, không có nghĩa project staging trở thành production.
- **Ảnh hiện tại:** dùng Cloudinary qua Worker, không yêu cầu Firebase Storage,
  gói Blaze hoặc thêm thẻ cho luồng tích hợp này. Không cần bật Storage để thử
  luồng ảnh Cloudinary. Firebase Storage/`storage.rules` chỉ còn phục vụ đường
  ảnh cũ và kiểm thử tương thích bằng Emulator; nếu chủ dự án chọn sử dụng
  Firebase Storage thật sau này thì phải xem riêng điều kiện gói/billing trước
  khi tạo bucket hoặc triển khai Rules Storage.

Trước khi app đọc/ghi được dữ liệu cần triển khai `firestore.rules` và `firestore.indexes.json` lên đúng staging. Không bật Rules công khai để bỏ qua bước này.

## 4. Kiểm tra cấu hình và build

Trong Android Studio: **Sync Project with Gradle Files**, mở **Build Variants**, chọn `staging` cho module `app`.

Hoặc chạy từ terminal đã có JDK:

```powershell
.\gradlew.bat :app:validateStagingFirebaseConfig
.\gradlew.bat :app:assembleStaging
```

Có thể cố định thêm project mong đợi bằng:

```powershell
.\gradlew.bat :app:assembleStaging -PloopiStagingProjectId=YOUR_STAGING_PROJECT_ID
```

Gradle dừng với thông báo rõ khi thiếu cấu hình staging, JSON không hợp lệ, package không khớp hoặc staging dùng chung project với cấu hình app/debug/release hiện có. Nó không dùng cấu hình chung để thay thế file staging bị thiếu. APK sau khi build thành công nằm tại `app/build/outputs/apk/staging/app-staging.apk`.

## 5. Triển khai Rules/index sau khi đối chiếu

Đăng nhập CLI bằng tài khoản có quyền quản lý project staging:

```powershell
npx --no-install firebase login
```

Đối chiếu Project ID trong JSON, Firebase Console và lệnh deploy. Kiểm tra Rules hiện có trước khi thay thế; dùng project staging riêng mới tạo cho luồng thử này. Khi đã xác nhận mục tiêu:

```powershell
npx --no-install firebase deploy --project loopi-staging --only firestore --non-interactive
```

Lệnh này triển khai Rules và index từ source. Đã chạy thành công cho `loopi-staging` ngày 16/11/2026 sau khi đối chiếu trạng thái ban đầu. Ngày 17/11 chỉ triển khai bổ sung Rules hồ sơ bằng `--only firestore:rules`, như trạng thái bên dưới. Khi triển khai lại, vẫn đối chiếu Rules/index hiện có trước khi chạy. Chờ index sẵn sàng rồi làm luồng A/B trong [FIREBASE_SETUP.md](FIREBASE_SETUP.md).

## Trạng thái hồ sơ riêng ngày 17/11/2026

**Cập nhật sau đợt staging:** đã sửa lỗi thông tin trống cho bản Loopi thường và bổ sung `userProfiles` lên `campusshare-bfa0b` bằng cấu hình riêng `firebase.production.json`, giữ nguyên toàn bộ quyền cũ production. Không dùng `firebase.json` của staging để deploy production. Màn sau đăng nhập đã có tóm tắt và nút hoàn thiện/chỉnh sửa hồ sơ, tải lại khi quay về và giữ thông tin vừa đọc nếu lỗi mạng. Bộ Emulator hiện có **11/11** ca đạt (năm UI hồ sơ/tóm tắt), hồi quy form **7/7**; chi tiết trong [FIREBASE_SETUP.md](FIREBASE_SETUP.md). Phần tóm tắt chỉ thay đổi Android, không deploy thêm Rules. Các dòng dưới ghi lại lượt staging trước thay đổi production.

**Ảnh sản phẩm và tin đăng, 17/11/2026:** source hỗ trợ chọn/sắp xếp/đặt ảnh bìa/xóa (tối đa5), nén JPEG1600px/2MiB, upload Storage Emulator, retry, rồi lưu paths trong Firestore. Staging Rules được đối chiếu baseline trước deploy, triển khai `firestore.rules` riêng lên `loopi-staging`, rồi xác nhận `matchesLocal=true`; production không thay đổi. Emulator đạt **72/72 Firestore Rules, 9/9 Storage Rules, 6/6 policy unit tests, 15/15 Auth/Firestore/Storage Android**. Debug/staging/test build thành công; UI hồi quy **7/7**, auth validation/cooldown **6/6**. Storage thật chưa sẵn sàng: billing/API chưa bật và bucket chưa có. Không deploy Storage Rules, không bật billing.

- Source đã tích hợp hồ sơ riêng tại `userProfiles/{uid}` với đúng tám trường; chỉ chủ UID được đọc/tạo/sửa, không cho client liệt kê hoặc xóa. `contactEmail` tách biệt email đăng nhập Firebase Auth; avatar và nháp đăng tin vẫn ở thiết bị, được tách theo project/UID. Chi tiết schema và hành vi lỗi/xung đột ở [FIREBASE_SETUP.md](FIREBASE_SETUP.md).
- Trước deploy đã đối chiếu Rules đang publish và xác nhận khớp bản chuẩn ngày 16/11; diff chỉ bổ sung `userProfiles`, không thay đổi phần listings. Đã chạy thành công `node node_modules/firebase-tools/lib/bin/firebase.js deploy --project loopi-staging --only firestore:rules --non-interactive`; không triển khai lại indexes.
- Snapshot `.freebuff/profile-staging-after.json` xác nhận project `loopi-staging` và **`matchesLocal=true`** sau deploy. Không thay đổi project production `campusshare-bfa0b`.
- **65/65 Rules tests, 21/21 unit tests đạt**; `:app:assembleDebug` và `:app:assembleStaging` thành công. Bộ Android Emulator mở rộng gồm hai ca listings và bốn ca hồ sơ đạt **6/6**, không bỏ qua, trong **17,286 giây**; log `.freebuff/profile-android-emulator-tests.log` ghi `OK (6 tests)`.
- Ca offline tắt mạng trước khi gọi đọc/lưu; ca đổi tài khoản đổi phiên trước request. Chưa mô phỏng mất mạng lúc commit/chờ xác nhận máy chủ hoặc đổi tài khoản trong khi request đang thực hiện. Chưa kiểm chứng luồng UI hồ sơ với Firebase staging thật.
- Kiểm thử hồi quy UI trên AVD riêng `LoopiProfileUiQa` (`emulator-5556`) đạt **7/7**, không lỗi/thất bại/bỏ qua, trong **96,088 giây**; log `.freebuff/profile-ui-tests.log` ghi `OK (7 tests)`. Gồm `ProfileUiTest` (1), `AccountUiTest` (2), `PostFormUiTest` (1), `EditPostUiTest` (2), `PostDraftScopeUiTest` (1). Lượt trước trên `emulator-5554` có ca bỏ qua để giữ phiên đang đăng nhập nên không tính; chỉ lấy lượt cuối đủ bảy ca. Kết quả UI hồi quy này và các kết quả listings/Auth ngày 16/11 bên dưới không thay thế kiểm chứng luồng UI hồ sơ mới trên staging thật.

## Trạng thái staging ngày 16/11/2026

- Source đã có build type staging và tên ứng dụng riêng.
- Firebase CLI đã đăng nhập và truy cập được `loopi-staging`. Đã xác minh database `(default)` là **Firestore Native / Standard**, vị trí **`asia-southeast1`**; Authentication **Email/Password đã bật**.
- Cấu hình `app/src/staging/google-services.json` khớp project `loopi-staging` và package `com.campus.share.staging`.
- Trạng thái trước triển khai được lưu tại `.freebuff/staging-before.json`: Rules mặc định từ chối toàn bộ truy cập, chưa có composite index. Đây là bản ghi kiểm chứng cục bộ, không phải bản sao lưu dữ liệu người dùng.
- Deploy Rules/index thành công bằng lệnh ở mục 5. `.freebuff/staging-after.json` xác nhận Rules đang publish khớp **source tại thời điểm 16/11/2026**, trước phần `userProfiles`, và cả hai index (`status + createdAt`, `sellerUid + createdAt`) ở trạng thái **READY**. Project production `campusshare-bfa0b` không bị thay đổi.
- `:app:assembleStaging :app:assembleStagingAndroidTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging` đã build thành công. APK staging có package `com.campus.share.staging`, phiên bản `1.0-staging`, tên `Loopi Staging`; không mang chính sách HTTP loopback của debug.
- Đã cài app/test APK staging thành công lên `emulator-5554`, mở Splash thành công (`Status: ok`) và xác nhận Loopi Staging cùng tồn tại với Loopi hiện tại.
- Kiểm thử staging thật `MarketplaceStagingIntegrationTest` đạt **1/1**, không lỗi/thất bại/bỏ qua; log `.freebuff/staging-live-test.log` ghi `OK (1 test)`, thời gian 11,073 giây. Đã kiểm chứng Auth hai tài khoản, hai truy vấn composite index, quyền khác chủ, dữ liệu công khai, vòng đời tạo/sửa/đã bán/xóa tin và cleanup tài khoản/tin thử.
- Kiểm thử Emulator vẫn chạy riêng bằng `npm run test:android:marketplace`, không cần chọn build variant staging.

## 6. Kiểm thử Android trên staging thật

`MarketplaceStagingIntegrationTest` có một ca kiểm tra tầng SDK/repository. Nó chỉ chạy khi có argument `loopiLiveStaging=true`, xác minh package/project staging trước khi tạo hai tài khoản tạm và một tin đăng. Test kiểm tra hai truy vấn cần composite index, quyền khác chủ, dữ liệu công khai, sửa/đánh dấu đã bán/xóa tin; sau đó dọn đúng tài khoản/tin do nó tạo. Test dùng các Firebase app có tên riêng, không thay đổi phiên đăng nhập mặc định và không gửi email xác minh/khôi phục.

Với một Android emulator đã kết nối, chạy từ terminal đã có JDK:

```powershell
.\gradlew.bat :app:connectedStagingAndroidTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging -Pandroid.testInstrumentationRunnerArguments.class=com.campus.share.data.MarketplaceStagingIntegrationTest -Pandroid.testInstrumentationRunnerArguments.loopiLiveStaging=true
```

Kiểm tra báo cáo phải có **1 test thực sự chạy**, không lỗi, thất bại hoặc bỏ qua. Không chạy đồng thời với thao tác thủ công trên emulator. Thuộc tính `loopiTestBuildType` mặc định là `debug`; chỉ chấp nhận `debug` hoặc `staging`. Ca kiểm thử này kết nối Firebase staging thật, không dùng Firebase Emulator. Nó không thay thế kiểm tra giao diện trên hai thiết bị, hành vi mất mạng hoặc việc nhận email thật.

Lượt đã đạt ngày 16/11/2026 chạy trực tiếp sau khi cài cả hai APK:

```powershell
adb -s emulator-5554 shell am instrument -w -r -e class com.campus.share.data.MarketplaceStagingIntegrationTest -e loopiLiveStaging true com.campus.share.staging.test/androidx.test.runner.AndroidJUnitRunner
```

## Kiểm chứng chuẩn bị trước khi triển khai

- `:app:assembleDebug`, `:app:testDebugUnitTest` và `:app:processReleaseMainManifest` hoàn tất thành công. Unit test dùng lại kết quả hợp lệ: 18 test, không lỗi/thất bại/bỏ qua.
- Khi chưa có file staging, `:app:processStagingGoogleServices` dừng đúng tại `:app:validateStagingFirebaseConfig` trước khi xử lý Google Services, yêu cầu file riêng và package `com.campus.share.staging`.
- Build staging đầu tiên dùng `:app:assembleStaging :app:testDebugUnitTest -PloopiStagingProjectId=loopi-staging` đã thành công; lúc đó cấu hình mặc định chưa chọn staging cho instrumentation. Không tính các kết quả chuẩn bị này là kiểm thử cloud staging.

## 7. Kiểm thử UI trên hai thiết bị và mất mạng

Đã thêm `MarketplaceStagingUiTest` và runner `tests/android/run-staging-ui.ps1`. Chuẩn bị hai Android emulator, build cả app/test APK staging, rồi chạy:

```powershell
.\gradlew.bat :app:assembleStaging :app:assembleStagingAndroidTest -PloopiTestBuildType=staging -PloopiStagingProjectId=loopi-staging
.\tests\android\run-staging-ui.ps1 -SellerSerial emulator-5554 -BuyerSerial emulator-5556
```

Runner chỉ nhận hai emulator khác nhau và project `loopi-staging`. Nó cài APK, tạo hai tài khoản thử riêng và một tin; đăng/sửa/lưu tin bằng UI, kiểm tra Home/chi tiết/tin lưu trên máy mua, sửa khi Firestore bị ngắt mạng và xoay màn hình, sau đó đánh dấu đã bán/xóa qua repository để kiểm tra UI bên mua cập nhật. Mỗi phase phải thực sự chạy một test; test bị bỏ qua hoặc thất bại làm runner thất bại. Log và `summary.json` nằm trong `.freebuff/staging-ui-<thời điểm>/`.

Mặc định test dừng nếu có phiên đăng nhập sẵn, sao lưu những preferences nó sẽ thay đổi và chỉ cleanup đúng UID/ID đã ghi nhận. Runner luôn thử cleanup hai thiết bị đã bắt đầu kể cả khi một phase lỗi; marker được giữ lại nếu cleanup chưa hoàn tất. Không chạy song song với thao tác thủ công.

Nếu máy mua đang giữ **đúng phiên của kiểm thử email đã xác minh**, có thể dùng `-BuyerUsesVerificationSession`. Test kiểm tra UID/email với marker `staging_verification_test`; cleanup khôi phục dữ liệu cục bộ nhưng giữ tài khoản/phiên của máy mua. Nó không mượn một phiên bất kỳ và không gửi thêm email. Lệnh cho bố trí hiện tại:

```powershell
.\tests\android\run-staging-ui.ps1 -SellerSerial emulator-5556 -BuyerSerial emulator-5554 -BuyerUsesVerificationSession
```

**Kết quả UI hai thiết bị: chưa đạt toàn bộ luồng.** Đã xác nhận tạo tin bằng UI bên bán và mở/xem/lưu tin bằng UI bên mua. Các bước sau bị chặn bởi kết nối backend không ổn định trên emulator: Firestore `UNAVAILABLE` và Auth timeout; chưa tới kiểm tra UI sửa khi offline. Trong lần ghi tin lỗi, chẩn đoán ghi nhận Activity vẫn `RESUMED`, request đã được xử lý, nút thử lại được bật và nháp còn nguyên; không có bằng chứng để kết luận lỗi lifecycle/callback.

Lượt cuối được lưu ở `.freebuff/staging-ui-20261116-134425`. Auth có thể tạo tài khoản phía server sau khi SDK đã timeout, nên ngoài cleanup của runner đã rà đúng tám email fixture do các lượt chạy sinh ra: tìm thấy và xóa đúng hai UID/email tạo trễ, sau đó kiểm tra lại `remaining=[]` và `remainingListings=[]` trong `.freebuff/staging-fixture-final-audit.log`. Tài khoản/phiên xác minh email được giữ. Khi kết nối ổn định, khởi động lại hai emulator rồi chạy lại lệnh ở trên; chỉ coi luồng đạt khi `summary.json` có `success=true` và mọi phase chạy thực sự thành công.

## Kiểm chứng bổ sung ngày 16/11/2026, sau triển khai staging

- Đã sửa các lần tải mới để yêu cầu dữ liệu từ server; nút **Thử lại** bỏ qua cache 30 giây. Khi thất bại, giao diện giữ nội dung cũ và báo chưa tải được tin mới. Tạo/sửa/đóng/xóa tin dùng kiểm tra đọc server trước transaction để tránh ghi offline tự gửi sau khi UI đã báo lỗi; cách này thêm một lượt đọc tài liệu server cho mỗi lần mutation. Form giữ nháp và gắn lại request khi xoay màn hình.
- Màn tài khoản có thời gian chờ gửi lại email **60 giây theo UID**, được lưu qua recreation; chỉ bắt đầu đếm khi gửi thành công, gửi lỗi vẫn cho thử lại. Nhãn vào chợ đã mô tả đúng tin thật cùng nội dung minh họa.
- Unit tests debug **18/18 đạt**, không lỗi/thất bại/bỏ qua. `npm run test:android:marketplace` chạy lại đạt **2/2** với phần mở rộng kiểm tra offline; log `.freebuff/offline-marketplace-test.log` ghi `OK (2 tests)`, 12,573 giây. Đây là Auth/Firestore Emulator, không phải kết quả UI hai thiết bị trên staging.
- Lượt chạy cuối trên `emulator-5556`: `EmailVerificationCooldownTest` và `FirebaseAuthUiTest` đạt **6/6**, không bỏ qua, trong 23,549 giây (`.freebuff/staging-auth-ui-final.log`): ba ca cooldown và ba ca validation/lifecycle màn tài khoản. Lượt trước `.freebuff/staging-auth-ui-tests.log` có ba ca Auth UI bị bỏ qua vì đang giữ phiên; không dùng tổng của lượt trước để tính kết quả hiện tại.
- `FirebaseAuthIntegrationTest` trên staging đạt **1/1**, log `.freebuff/staging-auth-smoke.log`, 11,93 giây. Sau đó còn quan sát được phiên SDK thử cũ trên thiết bị dù cleanup đã chạy, nên kết quả này chưa đủ chứng minh phiên đã được xóa bền vững qua lần chạy tiếp theo; chỉ được dọn phiên sau khi đối chiếu đúng fixture.
- `StagingEmailVerificationTest` đã đăng ký tài khoản mới qua UI và gửi một email đến mailbox do chủ sở hữu cho phép. Người dùng xác nhận nhận thư và đã mở liên kết. Phase `check` trước khi bấm liên kết đạt **1/1**, `emailVerified=false` (`.freebuff/staging-email-check.log`, 5,128 giây); sau khi bấm đạt **1/1**, `emailVerified=true`, badge xác minh và các nút gửi/kiểm tra đã ẩn (`.freebuff/staging-email-verified.log`, 4,274 giây). Hai lượt check không gửi thêm email.
- Phase `send` tự động vẫn **thất bại vì chờ trạng thái UI quá 45 giây**, dù thư đã được gửi/nhận. Vì vậy không tính phase này là đạt và chưa xác nhận cooldown/recreation qua lượt gửi thực tế đó; nguyên nhân timeout còn cần chẩn đoán. Tài khoản/phiên được giữ để bảo toàn liên kết và kết quả xác minh; marker không lưu mật khẩu.

Tham khảo: [Firebase khuyến nghị project riêng theo môi trường](https://firebase.google.com/docs/projects/dev-workflows/general-best-practices), [cấu hình nhiều project](https://firebase.google.com/docs/projects/multiprojects), [thêm Firebase vào Android](https://firebase.google.com/docs/android/setup).
