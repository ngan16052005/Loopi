// Explicit opt-in script to seed realistic initial community listings & Cloudinary photos
// into Firebase production (campusshare-bfa0b) using 4 dedicated seller accounts.
// Credentials and seeded manifest are written ONLY to .freebuff/seed-accounts-production.json (gitignored).
import assert from 'node:assert/strict';
import dns from 'node:dns';
import { existsSync } from 'node:fs';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createHash, randomBytes } from 'node:crypto';
import { jpegDimensions } from '../src/gateway.mjs';

dns.setDefaultResultOrder('ipv4first');

assert.equal(
  process.env.LOOPI_SEED_PRODUCTION,
  'campusshare-bfa0b',
  'Set LOOPI_SEED_PRODUCTION=campusshare-bfa0b explicitly to seed live data.'
);
assert.ok(!process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST);

const PROJECT = 'campusshare-bfa0b';
const CLOUD_NAME = 'py4nfxxx';
const ORIGIN = 'https://loopi-photos.loopi-firestore-tests.workers.dev';
const FIRESTORE = `https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents`;
const JPEG_DIR = '.freebuff/seed-jpegs';
const MANIFEST_PATH = '.freebuff/seed-accounts-production.json';

const googleServices = JSON.parse(await readFile('app/google-services.json', 'utf8'));
assert.equal(googleServices.project_info.project_id, PROJECT);
const androidClient = googleServices.client.find(
  c => c.client_info.android_client_info.package_name === 'com.campus.share'
);
assert.ok(androidClient, 'Missing com.campus.share client in google-services.json');
const API_KEY = androidClient.api_key[0].current_key;

const SELLER_SPECS = [
  {
    key: 'secondhand',
    email: 'anhtuan.docu@loopi.vn',
    displayName: 'Anh Tuấn',
    phone: '0909123456',
    address: 'Ngõ 82 Chùa Láng, Đống Đa',
    city: 'Hà Nội',
    roleLabel: 'Chợ Đồ Cũ (Điện tử, Thời trang, Gia dụng, Phương tiện)',
  },
  {
    key: 'giveaway',
    email: 'chilan.tangdo@loopi.vn',
    displayName: 'Chị Lan',
    phone: '0966554433',
    address: 'Đường Thành Thái, Phường 14, Quận 10',
    city: 'TP.HCM',
    roleLabel: 'Tặng Đồ Miễn Phí 0đ & Sách Giáo Trình',
  },
  {
    key: 'lostfound',
    email: 'anhkhoa.thatlac@loopi.vn',
    displayName: 'Anh Khoa',
    phone: '0944556677',
    address: 'Đường Xuân Thủy, Dịch Vọng Hậu, Cầu Giấy',
    city: 'Hà Nội',
    roleLabel: 'Tìm Đồ Thất Lạc & Nhặt Được Của Rơi',
  },
  {
    key: 'rooms',
    email: 'cohong.phongtro@loopi.vn',
    displayName: 'Cô Hồng',
    phone: '0983112233',
    address: 'Ngõ 165 Cầu Giấy, Dịch Vọng',
    city: 'Hà Nội',
    roleLabel: 'Phòng Trọ Cho Thuê & Tìm Ở Ghép',
  },
];

