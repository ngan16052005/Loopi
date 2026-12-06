# Loopi — vận hành luồng xóa tài khoản

Cập nhật: **19/11/2026**. Tài liệu này mô tả luồng xóa tài khoản đang có trong
source và phạm vi đã kiểm chứng; không phải xác nhận toàn ứng dụng đáp ứng mọi
điều kiện đưa lên store hoặc vận hành thương mại.

## Trạng thái và bằng chứng hiện tại

- Backend gateway đạt **59/59 tests cho mỗi cấu hình staging/production**.
- Firestore Rules đạt **164/164 tests cho mỗi source staging/production**.
- Worker production `loopi-photos`: version
  `b300111a-4821-4521-a8ac-0b8f72be1c6f`.
- Production Rules: ruleset
  `550fca61-9327-4971-99dc-9c69a07b5e58`; nội dung đọc lại sau deploy khớp source
  local đã kiểm tra.
- **Live production đạt 8/8**, run
  `qa-account-delete-1795066079400-b0e94fcb`: xóa hồ sơ, tin đăng, ảnh ACTIVE và
  ảnh PENDING vừa tải cùng tin nhắn của chủ tài khoản; giữ tin nhắn đối phương và
  phòng còn đọc được từ phía đối phương; gọi lại READY vẫn an toàn. Hai tài khoản
  Auth thử nghiệm được xóa sau bước dọn dữ liệu, cả hai URL ảnh Cloudinary thật
  trả HTTP 404. Metadata QA được dọn bằng helper có giới hạn đúng fixture và file
  recovery chứa bí mật thử nghiệm đã được xóa.

Bằng chứng cục bộ của lượt live nằm tại
`.freebuff/qa-account-delete-1795066079400-b0e94fcb.json` và
`.freebuff/account-deletion-production-live.log`. Thư mục `.freebuff` bị Git bỏ
qua; không đưa token, mật khẩu, khóa Worker hoặc file recovery vào commit/log
công khai. Kết quả này là kiểm chứng REST/backend production, không thay thế một
lượt kiểm thử toàn bộ UI Android của bản APK cuối cùng.

## Luồng người dùng và cách tiếp tục

1. Người dùng mở **Cá nhân → Đăng nhập & bảo mật → Xóa tài khoản vĩnh viễn** và
   nhập mật khẩu hiện tại trong dialog xóa tài khoản.
2. Android chụp đúng Firebase app/project/UID, xác thực lại email/mật khẩu rồi
   lấy ID token mới cho từng yêu cầu. Worker xác minh tài khoản thật bằng
   `accounts:lookup`; thao tác dọn dữ liệu yêu cầu lần xác thực gần đây không quá
   **300 giây**. Đổi phiên, đăng xuất hoặc đổi project làm lượt đang chạy dừng.
3. Android gọi `POST /v1/account-deletion/step` với body đúng `{}`. Không gửi UID,
   project, namespace hoặc cursor do người dùng chọn. Origin của bản chính là
   `https://loopi-photos.loopi-firestore-tests.workers.dev`; staging dùng cấu hình
   riêng, không tự chuyển qua production khi cấu hình staging lỗi.
4. Worker lưu dấu bắt đầu xóa và tiến trình có chữ ký rồi dọn từng phần. Một lượt
   Android có ngân sách **45 giây, tối đa 12 bước**; dữ liệu lớn hoặc dịch vụ chậm
   có thể cần nhiều lượt người dùng xác nhận.
5. Chỉ phản hồi đúng project/UID với `status: READY_FOR_AUTH_DELETE`, phase
   `VERIFY`, `retryAfterMs: 0` mới cho phép Android gọi xóa Firebase Auth. Auth
   không bị xóa trước khi Worker xác nhận các inventory thuộc phạm vi đã trống.
