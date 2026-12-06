# Loopi — thiết lập backend trò chuyện

Cập nhật: **19/11/2026**. Chat tiếp tục dùng Java/XML và Firebase của dự án hiện có.

## Trạng thái hiện tại

- Source dùng `chatRooms/{roomId}` và `chatRooms/{roomId}/messages/{messageId}`.
  Quyền mới đã có trong cả `firestore.rules` và `firestore.production.rules`.
- **Rules local đã đạt 133/133 với source staging và 150/150 với source production**,
  không lỗi hoặc bỏ qua. Bao gồm 43 ca chat; bộ production có thêm 17 ca quarantine
  legacy. Các ca listing/photo và hồ sơ vẫn đạt.
- IDE build thành công; **58/58 unit tests** và **25/25 Android local regression**
  đạt, không bỏ qua. Lượt local cuối chạy trong **82,032 giây**; log
  `.freebuff/chat-android-local-final.log` và `.freebuff/chat-android-local-final.exit`
  có mã 0.
- **Rules chat production đã deploy thành công**, chỉ thay Rules. Kiểm tra sau
  deploy xác nhận published Rules khớp source; các collection legacy giữ dữ liệu.
- **Android chat production thật đạt 1/1**, không lỗi hoặc bỏ qua, trong
  **13,219 giây**; log `.freebuff/chat-production-live-android.log`.
  Phiên mặc định giữ nguyên; test đã xóa tin đăng và ba tài khoản Auth QA.
- **Fixtures của ca chat đã dọn sạch:** tin đăng, ba tài khoản Auth, một phòng
  và hai messages QA. Helper đặc quyền đã kiểm tra phòng trả 404, danh sách
  messages rỗng; report `.freebuff/chat-production-cleanup-1795063736806.json`,
  hoàn tất lúc **11:48:56 ngày 19/11/2026** giờ địa phương. Không xóa dữ liệu
  ngoài các ID QA đã xác nhận trong manifest.
- Production đang dùng Firebase project `campusshare-bfa0b`, package
  `com.campus.share`. Luồng ảnh Cloudinary của main đã được kiểm chứng thật trước
  đợt chat này; xem [CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md).
- Không deploy source staging mới trong đợt này: Worker staging còn ở vòng đời
  ảnh cũ. Source staging được dùng cho kiểm thử local; cần đối chiếu và đồng bộ
  Worker/Rules trước một lần triển khai staging mới.

Log local: `.freebuff/chat-security-rules-staging.log`,
`.freebuff/chat-security-rules-production.log`. Bằng chứng giữ nguyên các khối
listing/photoAssets/userProfiles: `.freebuff/chat-security-rule-preservation.json`.
Deployment log: `.freebuff/chat-production-rules-deploy.log`; đối chiếu remote
`matchesLocal=true`: `.freebuff/chat-production-after-1795063407037.json`.
SHA-256 source Rules production:
`B9AB268AD4C1E2AFD0E6A92ED91BEA0908A95B092241C0D7B31EB897B809851C`.

Main APK: `app/build/outputs/apk/debug/app-debug.apk`, build **19/11/2026 lúc
11:37:06** giờ địa phương. Test APK cập nhật **11:41:13**. Không thao tác thiết bị
người dùng `emulator-5554`; các ca Android dùng QA5556.

## Collection và nguồn dữ liệu

Mỗi phòng là một cuộc trò chuyện giữa buyer và seller về một tin đăng:

```text
chatRooms/{listingId}_{buyerUid}
chatRooms/{listingId}_{buyerUid}/messages/{messageId}
```

ID phòng giữ đúng `ChatRoom.buildRoomId()` hiện có. Buyer khởi tạo phòng; seller
mở phòng đã tồn tại qua danh sách hội thoại. Client không tạo phòng với chính mình.