// Ordered oldest -> newest so newest featured items appear first under orderBy(createdAt, DESC)
const LISTING_SPECS = [
  {
    id: 'seed_sh_jacket_kaki',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Áo khoác kaki đen lót lông ấm áp size L',
    description: 'Áo khoác kaki đen dày dặn có lớp lót nỉ ấm bên trong, khóa đồng mượt, mới mặc vài lần còn sạch đẹp như mới.',
    priceAmount: 290000,
    priceText: '290.000 đ',
    location: 'Hải Châu, Đà Nẵng',
    images: ['jacket_black.jpg'],
  },
  {
    id: 'seed_sh_giant_bike',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Xe đạp thể thao Giant khung nhôm đi học',
    description: 'Xe đạp thể thao khung hợp kim nhôm nhẹ, bộ đề 7 tốc độ chuyển mượt, phanh đĩa an toàn, phù hợp đạp đi học và rèn luyện sức khỏe.',
    priceAmount: 1450000,
    priceText: '1.450.000 đ',
    location: 'Bình Thạnh, TP.HCM',
    images: ['giant_bike.jpg'],
  },
  {
    id: 'seed_sh_desk_lamp',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Bàn làm việc gỗ sồi 1m2 kèm đèn bàn học',
    description: 'Mặt bàn gỗ sồi tự nhiên chống ẩm, chân sắt sơn tĩnh điện tháo lắp gọn nhẹ. Tặng kèm đèn bàn học ánh sáng vàng dịu mắt.',
    priceAmount: 480000,
    priceText: '480.000 đ',
    location: 'Thanh Xuân, Hà Nội',
    images: ['desk_lamp.jpg'],
  },
  {
    id: 'seed_sh_realme_7',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Điện thoại Realme 7 (6GB/64GB) pin 5000mAh',
    description: 'Máy phụ ít dùng, pin 5000mAh rất bền, màn hình 90Hz mượt mà, cảm biến vân tay nhạy, kèm củ sạc nhanh 30W theo máy.',
    priceAmount: 1850000,
    priceText: '1.850.000 đ',
    location: 'Thanh Xuân, Hà Nội',
    images: ['realme_7.jpg'],
  },
  {
    id: 'seed_sh_sneaker_41',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Giày sneaker cổ cao bóng rổ size 41 còn mới',
    description: 'Giày thể thao bóng rổ cổ cao giữ kỹ, đế cao su còn rất mới 95%, đi êm chân, phối đồ đi học hay chơi thể thao đều đẹp.',
    priceAmount: 680000,
    priceText: '680.000 đ',
    location: 'Cầu Giấy, Hà Nội',
    images: ['sneaker_1.jpg', 'sneaker_2.jpg'],
  },
  {
    id: 'seed_sh_ps4_slim',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Máy chơi game Sony PS4 Slim 1TB kèm tay cầm',
    description: 'Bộ PS4 Slim 1TB kèm tay cầm không dây DualShock 4 zin và 3 đĩa game bản quyền, máy chạy êm mát, hẹn test trực tiếp thoải mái.',
    priceAmount: 3200000,
    priceText: '3.200.000 đ',
    location: 'Bình Thạnh, TP.HCM',
    images: ['ps4_slim.jpg'],
  },
  {
    id: 'seed_sh_nikon_d7200',
    sellerKey: 'secondhand',
    postType: 'DO_CU',
    subStatus: '',
    title: 'Máy ảnh Nikon D7200 kèm ống kính fullbox',
    description: 'Máy ảnh DSLR Nikon D7200 bảo quản trong hộp chống ẩm, ngoại hình đẹp 96%, đầy đủ hộp, pin sạc zin, dây đeo và sách hướng dẫn.',
    priceAmount: 6500000,
    priceText: '6.500.000 đ',
    location: 'Đống Đa, Hà Nội',
    images: ['nikon_d7200.jpg'],
  },
  {
    id: 'seed_td_rice_cooker',
    sellerKey: 'giveaway',
    postType: 'TANG_DO',
    subStatus: '',
    title: 'Tặng nồi cơm điện mini & ấm siêu tốc sinh viên',
    description: 'Mình chuyển trọ mới có sẵn đồ bếp nên tặng lại nồi cơm điện mini 1.2L và ấm đun siêu tốc vẫn hoạt động tốt cho bạn sinh viên nào cần.',
    priceAmount: 0,
    priceText: 'Miễn phí (0đ)',
    location: 'Cầu Giấy, Hà Nội',
    images: ['rice_cooker.jpg'],
  },
  {
    id: 'seed_td_books_box',
    sellerKey: 'giveaway',
    postType: 'TANG_DO',
    subStatus: '',
    title: 'Tặng miễn phí bộ sách giáo trình & truyện cũ',
    description: 'Dọn phòng có thùng sách kỹ năng, tiếng Anh học thuật, kinh tế và tiểu thuyết văn học còn nguyên vẹn, tặng lại miễn phí cho các bạn yêu đọc sách.',
    priceAmount: 0,
    priceText: 'Miễn phí (0đ)',
    location: 'Quận 10, TP.HCM',
    images: ['books_giveaway.jpg'],
  },
  {
    id: 'seed_lf_cat_british',
    sellerKey: 'lostfound',
    postType: 'THAT_LAC',
    subStatus: '',
    title: 'Tìm mèo Anh lông ngắn màu xám đeo vòng cổ đỏ',
    description: 'Bé mèo tên Miu nặng khoảng 4kg, lông xám xanh mắt vàng đồng, có đeo vòng cổ vải màu đỏ đi lạc quanh khu Linh Đàm. Ai thấy bé xin báo giúp gia đình!',
    priceAmount: 1000000,
    priceText: 'Hậu tạ 1.000.000 đ',
    location: 'Hoàng Mai, Hà Nội',
    images: ['lost_cat.jpg'],
  },
  {
    id: 'seed_lf_smartkey_honda',
    sellerKey: 'lostfound',
    postType: 'NHAT_DUOC',
    subStatus: '',
    title: 'Nhặt được chìa khóa Smartkey Honda cổng chợ Tân Bình',
    description: 'Sáng nay mình nhặt được 1 remote Smartkey xe Honda màu đen có dây đeo vải trên bàn đá gần cổng chợ Tân Bình. Bạn nào đánh rơi nhắn mình mô tả nhận lại nhé.',
    priceAmount: 0,
    priceText: 'Miễn phí (0đ)',
    location: 'Tân Bình, TP.HCM',
    images: ['found_smartkey.jpg'],
  },
  {
    id: 'seed_lf_wallet_caugiay',
    sellerKey: 'lostfound',
    postType: 'THAT_LAC',
    subStatus: '',
    title: 'Rơi ví da màu đen quanh khu vực Cầu Giấy',
    description: 'Mình làm rơi chiếc ví da nam gấp đôi màu đen đoạn Xuân Thủy – Cầu Giấy, bên trong có giấy tờ tùy thân và thẻ sinh viên. Xin cảm ơn và hậu tạ người nhặt được!',
    priceAmount: 500000,
    priceText: 'Hậu tạ 500.000 đ',
    location: 'Cầu Giấy, Hà Nội',
    images: ['lost_wallet.jpg'],
  },
  {
    id: 'seed_rm_studio_30m2',
    sellerKey: 'rooms',
    postType: 'NHA_TRO',
    subStatus: 'Còn phòng',
    title: 'Chung cư mini 30m² full đồ gần Ngã Tư Sở',
    description: 'Căn hộ mini 30m² tách khu bếp riêng, đầy đủ giường tủ gỗ, bàn học, điều hòa. Tòa nhà có thang máy, khóa vân tay và chỗ để xe tầng 1 rộng rãi.',
    priceAmount: 3800000,
    priceText: '3.800.000 đ/tháng',
    location: 'Thanh Xuân, Hà Nội',
    images: ['room_studio_30m2.jpg'],
  },
  {
    id: 'seed_rm_shared_2br',
    sellerKey: 'rooms',
    postType: 'NHA_TRO',
    subStatus: 'Tìm ở ghép',
    title: 'Tìm 1 bạn ở ghép căn hộ 2PN đủ nội thất',
    description: 'Căn hộ 60m² thoáng sáng đã có sẵn sofa, tủ lạnh, máy giặt, điều hòa. Cần tìm 1 bạn gọn gàng, lịch sự vào ở ghép chia sẻ tiền phòng hàng tháng.',
    priceAmount: 1500000,
    priceText: '1.500.000 đ/tháng',
    location: 'Bình Thạnh, TP.HCM',
    images: ['room_shared_2br.jpg'],
  },
  {
    id: 'seed_rm_loft_25m2',
    sellerKey: 'rooms',
    postType: 'NHA_TRO',
    subStatus: 'Còn phòng',
    title: 'Phòng trọ khép kín 25m² có gác lửng thoáng mát',
    description: 'Phòng mới xây có gác lửng gỗ sạch sẽ, điều hòa tiết kiệm điện, kệ bếp bồn rửa và ban công nhiều nắng. Giờ giấc tự do, không chung chủ.',
    priceAmount: 2600000,
    priceText: '2.600.000 đ/tháng',
    location: 'Cầu Giấy, Hà Nội',
    images: ['room_loft_25m2.jpg'],
  },
];