6. Nếu chưa hoàn tất, người dùng mở lại dialog của **đúng tài khoản** và nhập lại
   mật khẩu để tiếp tục. Worker đọc marker/checkpoint cũ; client không cần giữ
   cursor, mật khẩu hay token cho lần chạy sau. Đây là tiếp tục thủ công, **không
   có scheduler hoặc tác vụ tự chạy đến hết khi đóng app**.

Ngay khi marker đã tạo, không có thao tác hủy để khôi phục dữ liệu đã xóa. Mất
mạng, lỗi provider hoặc đổi phiên có thể xảy ra sau một phần mutation thành
công. App không được báo đã hoàn tất hoặc đã rollback trong trường hợp đó. Tin
ACTIVE có thể còn xuất hiện công khai trước khi đến bước xóa tin; marker chặn ghi
mới, không phải bộ lọc tự ẩn toàn bộ kết quả truy vấn công khai.

Nếu dọn dữ liệu đã xong nhưng bước xóa Auth lỗi/chưa rõ kết quả, dialog yêu cầu
thử hoàn tất lại; nếu đã thoát phiên thì đăng nhập lại. Chỉ coi Auth đã mất sau
phản hồi xóa thành công hoặc xác nhận thiếu người dùng đáng tin cậy của đúng
phiên đã chụp. Dọn local chỉ chạy sau khi xác nhận đó.

## Worker dọn những gì, theo thứ tự nào

| Bước | Hành vi hiện có |
|---|---|
| `FREEZE` | Tạo `accountDeletions/{uid}` bất biến với đúng `status: DELETING`, `startedAt` máy chủ và `schemaVersion: 1`. Rules chặn ghi bình thường vào hồ sơ, tin đăng, tạo/kích hoạt ảnh; chat có một trong hai UID đang xóa cũng ngừng nhận tin mới. Batch tạo marker cùng dữ liệu mới không vượt được chặn này. |
| `LEASES` | Kiểm tra từng trang tối đa 20 upload leases của chủ tài khoản. Chỉ receipt HMAC hợp lệ cho đúng lần tải, project và UID mới chứng minh lượt tải đã có kết quả xác định. |
| `CHATS` | Lấy một phòng còn chứa UID, xóa tối đa 20 tin nhắn do UID đó gửi mỗi bước. Khi không còn tin của mình, ẩn danh đúng bên đang xóa, xóa preview và loại riêng UID đó khỏi `participants`. Nếu là người bán, xóa snapshot tên/giá/ảnh tin đăng trong phòng. |
| `LISTINGS` | Dọn một tin thuộc `sellerUid` mỗi bước. Ảnh Firebase Storage cũ được tham chiếu bằng đường dẫn canonical phải dọn thành công trước khi mất tham chiếu. Schema ảnh lạ, quá giới hạn hoặc chưa cấu hình bucket sẽ chặn, không âm thầm bỏ qua. |
| `PHOTOS` | Dọn tối đa hai registry ảnh mỗi bước, gồm cả PENDING mới tải, ACTIVE, RETIRED và DELETED. Đi qua trạng thái hợp lệ, xác minh asset ID/version/metadata với Cloudinary, xóa bytes thật rồi xóa registry. Cờ DELETED do client ghi không được coi là bằng chứng provider đã xóa ảnh. |
| `NAMESPACE` | Liệt kê và dọn tối đa hai ảnh mỗi bước dưới đúng `loopi/{project}/listing-images/{uid}/`, sau khi xác minh metadata. Bắt cả ảnh đã lên provider nhưng chưa có registry do cuộc đua với marker. |
| `PROFILE` | Xóa riêng `userProfiles/{uid}`; không yêu cầu hồ sơ vẫn còn đầy đủ model hợp lệ. |
| `VERIFY` | Đọc mới lại tin đăng, thành viên phòng, registry ảnh, hồ sơ và namespace Cloudinary. Inventory lỗi không được coi là rỗng. Có dữ liệu trở lại thì quay về bước tương ứng; chỉ inventory sạch mới trả READY. |