Khi tạo lần đầu, `ChatRepository` đọc tin từ server trong transaction. Không dùng
tiêu đề, giá, seller hoặc URL ảnh do một `PostItem` cũ hay Intent gửi vào làm
nguồn quyết định dữ liệu phòng. Tin phải tồn tại và còn `ACTIVE`, seller phải
khác buyer. Hai lượt tạo đồng thời dùng lại cùng phòng; mở lại không ghi đè phòng,
xóa lịch sử hoặc làm mới preview bằng metadata cũ.

### Tài liệu phòng

| Trường | Quy tắc |
|---|---|
| `buyerUid`, `sellerUid` | UID hợp lệ, khác nhau; buyer tạo phòng phải trùng Firebase Auth UID. |
| `participants` | Chính xác `[buyerUid, sellerUid]`, không thêm người hoặc đổi thứ tự. |
| `buyerName` | Tên hiển thị buyer, không trống, tối đa 80 ký tự; không phải nhãn xác minh danh tính. |
| `sellerName` | Tên từ tin đăng đã trim, tối đa 80 ký tự; thiếu hoặc chỉ có khoảng trắng dùng `Người bán`. |
| `listingId` | ID tin hợp lệ, tối đa 128 ký tự; phòng có đúng ID `listingId + "_" + buyerUid`. |
| `listingTitle` | Không trống, tối đa 120 ký tự, khớp tin `ACTIVE` khi tạo. |
| `listingPrice` | Chuỗi tối đa 64 ký tự, khớp `priceText` của tin khi tạo. |
| `postType` | Một trong năm loại hiện có, khớp tin; tin cũ thiếu trường dùng `DO_CU`. |
| `listingPhotoUrl` | Rỗng hoặc đúng URL HTTPS canonical của ảnh Cloudinary đầu tiên trong tin, tối đa 2048 ký tự. |
| `lastMessage`, `lastSenderUid` | Rỗng khi khởi tạo; sau đó chỉ thay đổi cùng message hợp lệ. |
| `lastMessageId` | Client mới khởi tạo rỗng; Rules vẫn chấp nhận phòng cũ thiếu trường. Mỗi lần gửi mới phải chỉ đúng message mới. |
| `createdAt`, `updatedAt` | Server timestamp; `createdAt` bất biến. |

Ảnh Firebase cũ vẫn được đọc trong luồng tin đăng. Với phòng mới có ảnh đầu tiên
là Firebase, thumbnail chat để trống; không nhận URL có token hoặc URL tùy ý từ
client để tránh ảnh theo dõi/giả mạo. Thumbnail phòng cũ không bị đổi trong đợt này.

Danh tính, người tham gia, tên và metadata tin được đóng băng trong phòng. Đổi tên
hồ sơ, sửa tin hoặc đổi ảnh bìa không tự ghi lại phòng cũ. Phòng đã có vẫn cho hai
người tiếp tục nhắn sau khi tin được đánh dấu `SOLD` hoặc bị xóa.

### Tài liệu tin nhắn

Message có đúng bốn trường:

| Trường | Quy tắc |
|---|---|
| `senderUid` | Firebase Auth UID của người gửi; phải là thành viên phòng. |
| `senderName` | Đúng tên buyer/seller đã lưu trong phòng, không lấy tên tùy ý caller truyền vào. |
| `text` | Chuỗi không chỉ có khoảng trắng, tối đa 1000 ký tự. |
| `sentAt` | Server timestamp của lần gửi. |

Message ID chỉ chứa ký tự an toàn và dài tối đa 128 ký tự. Message không được sửa,
ghi đè hoặc xóa từ client, kể cả người gửi. Không thêm trường ngoài schema.

## Quyền và tính nguyên tử

- Chỉ người đã đăng nhập và có UID trong `participants` được đọc phòng/tin nhắn.
  Danh sách phòng phải có truy vấn `participants array-contains <UID đang đăng nhập>`;
  query toàn bộ phòng hoặc query theo UID người khác bị từ chối.
- Một buyer chỉ được kiểm tra phòng chưa tồn tại có deterministic ID kết thúc đúng
  UID của mình. Điều này phục vụ luồng get-or-create, không mở quyền đọc phòng có thật.