async function http(url, method = 'GET', body, token, headers = {}) {
  const response = await fetch(url, {
    method,
    headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), ...headers },
    body,
    redirect: 'error',
    signal: AbortSignal.timeout(45_000),
  });
  const bytes = Buffer.from(await response.arrayBuffer());
  let json;
  if (response.headers.get('content-type')?.includes('application/json')) {
    try {
      json = JSON.parse(bytes.toString('utf8'));
    } catch {
      // Checked via HTTP status below.
    }
  }
  return { status: response.status, json, bytes, type: response.headers.get('content-type') };
}

function expectStatus(res, expected, label) {
  if (res.status !== expected) {
    const detail = res.json?.error?.message ?? res.json?.error?.code ?? res.bytes.toString('utf8').slice(0, 200);
    throw new Error(`${label}: HTTP ${res.status} (expected ${expected}) — ${detail}`);
  }
}

function fsField(value) {
  if (typeof value === 'string') return { stringValue: value };
  if (typeof value === 'number') return { integerValue: String(value) };
  if (typeof value === 'boolean') return { booleanValue: value };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(fsField) } };
  return {
    mapValue: {
      fields: Object.fromEntries(Object.entries(value).map(([k, v]) => [k, fsField(v)])),
    },
  };
}

async function ensureSellerAccount(spec, savedManifest) {
  const existing = savedManifest?.accounts?.find(a => a.email === spec.email);
  const password = existing?.password ?? `Loopi@${randomBytes(6).toString('hex')}9`;

  const signIn = await http(
    `https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${API_KEY}`,
    'POST',
    JSON.stringify({ email: spec.email, password, returnSecureToken: true }),
    undefined,
    { 'Content-Type': 'application/json' }
  );
  if (signIn.status === 200 && signIn.json?.localId && signIn.json?.idToken) {
    return { ...spec, password, uid: signIn.json.localId, token: signIn.json.idToken };
  }

  const signUp = await http(
    `https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${API_KEY}`,
    'POST',
    JSON.stringify({ email: spec.email, password, returnSecureToken: true }),
    undefined,
    { 'Content-Type': 'application/json' }
  );
  expectStatus(signUp, 200, `signUp ${spec.email}`);
  return { ...spec, password, uid: signUp.json.localId, token: signUp.json.idToken };
}