Các thao tác Firestore/Storage dùng ID token của chính người dùng, chịu Rules.
Worker không dùng Firebase Admin để bỏ qua quyền. Cloudinary secret chỉ ở
Worker. Cleanup ảnh của **luồng xóa tài khoản** không phải chờ grace bảy ngày cho
PENDING; grace đó vẫn áp dụng cho cleanup ảnh bỏ dở thông thường ngoài luồng này.

## Dữ liệu được giữ lại và giới hạn phạm vi

| Dữ liệu | Sau luồng hiện tại |
|---|---|
| Tin nhắn do đối phương gửi | Giữ nguyên, kể cả nội dung văn bản có thể nhắc tới người đã xóa. Không sửa/xóa phát ngôn của đối phương để giả lập xóa toàn bộ lịch sử hai phía. |
| Phòng chat và khóa kỹ thuật | Giữ `buyerUid`, `sellerUid`, `listingId`, room ID và metadata bất biến cần cho cấu trúc/quyền; tên bên xóa là `Tài khoản đã xóa`. UID đó không còn trong `participants` nên mất quyền đọc phòng. Sau khi cả hai tự xóa, phòng kỹ thuật rỗng vẫn có thể tồn tại. Đây không phải xóa mọi dấu vết UID. |
| Tombstone | Giữ `accountDeletions/{uid}` để token cũ không tái tạo dữ liệu. Client không được sửa/xóa marker. |
| Upload leases và checkpoint | Giữ lease tuple bất biến, state/receipt và `accountDeletionJobs/{uid}` có payload/receipt ký HMAC. Đây là metadata kiểm soát an toàn/tiến trình, không tự xóa cùng Auth. Không có thời hạn retention tự động hiện được triển khai. |
| Legacy Firestore bị quarantine | `users`, `posts`, `conversations`, `notifications`, `reviews` vẫn deny-all và giữ dữ liệu. Không đoán quyền sở hữu để quét/xóa. Cần migration và quy trình kiểm kê riêng nếu dữ liệu thật còn nằm ở đây. |
| Ảnh/đối tượng legacy ngoài tham chiếu đã biết | Không quét mọi bucket, cloud hoặc namespace. Ảnh Storage chỉ được xử lý theo tham chiếu canonical đã xác thực; dữ liệu không xác định owner không được nhận là đã dọn. |
| Dữ liệu thiết bị | Sau xác nhận Auth đã xóa, dọn nháp tạo/sửa tin, avatar và trạng thái chat thuộc đúng project/UID cùng khóa cooldown xác minh email. Chỉ xóa file nội bộ thuộc mẫu đường dẫn an toàn nếu không còn tham chiếu ở preferences khác. Không đụng ảnh gốc của người dùng qua content URI. |
| Cache dùng chung, backup và thiết bị khác | Không quét sạch Firestore persistence, Glide cache, cache legacy hoặc preferences trộn nhiều chủ sở hữu. Không bảo đảm xóa bản sao lưu, file từng xuất ra, nội dung đối phương đã giữ hay cache trên mọi thiết bị. Các cache chưa xác định owner được giữ để tránh xóa nhầm. |

Cleanup local mang tính chọn lọc và có thể không hoàn tất khi bộ nhớ thiết bị
lỗi. Không diễn giải thông báo xóa tài khoản thành cam kết đã xóa tuyệt đối mọi
bản sao dữ liệu. Chính sách quyền riêng tư và retention cần mô tả đúng các phần
giữ lại này.

## Upload chưa rõ kết quả: xử lý 409

Mỗi lần upload tạo `photoUploadLeases/{uid}~{attemptId}` riêng trước khi gửi
Cloudinary POST. Lease có thời hạn tối đa 90 giây và không được tạo sau marker.
Chỉ kết quả xác định — hủy trước khi gửi provider, thành công đã xác minh hoặc
provider từ chối dứt khoát — mới nhận receipt `RESOLVED` có chữ ký Worker.

