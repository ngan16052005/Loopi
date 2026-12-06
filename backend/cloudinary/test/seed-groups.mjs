// Explicit opt-in script to seed 6 public Community Groups, cross-account group memberships,
// group/wall post assignments (including TRAO_DOI item exchange), and realistic Likes + Comments
// onto Firebase production (campusshare-bfa0b).
import assert from 'node:assert/strict';
import dns from 'node:dns';
import { readFile } from 'node:fs/promises';
import firebaseAuth from 'firebase-tools/lib/auth.js';

dns.setDefaultResultOrder('ipv4first');

assert.equal(
  process.env.LOOPI_SEED_GROUPS,
  'campusshare-bfa0b',
  'Set LOOPI_SEED_GROUPS=campusshare-bfa0b explicitly to seed live social groups & interactions.'
);
assert.ok(!process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST);

const PROJECT = 'campusshare-bfa0b';
const DOCS_ROOT = `projects/${PROJECT}/databases/(default)/documents`;
const FIRESTORE = `https://firestore.googleapis.com/v1/${DOCS_ROOT}`;
const MANIFEST_PATH = '.freebuff/seed-accounts-production.json';

const manifest = JSON.parse(await readFile(MANIFEST_PATH, 'utf8'));
const accountByKey = new Map(manifest.accounts.map(a => [a.key, a]));

function acc(key) {
  const found = accountByKey.get(key);
  assert.ok(found?.uid && found?.displayName, `Missing account '${key}' in ${MANIFEST_PATH}`);
  return found;
}

const cliAccount = firebaseAuth.getGlobalDefaultAccount();
assert.ok(cliAccount?.tokens?.refresh_token, 'Firebase CLI must be signed in.');
const cliTokenObj = await firebaseAuth.getAccessToken(
  cliAccount.tokens.refresh_token,
  cliAccount.tokens.scopes
);
const TOKEN = cliTokenObj?.access_token;
assert.ok(TOKEN, 'Could not obtain Firebase CLI access token.');

async function commitWrites(writes, label) {
  const res = await fetch(`${FIRESTORE}:commit`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${TOKEN}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ writes }),
    redirect: 'error',
    signal: AbortSignal.timeout(45_000),
  });
  const text = await res.text();
  assert.equal(res.status, 200, `${label} failed (${res.status}): ${text}`);
}

function fsVal(v) {
  if (typeof v === 'string') return { stringValue: v };
  if (typeof v === 'number') return { integerValue: String(v) };
  if (typeof v === 'boolean') return { booleanValue: v };
  if (v instanceof Date) return { timestampValue: v.toISOString() };
  throw new Error(`Unsupported value: ${v}`);
}

function fsFields(obj) {
  return Object.fromEntries(Object.entries(obj).map(([k, v]) => [k, fsVal(v)]));
}