async function ensureSellerProfile(account) {
  const docUrl = `${FIRESTORE}/userProfiles/${account.uid}`;
  const current = await http(docUrl, 'GET', undefined, account.token);
  assert.ok([200, 404].includes(current.status), `Failed reading userProfiles/${account.uid}`);
  if (current.status === 200) {
    return;
  }
  const docName = `projects/${PROJECT}/databases/(default)/documents/userProfiles/${account.uid}`;
  const profileFields = {
    displayName: fsField(account.displayName),
    contactEmail: fsField(account.email),
    phone: fsField(account.phone),
    address: fsField(account.address),
    city: fsField(account.city),
    revision: fsField(1),
  };
  const commit = await http(
    `${FIRESTORE}:commit`,
    'POST',
    JSON.stringify({
      writes: [
        {
          update: { name: docName, fields: profileFields },
          currentDocument: { exists: false },
          updateTransforms: [
            { fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' },
            { fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' },
          ],
        },
      ],
    }),
    account.token,
    { 'Content-Type': 'application/json' }
  );
  expectStatus(commit, 200, `create userProfiles/${account.uid}`);
}

async function uploadPhotoToCloudinary(account, listingId, imageFile) {
  const bytes = await readFile(`${JPEG_DIR}/${imageFile}`);
  const dims = jpegDimensions(bytes);
  assert.ok(dims.width > 0 && dims.width <= 1600 && dims.height <= 1600, `Invalid dimensions for ${imageFile}`);
  assert.ok(bytes.length <= 2 * 1024 * 1024, `Oversized JPEG ${imageFile}`);
  const hash = createHash('sha256').update(bytes).digest('hex');
  const route = `${ORIGIN}/v1/listing-photos/${listingId}/${hash}`;

  const existing = await http(route, 'GET', undefined, account.token);
  let photo;
  if (existing.status === 200) {
    photo = existing.json;
  } else {
    expectStatus(existing, 404, `probe ${listingId}/${imageFile}`);
    const uploaded = await http(route, 'POST', bytes, account.token, { 'Content-Type': 'image/jpeg' });
    assert.ok([200, 201].includes(uploaded.status), `upload ${listingId}/${imageFile} failed: HTTP ${uploaded.status}`);
    photo = uploaded.json;
  }

  const expectedPublicId = `loopi/${PROJECT}/listing-images/${account.uid}/${listingId}/${hash}`;
  assert.equal(photo?.provider, 'cloudinary');
  assert.equal(photo?.cloudName, CLOUD_NAME);
  assert.equal(photo?.publicId, expectedPublicId);
  const cdnUrl = `https://res.cloudinary.com/${CLOUD_NAME}/image/upload/v${photo.version}/${photo.publicId}.jpg`;
  const cdnCheck = await http(cdnUrl, 'GET');
  expectStatus(cdnCheck, 200, `verify Cloudinary HTTPS ${imageFile}`);
  return { photo, cdnUrl, hash };
}

async function publishListing(account, spec, uploadedPhotos) {
  const docName = `projects/${PROJECT}/databases/(default)/documents/listings/${spec.id}`;
  const current = await http(`${FIRESTORE}/listings/${spec.id}`, 'GET', undefined, account.token);
  assert.ok([200, 404].includes(current.status), `inspect listings/${spec.id}`);

  const photos = uploadedPhotos.map(item => item.photo);
  const writes = [];
  for (const item of uploadedPhotos) {
    const assetKey = `${account.uid}~${spec.id}~${item.hash}~${item.photo.version}`;
    const asset = await http(`${FIRESTORE}/photoAssets/${assetKey}`, 'GET', undefined, account.token);
    expectStatus(asset, 200, `read photoAssets/${assetKey}`);
    const state = asset.json.fields.state.stringValue;
    assert.ok(['PENDING', 'ACTIVE'].includes(state), `Unexpected asset state ${state}`);
    if (state === 'PENDING') {
      writes.push({
        update: { name: asset.json.name, fields: { state: fsField('ACTIVE') } },
        updateMask: { fieldPaths: ['state'] },
        currentDocument: { updateTime: asset.json.updateTime },
      });
    }
  }

  const listingValues = {
    sellerUid: account.uid,
    sellerName: account.displayName,
    title: spec.title,
    description: spec.description,
    priceAmount: spec.priceAmount,
    priceText: spec.priceText,
    location: spec.location,
    status: 'ACTIVE',
    postType: spec.postType,
    subStatus: spec.subStatus,
    imagePaths: [],
    photos,
  };
  const fields = Object.fromEntries(Object.entries(listingValues).map(([k, v]) => [k, fsField(v)]));

  if (current.status === 200) {
    const editableKeys = [
      'sellerName', 'title', 'description', 'priceAmount', 'priceText',
      'location', 'status', 'postType', 'subStatus', 'imagePaths', 'photos',
    ];
    const updateFields = Object.fromEntries(editableKeys.map(k => [k, fields[k]]));
    writes.push({
      update: { name: docName, fields: updateFields },
      updateMask: { fieldPaths: editableKeys },
      currentDocument: { updateTime: current.json.updateTime },
      updateTransforms: [{ fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' }],
    });
  } else {
    writes.push({
      update: { name: docName, fields },
      currentDocument: { exists: false },
      updateTransforms: [
        { fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' },
        { fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' },
      ],
    });
  }

  const commit = await http(
    `${FIRESTORE}:commit`,
    'POST',
    JSON.stringify({ writes }),
    account.token,
    { 'Content-Type': 'application/json' }
  );
  expectStatus(commit, 200, `publish listings/${spec.id}`);
}

await mkdir('.freebuff', { recursive: true });
let previousManifest = null;
if (existsSync(MANIFEST_PATH)) {
  previousManifest = JSON.parse(await readFile(MANIFEST_PATH, 'utf8'));
}

const health = await http(`${ORIGIN}/health`);
expectStatus(health, 200, 'Worker /health');
assert.equal(health.json?.status, 'configured');

const sellersByKey = new Map();
const manifestAccounts = [];
for (const spec of SELLER_SPECS) {
  const account = await ensureSellerAccount(spec, previousManifest);
  await ensureSellerProfile(account);
  sellersByKey.set(spec.key, account);
  manifestAccounts.push({
    key: account.key,
    roleLabel: account.roleLabel,
    displayName: account.displayName,
    email: account.email,
    password: account.password,
    uid: account.uid,
    phone: account.phone,
    city: account.city,
  });
  // Persist immediately so credentials are never lost even if interrupted mid-run.
  await writeFile(
    MANIFEST_PATH,
    JSON.stringify({ project: PROJECT, cloudName: CLOUD_NAME, updatedAt: new Date().toISOString(), accounts: manifestAccounts, listings: [] }, null, 2)
  );
  console.log(`READY SELLER: ${account.displayName} (${account.email}) -> uid=${account.uid}`);
}

const seededListings = [];
for (const spec of LISTING_SPECS) {
  const seller = sellersByKey.get(spec.sellerKey);
  assert.ok(seller, `Missing seller for ${spec.sellerKey}`);
  const uploaded = [];
  for (const img of spec.images) {
    uploaded.push(await uploadPhotoToCloudinary(seller, spec.id, img));
  }
  await publishListing(seller, spec, uploaded);
  seededListings.push({
    id: spec.id,
    postType: spec.postType,
    subStatus: spec.subStatus,
    title: spec.title,
    priceText: spec.priceText,
    location: spec.location,
    sellerEmail: seller.email,
    sellerUid: seller.uid,
    cloudinaryUrls: uploaded.map(u => u.cdnUrl),
  });
  console.log(`PUBLISHED: [${spec.postType}] ${spec.id} — "${spec.title}" (${uploaded.length} photo(s))`);
  await new Promise(resolve => setTimeout(resolve, 450));
}

await writeFile(
  MANIFEST_PATH,
  JSON.stringify(
    {
      project: PROJECT,
      cloudName: CLOUD_NAME,
      seededAt: new Date().toISOString(),
      totalListings: seededListings.length,
      accounts: manifestAccounts,
      listings: seededListings,
    },
    null,
    2
  )
);
console.log(`SEED COMPLETE: ${seededListings.length} active listings & ${manifestAccounts.length} seller profiles saved.`);