**Lease hết hạn không chứng minh upload đã bị hủy.** Timeout, mất phản hồi, 5xx,
response sai hoặc tiến trình chết trước khi lưu receipt có thể để lại kết quả
chưa rõ. PENDING chưa hết hạn trả `WAITING_UPLOADS`; lease hết hạn chưa xác định
hoặc receipt sai trả **409 `UPLOAD_OUTCOME_UNCERTAIN`**. Android hiện hiển thị lỗi
media bị chặn và giữ Auth, không tự vượt qua bằng cách chờ thêm hoặc đổi state.

Khi gặp trường hợp này, người vận hành cần:

1. Ghi lại đúng môi trường, UID, lease ID/public ID và thời điểm; giữ bằng chứng
   cần thiết trong nơi riêng. Không yêu cầu người dùng gửi mật khẩu hoặc ID token.
2. Đối chiếu log của đúng yêu cầu Worker/provider và metadata Cloudinary để có
   bằng chứng kết quả cuối cùng; xác nhận không còn yêu cầu cũ có thể tạo ảnh về
   sau. Chỉ đợi 90 giây, chỉ thấy cờ RESOLVED do client ghi hoặc chỉ thấy một lần
   lookup 404 chưa đủ chứng minh một request trước đó đã dừng.
3. Thực hiện reconciliation có kiểm soát trên đúng tuple nếu đã chứng minh kết
   quả. Source hiện **chưa có endpoint/lệnh sửa lease tự động** cho người dùng;
   mọi công cụ vận hành đặc quyền bổ sung phải được rà soát và giới hạn riêng.
4. Sau khi vướng mắc được xử lý đúng, để người dùng xác thực lại và tiếp tục luồng
   bình thường. Không xóa marker, bỏ qua trang lease, giả receipt, mở Rules hoặc
   xóa Auth trước để ép hoàn tất.

Các lỗi 409 khác như media legacy chưa xác định cũng cần xử lý tham chiếu/cấu
hình có bằng chứng. HTTP 401/403 cần xác thực lại và kiểm tra đúng môi trường;
429 cần chờ giới hạn; lỗi mạng/502/504 cho phép người dùng thử tiếp nhưng không
chứng minh request trước hoàn toàn chưa chạy.

## Checkpoint, chữ ký và luân chuyển khóa

`accountDeletionJobs/{uid}` có đúng `{payload, receipt}`; payload tối đa 12000 ký
tự. HMAC gắn tiến trình với project, UID và timestamp marker; client không được
dùng payload tự viết để nhảy bước. Upload receipt cũng gắn project, UID, attempt
ID, listing ID, hash, public ID và thời gian lease. Receipt đã resolve không được
client đổi sang chữ ký khác. Checkpoint không hợp lệ làm quét lại thận trọng;
receipt lease không hợp lệ chặn xóa Auth.

Hiện cả hai loại HMAC dùng `CLOUDINARY_API_SECRET` của đúng Worker, với domain
chữ ký tách biệt. **Luân chuyển secret có thể làm receipt cũ không còn hợp lệ**:
checkpoint phải quét lại, lease cũ có thể chuyển sang tình huống 409. Source chưa
có key ID/phiên bản hoặc bộ xác minh đa khóa tự động. Trước khi đổi khóa cần kiểm
kê leases/checkpoints, chuẩn bị phương án xác minh/migration có kiểm soát cho
receipt cũ và kiểm thử lại. Không suy ra outcome từ cờ state để ký lại hàng loạt;
không đưa khóa cũ/mới vào APK, source, report hoặc chat. Khi có sự cố lộ khóa,
thực hiện quy trình ứng phó và reconciliation phù hợp, không hạ bảo vệ xóa dữ
liệu chỉ để tránh lỗi tiếp tục.

## Source và kiểm tra hồi quy

- Worker phases, kiểm kê và HMAC:
  [account-deletion.mjs](backend/cloudinary/src/account-deletion.mjs).
- Xác thực endpoint, upload barrier và đối chiếu provider:
  [gateway.mjs](backend/cloudinary/src/gateway.mjs).