const GROUPS = [
  {
    id: 'grp_giadinh_noithat',
    name: 'Chợ Đồ Cũ Gia Đình & Nội Thất',
    description: 'Cộng đồng thanh lý, nhượng lại bàn ghế, tủ kệ, xe đạp và đồ gia dụng còn tốt cho mọi gia đình trên toàn quốc.',
    topicTag: 'Đồ cũ & Thanh lý',
    locationScope: 'Toàn Quốc',
    creatorKey: 'secondhand',
    memberKeys: ['secondhand', 'giveaway', 'rooms', 'buyer_demo', 'lostfound'],
  },
  {
    id: 'grp_congnghe_mayanh',
    name: 'Hội Giao Lưu Máy Ảnh & Đồ Công Nghệ',
    description: 'Nơi chia sẻ kinh nghiệm, mua bán và trao đổi máy ảnh, ống kính, máy chơi game, điện thoại và phụ kiện công nghệ uy tín.',
    topicTag: 'Giao lưu đổi đồ',
    locationScope: 'Toàn Quốc',
    creatorKey: 'secondhand',
    memberKeys: ['secondhand', 'buyer_demo', 'lostfound', 'giveaway'],
  },
  {
    id: 'grp_tram_trao_doi',
    name: 'Trạm Trao Đổi Đồ Cũ (Đổi Đồ Không Dùng)',
    description: 'Bạn có món đồ ít dùng? Đăng lên để giao lưu đổi ngang lấy món đồ bạn đang cần — tiết kiệm, vui vẻ và gắn kết!',
    topicTag: 'Giao lưu đổi đồ',
    locationScope: 'Toàn Quốc',
    creatorKey: 'buyer_demo',
    memberKeys: ['buyer_demo', 'secondhand', 'giveaway', 'lostfound'],
  },
  {
    id: 'grp_tang_do_0d',
    name: 'Cộng Đồng Tặng Đồ Miễn Phí 0đ',
    description: 'Chia sẻ quần áo, sách truyện, đồ bếp, đồ dùng gia đình miễn phí 0đ gửi tặng người thật sự cần.',
    topicTag: 'Tặng đồ 0đ',
    locationScope: 'Toàn Quốc',
    creatorKey: 'giveaway',
    memberKeys: ['giveaway', 'rooms', 'buyer_demo', 'secondhand'],
  },
  {
    id: 'grp_thatlac_thucung',
    name: 'Hội Tìm Đồ Thất Lạc & Thú Cưng Toàn Quốc',
    description: 'Hỗ trợ đăng tin tìm giấy tờ, ví tiền, chìa khóa, thú cưng đi lạc và kết nối trả lại của rơi cho người mất.',
    topicTag: 'Đồ thất lạc',
    locationScope: 'Toàn Quốc',
    creatorKey: 'lostfound',
    memberKeys: ['lostfound', 'secondhand', 'giveaway', 'rooms', 'buyer_demo'],
  },
  {
    id: 'grp_nhatro_chinhchu',
    name: 'Nhà Thuê & Phòng Trọ Chính Chủ',
    description: 'Kết nối trực tiếp người cho thuê căn hộ mini, nhà nguyên căn, phòng khép kín và tìm bạn ở ghép văn minh.',
    topicTag: 'Phòng trọ & Nhà ở',
    locationScope: 'Toàn Quốc',
    creatorKey: 'rooms',
    memberKeys: ['rooms', 'buyer_demo', 'giveaway'],
  },
];

// 1. Write /groups/{id} + /groups/{id}/members/{uid}
const groupWrites = [];
const baseGroupTime = Date.now() - 3 * 24 * 3600 * 1000;
GROUPS.forEach((g, idx) => {
  const creator = acc(g.creatorKey);
  const createdAt = new Date(baseGroupTime + idx * 3600 * 1000);
  groupWrites.push({
    update: {
      name: `${DOCS_ROOT}/groups/${g.id}`,
      fields: fsFields({
        name: g.name,
        description: g.description,
        topicTag: g.topicTag,
        locationScope: g.locationScope,
        creatorUid: creator.uid,
        creatorName: creator.displayName,
        memberCount: g.memberKeys.length,
        status: 'ACTIVE',
        createdAt,
        updatedAt: createdAt,
      }),
    },
  });

  g.memberKeys.forEach((mKey, mIdx) => {
    const m = acc(mKey);
    groupWrites.push({
      update: {
        name: `${DOCS_ROOT}/groups/${g.id}/members/${m.uid}`,
        fields: fsFields({
          uid: m.uid,
          displayName: m.displayName,
          role: mKey === g.creatorKey ? 'ADMIN' : 'MEMBER',
          joinedAt: new Date(createdAt.getTime() + mIdx * 60_000),
        }),
      },
    });
  });
});

await commitWrites(groupWrites, 'Seed 6 community groups & memberships');
console.log(`Seeded ${GROUPS.length} community groups and ${groupWrites.length - GROUPS.length} member records.`);

const groupNameById = new Map(GROUPS.map(g => [g.id, g.name]));