- Gửi tin phải đồng thời tạo message và cập nhật đúng bốn trường preview:
  `lastMessage`, `lastSenderUid`, `lastMessageId`, `updatedAt`.
- Rules dùng `getAfter()` để đối chiếu hai phía: preview trỏ tới message mới trong
  chính phòng đó; nội dung, sender và timestamp phải khớp. Preview không tự ghi
  riêng, không replay message cũ, không trỏ sang phòng khác và không dùng một
  preview để hợp thức hóa nhiều message.
- Phòng phải tồn tại trước lần gửi; client không ghép tạo phòng và message đầu
  tiên thành cùng một batch trái schema khởi tạo.
- Android kiểm tra phiên và đọc server trước mutation, dùng transaction cho send.
  Offline hoặc lỗi quyền không được coi là “phòng chưa tồn tại”; không âm thầm
  xếp hàng một send thành công giả. Message reference ổn định qua retry transaction.
- Client không có quyền xóa phòng hoặc lịch sử chat. Không đưa Admin SDK, service
  account hoặc credential Firebase CLI vào APK.

## Quarantine collection legacy

Đợt ảnh production trước đó giữ nguyên quyền legacy để tránh thay đổi ngoài phạm
vi. Đợt chat này chủ động thay các quyền đó bằng **recursive deny-all** cho:

`users`, `posts`, `conversations`, `notifications`, `reviews`.

Inventory source app/backend không có caller cho năm collection này. Kiểm tra
metadata production vẫn thấy một số tên collection legacy; không suy ra rằng
chúng rỗng. Thay Rules **không xóa, chỉnh sửa hoặc di chuyển tài liệu**.

Không tự đoán `ownerUid`, `userId` hay `participants` từ dữ liệu cũ để mở quyền.
Nếu cần đưa dữ liệu legacy vào chức năng mới, phải thiết kế migration tin cậy:
đối chiếu chủ sở hữu/người tham gia, xác nhận schema, lập kế hoạch kiểm tra và
khôi phục riêng. Chưa có migration tự động từ `conversations` sang `chatRooms`.

Các khối Rules của `listings`, `photoAssets` và `userProfiles` giữ nguyên; không
thay namespace ảnh, vòng đời asset hoặc quyền hồ sơ riêng trong đợt chat này.

## Kiểm thử local

Các lệnh sau chỉ dùng project giả `demo-loopi-rules`, Firestore Emulator loopback
`127.0.0.1:8080`. Không chạy cùng lúc với Android regression dùng cổng 8080/9099/9199.

```powershell
$env:JAVA_HOME = 'D:\AndroidStudio\jbr'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:JAVA_TOOL_OPTIONS = '-Djava.net.preferIPv4Stack=true -Djdk.net.unixdomain.tmpdir=C:\Windows\Temp'

# Cả ba suite cùng một source staging.
$env:LOOPI_CHAT_RULES_FILE = 'firestore.rules'
$env:LOOPI_LISTING_RULES_FILE = 'firestore.rules'
$env:LOOPI_PROFILE_RULES_FILE = 'firestore.rules'
& .\node_modules\.bin\firebase.cmd emulators:exec --only firestore --project demo-loopi-rules --config firebase.json "node --test --test-concurrency=1 tests/firestore/*.test.mjs"

# Cả ba suite dùng source production; thêm 17 ca quarantine.
$env:LOOPI_CHAT_RULES_FILE = 'firestore.production.rules'
$env:LOOPI_LISTING_RULES_FILE = 'firestore.production.rules'
$env:LOOPI_PROFILE_RULES_FILE = 'firestore.production.rules'
& .\node_modules\.bin\firebase.cmd emulators:exec --only firestore --project demo-loopi-rules --config firebase.json "node --test --test-concurrency=1 tests/firestore/*.test.mjs tests/production/legacy-permissions.rules.test.mjs"
```