- Quyền hiện hành:
  [firestore.rules](firestore.rules),
  [firestore.production.rules](firestore.production.rules).
- Điều phối Android:
  [FirebaseAuthGateway.java](app/src/main/java/com/campus/share/auth/FirebaseAuthGateway.java),
  [AccountDeletionCoordinator.java](app/src/main/java/com/campus/share/auth/AccountDeletionCoordinator.java),
  [AccountDeletionHttpClient.java](app/src/main/java/com/campus/share/auth/AccountDeletionHttpClient.java),
  [DeleteAccountDialog.java](app/src/main/java/com/campus/share/ui/auth/DeleteAccountDialog.java).
- Dọn local chọn lọc:
  [AccountLocalDataCleaner.java](app/src/main/java/com/campus/share/auth/AccountLocalDataCleaner.java).
- Rules regression:
  [account-deletion.rules.test.mjs](tests/firestore/account-deletion.rules.test.mjs).
- Backend tests:
  [account-deletion.test.mjs](backend/cloudinary/test/account-deletion.test.mjs).
- Live QA có opt-in, tạo tài khoản/ảnh disposable thật:
  [live-account-deletion.mjs](backend/cloudinary/test/live-account-deletion.mjs).

Kiểm thử local không cần trỏ vào dữ liệu thật: chạy gateway tests và Firestore
Rules trên project demo/loopback theo cấu hình test hiện có. Lượt live production
là thao tác riêng có tạo/xóa tài nguyên thật; không chạy như test local mặc định.
Helper đặc quyền dọn metadata của lượt QA không phải API xóa tài khoản dành cho
người dùng, không được dùng để quét collection thật hoặc thay cơ chế xác minh.

## Xác minh Android cuối ngày 19/11/2026

- Build trong Android Studio thành công, không có lỗi được báo cáo. Gradle đã
  build cả APK `debug` và APK instrumentation của bản chính.
- **83/83 unit test**, không lỗi hoặc bỏ qua. Assertion cảnh báo được chuẩn hóa
  hoa/thường bằng `Locale.ROOT`; vẫn bắt buộc thông báo xóa một phần dữ liệu.
- **25/25 integration Android** trên duy nhất `emulator-5556`, project
  `demo-loopi-rules` và các Firebase Emulator loopback, trong **80,451 giây**.
  Có kiểm tra phòng chat sau khi một bên xóa: người còn lại vẫn thấy phòng và
  lịch sử hợp lệ, gửi mới bị chặn, UID đã bị loại không còn quyền đọc.
- **2/2 UI test**, không bỏ qua, trong **25,306 giây**: form, trạng thái khi xoay
  màn hình, nội dung cảnh báo và dọn đúng local scope; dữ liệu tài khoản khác
  và file còn được tham chiếu được giữ lại.
- **1/1 Android production integration** trong **25,247 giây**, tạo một tài
  khoản mới bằng Firebase app có tên riêng, chạy gateway thật rồi mới xóa Auth.
  Test xác nhận phiên Firebase mặc định không thay đổi. Kiểm tra Admin sau đó
  xác nhận Auth đã vắng và các inventory của UID thử đều trống; chỉ hai document
  kỹ thuật của đúng fixture mới được dọn.

Bằng chứng local được bỏ qua bởi Git:

- `.freebuff/account-deletion-android-regression-final.log`
- `app/build/test-results/testDebugUnitTest/TEST-*.xml`
- `.freebuff/account-deletion-ui-final.log`
- `.freebuff/account-deletion-android-live.log`
- `.freebuff/account-deletion-android-cleanup-1795068041354.json`

APK đã kiểm thử là `app/build/outputs/apk/debug/app-debug.apk`, package
`com.campus.share`, Firebase `campusshare-bfa0b`. Chọn build variant `debug`
và Run để cập nhật bản Loopi chính trên thiết bị cần sử dụng. Lượt QA không
cài hoặc thay đổi app trên emulator/thiết bị của người dùng.