// 2. Configure the 15 Cloud listings:
//    - 10 in Community Groups, 5 on Public Personal Walls (groupId = "")
//    - seed_sh_realme_7 upgraded to TRAO_DOI (Item Exchange) with its existing Cloudinary photo
//    - General-public wording (removing student-only phrasing)
//    - Seeded Likes & Public Comments with exact likeCount & commentCount
const LISTING_SOCIAL_PLAN = [
  {
    id: 'seed_rm_loft_25m2',
    groupId: '', // Personal Wall (Cô Hồng)
    likerKeys: ['buyer_demo', 'secondhand', 'giveaway'],
    comments: [
      { key: 'buyer_demo', text: 'Phòng có ban công thoáng quá cô ơi, cuối tuần cháu ghé xem phòng được không ạ?' },
      { key: 'rooms', text: 'Được nhé Hoàng, trước khi qua nhắn cô trước 30 phút để cô mở cửa nhé!' },
    ],
  },
  {
    id: 'seed_rm_shared_2br',
    groupId: 'grp_nhatro_chinhchu',
    likerKeys: ['buyer_demo', 'giveaway'],
    comments: [
      { key: 'giveaway', text: 'Căn hộ ở khu Bình Thạnh di chuyển qua Quận 1 rất tiện, chúc sớm tìm được bạn cùng nhà nhé.' },
    ],
  },
  {
    id: 'seed_rm_studio_30m2',
    groupId: 'grp_nhatro_chinhchu',
    likerKeys: ['secondhand', 'buyer_demo', 'lostfound'],
    comments: [
      { key: 'secondhand', text: 'Phòng tách bếp riêng sạch sẽ quá, giá điện nước tính giá dân đúng không cô?' },
      { key: 'rooms', text: 'Đúng rồi cháu, điện nước tính theo công tơ nhà nước nhé.' },
    ],
  },
  {
    id: 'seed_lf_wallet_caugiay',
    groupId: '', // Personal Wall (Anh Khoa)
    patch: {
      description: 'Mình làm rơi chiếc ví da nam gấp đôi màu đen đoạn Xuân Thủy – Cầu Giấy, bên trong có căn cước công dân và giấy tờ xe. Xin cảm ơn và hậu tạ người nhặt được!',
    },
    likerKeys: ['secondhand', 'giveaway', 'rooms', 'buyer_demo'],
    comments: [
      { key: 'secondhand', text: 'Chấm đẩy bài giúp bạn sớm tìm lại được giấy tờ quan trọng!' },
    ],
  },
  {
    id: 'seed_lf_smartkey_honda',
    groupId: 'grp_thatlac_thucung',
    likerKeys: ['giveaway', 'buyer_demo'],
    comments: [
      { key: 'giveaway', text: 'Cảm ơn người tốt việc tốt, mình xin phép chia sẻ vào nhóm khu Tân Bình giúp bạn.' },
    ],
  },
  {
    id: 'seed_lf_cat_british',
    groupId: 'grp_thatlac_thucung',
    likerKeys: ['giveaway', 'rooms', 'buyer_demo', 'secondhand'],
    comments: [
      { key: 'buyer_demo', text: 'Chiều qua mình đi ngang công viên Linh Đàm thấy một bé mèo xám khá giống, bạn thử ra hỏi bảo vệ khu HH xem sao!' },
      { key: 'lostfound', text: 'Cảm ơn bạn nhiều lắm, gia đình mình đang chạy ra khu đó hỏi ngay đây ạ!' },
    ],
  },
  {
    id: 'seed_td_books_box',
    groupId: '', // Personal Wall (Chị Lan)
    likerKeys: ['buyer_demo', 'secondhand', 'lostfound'],
    comments: [
      { key: 'buyer_demo', text: 'Chị Lan còn cuốn tiểu thuyết văn học nào không cho em xin 2 cuốn đọc cuối tuần với ạ!' },
    ],
  },
  {
    id: 'seed_td_rice_cooker',
    groupId: 'grp_tang_do_0d',
    patch: {
      title: 'Tặng nồi cơm điện mini 1.2L & ấm siêu tốc còn dùng tốt',
      description: 'Gia đình mình đổi bếp mới nên tặng lại nồi cơm điện mini 1.2L và ấm đun siêu tốc vẫn hoạt động tốt cho anh chị em hoặc bạn nào đang cần.',
    },
    likerKeys: ['rooms', 'buyer_demo', 'lostfound'],
    comments: [
      { key: 'rooms', text: 'Đồ bếp còn mới sạch quá, cảm ơn tấm lòng chia sẻ của chị Lan nhé!' },
    ],
  },
  {
    id: 'seed_sh_nikon_d7200',
    groupId: 'grp_congnghe_mayanh',
    likerKeys: ['buyer_demo', 'lostfound', 'giveaway'],
    comments: [
      { key: 'buyer_demo', text: 'Máy chụp khoảng bao nhiêu nghìn shot rồi anh Tuấn ơi? Có nhận giao lưu ống kính fix 50mm không ạ?' },
      { key: 'secondhand', text: 'Máy mới khoảng 14k shot thôi Hoàng ơi, hộp chống ẩm giữ kỹ không mốc rễ gì cả nhé!' },
    ],
  },
  {
    id: 'seed_sh_ps4_slim',
    groupId: 'grp_congnghe_mayanh',
    likerKeys: ['buyer_demo', 'lostfound'],
    comments: [],
  },
  {
    id: 'seed_sh_sneaker_41',
    groupId: '', // Personal Wall (Anh Tuấn)
    patch: {
      description: 'Giày thể thao bóng rổ cổ cao giữ kỹ, đế cao su còn rất mới 95%, đi êm chân, phối đồ dạo phố hay chơi thể thao đều đẹp.',
    },
    likerKeys: ['buyer_demo'],
    comments: [],
  },
  {
    id: 'seed_sh_realme_7',
    groupId: 'grp_tram_trao_doi',
    patch: {
      postType: 'TRAO_DOI',
      subStatus: '',
      title: 'Giao lưu điện thoại Realme 7 (6GB/64GB) pin 5000mAh',
      description: 'Máy phụ ít dùng, pin 5000mAh rất bền, màn hình 90Hz mượt mà kèm sạc nhanh 30W. Muốn giao lưu đổi ngang máy đọc sách Kindle hoặc tai nghe chống ồn.',
      priceAmount: 0,
      priceText: 'Đổi máy đọc sách Kindle / tai nghe',
    },
    deleteFields: ['statusTag'],
    likerKeys: ['buyer_demo', 'giveaway', 'lostfound'],
    comments: [
      { key: 'buyer_demo', text: 'Mình có Kindle Paperwhite Gen 10 bản 8GB ngoại hình 97%, giao lưu ngang ở Hà Nội không bạn?' },
      { key: 'secondhand', text: 'Hợp lý quá bạn ơi, nhắn tin trực tiếp hẹn cà phê test máy nhé!' },
    ],
  },
  {
    id: 'seed_sh_desk_lamp',
    groupId: 'grp_giadinh_noithat',
    patch: {
      title: 'Bàn làm việc gỗ sồi 1m2 kèm đèn đọc sách',
    },
    likerKeys: ['rooms', 'giveaway'],
    comments: [],
  },
  {
    id: 'seed_sh_giant_bike',
    groupId: 'grp_giadinh_noithat',
    patch: {
      title: 'Xe đạp thể thao Giant khung nhôm dạo phố',
      description: 'Xe đạp thể thao khung hợp kim nhôm nhẹ, bộ đề 7 tốc độ chuyển mượt, phanh đĩa an toàn, phù hợp đạp thể dục hằng ngày và đi làm gần.',
    },
    likerKeys: ['buyer_demo'],
    comments: [],
  },
  {
    id: 'seed_sh_jacket_kaki',
    groupId: '', // Personal Wall (Anh Tuấn)
    likerKeys: ['giveaway'],
    comments: [],
  },
];