Test chỉ nhận source staging/production đã allowlist, từ chối endpoint ngoài
loopback. Bộ test hiện đạt 133/133 và 150/150, gồm giả người gửi, đổi thành viên,
ghi đè phòng/message, tin không tồn tại/sai seller, metadata giả, unknown fields,
preview không có message, replay và liên kết chéo phòng. Các ca năm ảnh
activation/retirement/replacement trong giới hạn Rules vẫn đạt ở cả hai source.

Android local runner `npm.cmd run test:android:marketplace` dùng project demo,
ba Firebase emulators và QA serial `emulator-5556`; yêu cầu đủ **25 test thực sự
chạy**, không bỏ qua. Lượt cuối sau thay đổi chat đạt **25/25**, không lỗi/bỏ qua,
trong **82,032 giây**; `.freebuff/chat-android-local-final.log` kết thúc thành công.

## Triển khai production và kiểm thử thật

**Rules production đã deploy và xác nhận khớp source; live chat đạt 1/1,
fixtures của ca chat đã được dọn và kiểm tra.** Lần triển khai này dùng cấu hình production riêng và chỉ
đổi Rules, không thay Storage/index hoặc xóa dữ liệu legacy. Log/snapshot và
SHA-256 được ghi ở phần trạng thái phía trên.

Các lệnh dưới đây ghi lại quy trình của đợt triển khai này. Helper `before` đối
chiếu baseline trước đợt chat; không dùng lại baseline đó cho thay đổi tương lai.
Mọi lần deploy tiếp theo cần snapshot mới và review drift trước khi ghi.

```powershell
# Helper của lượt vận hành này: đối chiếu snapshot trước deploy.
node.exe .freebuff/inspect-chat-production.cjs before

# Chỉ Rules; không xóa dữ liệu hoặc thay Storage/index trong bước này.
npx.cmd --no-install firebase deploy --project campusshare-bfa0b --config firebase.production.json --only firestore:rules --non-interactive

# Phải xác nhận published Rules khớp đúng source sau deploy.
node.exe .freebuff/inspect-chat-production.cjs after
```

Sau build/cài main APK và test APK lên **QA5556**, ca thật yêu cầu cả hai opt-in:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -s emulator-5556 shell am instrument -w -r `
  -e class com.campus.share.data.ChatProductionIntegrationTest `
  -e loopiLiveProduction true -e loopiLiveChat true `
  com.campus.share.test/androidx.test.runner.AndroidJUnitRunner
```

Không truyền `loopiLiveStaging`, tham số emulator hoặc local marketplace. Test
xác nhận package/project trước khi ghi, dùng ba FirebaseApp/Auth có tên riêng
và cache trong bộ nhớ cho buyer/seller/stranger. Chỉ tạo email QA
`@example.invalid`, không gửi email xác minh/khôi phục và không thay phiên mặc định.

Ca thật kiểm tra hai chiều send/receive, realtime listener, preview/message khớp
nhau, mở lại không reset phòng, stranger bị từ chối và caller không được cung cấp
UID người khác. Test tự dọn tin đăng/tài khoản QA khi đủ điều kiện; phòng và message
được dọn bằng bước đặc quyền riêng, vì Rules không cấp delete cho mobile client.

**Kết quả production ngày 19/11:** 1/1 đạt trong 13,219 giây, không bỏ qua.
Đã đối chiếu message thật và realtime listener, danh sách phòng của buyer/seller,
stranger query không có phòng và không đọc được phòng riêng, từ chối UID giả,
preview giữ nguyên khi mở lại, tên người gửi theo phòng và timestamp khớp.
Phiên Firebase mặc định không đổi. Tin đăng và ba tài khoản Auth QA đã xóa;
cleanup có đặc quyền đã xóa đúng một phòng cùng hai messages, kiểm tra phòng
trả 404 và messages rỗng. Bằng chứng:
`.freebuff/chat-production-cleanup-1795063736806.json`. Manifest của chính lượt
này: `.freebuff/chat-production-live-fixtures.json`, run
`qa-chat-android-6d941a58-706e-4e2f-a88d-5d83877d60ce`.

### Cleanup đúng manifest QA

Logcat tag `LoopiChatLive` ghi manifest định danh công khai của chính lượt chạy.
Lưu nguyên các ID đó vào `.freebuff/chat-production-live-fixtures.json`, gồm:

```json
{
  "projectId": "campusshare-bfa0b",
  "runId": "<runId trong log QA>",
  "listingId": "<qa-chat-android-... của lượt chạy>",
  "roomId": "<listingId>_<buyerUid>",
  "buyerUid": "<UID buyer QA>",
  "sellerUid": "<UID seller QA>",
  "strangerUid": "<UID stranger QA>"
}
```

Không tự tạo hoặc đoán manifest từ phòng người dùng. Helper
`.freebuff/cleanup-chat-production.cjs` là công cụ vận hành của lượt QA này,
không phải endpoint app và không có trong APK. Nó dùng phiên Firebase CLI có đặc
quyền đã đăng nhập, kiểm tra cố định project, prefix ID QA, ba UID khác nhau,
đúng cặp người tham gia, phòng không quá bốn giờ, tối đa 20 message đúng sender
và timestamp. Chỉ đọc/xóa đúng phòng trong manifest và message của phòng đó;
không quét tất cả hội thoại. Commit delete dùng updateTime để không xóa qua drift.

```powershell
node.exe .freebuff/cleanup-chat-production.cjs
```

Chỉ báo QA đã dọn xong sau khi helper xác nhận phòng không tồn tại, messages rỗng,
và tạo report `.freebuff/chat-production-cleanup-*.json`. Kiểm tra riêng kết quả
cleanup tin đăng/Auth của instrumentation; helper này không xóa tài khoản Auth
hoặc dữ liệu người dùng khác. Nếu bước nào lỗi, giữ dấu vết/manifest để xử lý đúng
fixture, không mở quyền client hoặc dùng recursive delete toàn collection.

## Giới hạn còn lại

- Chưa có hệ thống quản trị báo cáo/kháng nghị. `UgcModerationStore` hiện lưu
  report/block trên thiết bị; ẩn nội dung cục bộ không đồng nghĩa đã gửi báo cáo
  đến server hay áp dụng block trên mọi thiết bị.
- Chưa có migration/quy trình lưu trữ hoặc xóa lịch sử chat tùy ý bằng backend
  quản trị. Xóa tin nhắn do chính mình gửi chỉ được mở trong luồng xóa tài khoản
  có marker và xác thực gần đây; không cho xóa tin của đối phương.
- Chưa có push tin nhắn từ backend khi người nhận không mở app. Realtime listener
  hiện tại không thay thế luồng push thông báo.
- Luồng xóa tài khoản hiện dọn tin nhắn do chính UID gửi, ẩn danh đúng bên và
  loại UID khỏi thành viên phòng, dọn tin/ảnh/hồ sơ trước khi xóa Auth. Tin nhắn
  đối phương, khóa kỹ thuật và metadata kiểm soát được giữ lại; xem phạm vi và
  bằng chứng tại [ACCOUNT_DELETION.md](ACCOUNT_DELETION.md). Helper cleanup QA
  theo manifest vẫn là công cụ thử riêng, không phải dịch vụ account cascade.
- Dọn ảnh Cloudinary vẫn theo owner và có giới hạn; chưa có scheduler/reconciliation
  toàn hệ thống. Xem [CLOUDINARY_SETUP.md](CLOUDINARY_SETUP.md).
- Listener message hiện tải lịch sử phòng theo `sentAt`; pagination lịch sử và
  kiểm soát tăng trưởng cần thiết kế tiếp trước khi phòng có lịch sử lớn.
- Không suy ra toàn ứng dụng sẵn sàng thương mại chỉ từ các kiểm thử chat/ảnh.