const socialWrites = [];
const now = Date.now();

LISTING_SOCIAL_PLAN.forEach((plan, pIdx) => {
  const groupName = plan.groupId ? (groupNameById.get(plan.groupId) ?? '') : '';
  const mergedFields = {
    groupId: plan.groupId,
    groupName,
    likeCount: plan.likerKeys.length,
    commentCount: plan.comments.length,
    ...(plan.patch ?? {}),
  };

  socialWrites.push({
    update: {
      name: `${DOCS_ROOT}/listings/${plan.id}`,
      fields: fsFields(mergedFields),
    },
    updateMask: {
      fieldPaths: [...Object.keys(mergedFields), ...(plan.deleteFields ?? [])],
    },
    currentDocument: { exists: true },
  });

  plan.likerKeys.forEach((lKey, lIdx) => {
    const liker = acc(lKey);
    socialWrites.push({
      update: {
        name: `${DOCS_ROOT}/listings/${plan.id}/likes/${liker.uid}`,
        fields: fsFields({
          uid: liker.uid,
          createdAt: new Date(now - (40 - pIdx) * 60_000 + lIdx * 10_000),
        }),
      },
    });
  });

  plan.comments.forEach((c, cIdx) => {
    const author = acc(c.key);
    const commentId = `seed_cmt_${plan.id}_${cIdx + 1}`;
    socialWrites.push({
      update: {
        name: `${DOCS_ROOT}/listings/${plan.id}/comments/${commentId}`,
        fields: fsFields({
          authorUid: author.uid,
          authorName: author.displayName,
          text: c.text,
          createdAt: new Date(now - (35 - pIdx) * 60_000 + cIdx * 45_000),
        }),
      },
    });
  });
});

await commitWrites(socialWrites, 'Seed listing group links, TRAO_DOI swap post, likes, and comments');
console.log(`Updated ${LISTING_SOCIAL_PLAN.length} listings with group/wall tags, likes, and public comments.`);
