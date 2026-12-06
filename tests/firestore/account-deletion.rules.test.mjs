import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { Timestamp, collection, deleteDoc, doc, getDoc, getDocs, query, serverTimestamp,
  setDoc, setLogLevel, updateDoc, where, writeBatch } from 'firebase/firestore';

// These destructive fixtures must never reach a configured Firebase project.
const PROJECT_ID = 'demo-loopi-rules';
const endpoint = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(process.env.FIRESTORE_EMULATOR_HOST ?? '');
assert.ok(endpoint && Number(endpoint[2]) > 0 && Number(endpoint[2]) <= 65535,
  'FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port.');
const rulesFile = process.env.LOOPI_ACCOUNT_DELETION_RULES_FILE ?? process.env.LOOPI_LISTING_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(rulesFile),
  'Only reviewed staging or production Rules may be tested.');
const rules = await readFile(new URL('../../' + rulesFile, import.meta.url), 'utf8');
const PHOTO_PROJECT = rulesFile === 'firestore.production.rules' ? 'campusshare-bfa0b' : 'loopi-staging';
const FOREIGN_PROJECT = PHOTO_PROJECT === 'loopi-staging' ? 'campusshare-bfa0b' : 'loopi-staging';
const BUYER = 'buyer_123', SELLER = 'seller_456', OTHER = 'other_789';
const LISTING = 'listing_001', ROOM = LISTING + '_' + BUYER;
const HASH = 'a'.repeat(64), ATTEMPT = 'b'.repeat(32), RECEIPT = 'c'.repeat(64);
const PUBLIC_ID = `loopi/${PHOTO_PROJECT}/listing-images/${SELLER}/${LISTING}/${HASH}`;
const ASSET = `${SELLER}~${LISTING}~${HASH}~1`, LEASE = `${SELLER}~${ATTEMPT}`;
const seededAt = Timestamp.fromMillis(Date.UTC(2026, 0, 1));
let environment, buyer, seller, other, anonymous, staleSeller;

function freshContext(uid, claims = {}) {
  return environment.authenticatedContext(uid, { auth_time: Math.floor(Date.now() / 1000), ...claims }).firestore();
}
function marker(overrides = {}) {
  return { status: 'DELETING', startedAt: serverTimestamp(), schemaVersion: 1, ...overrides };
}
function listing(overrides = {}) {
  return { sellerUid: SELLER, sellerName: 'Người bán', title: 'Máy ảnh cũ', description: 'Hoạt động tốt',
    priceAmount: 1500000, priceText: '1.500.000 đ', location: 'Hà Nội', status: 'ACTIVE',
    postType: 'DO_CU', createdAt: seededAt, updatedAt: seededAt, ...overrides };
}
function profile(overrides = {}) {
  return { displayName: 'Người bán', contactEmail: 'seller@example.test', phone: '0901234567',
    address: 'Quận 3', city: 'TP.HCM', revision: 1, createdAt: seededAt, updatedAt: seededAt, ...overrides };
}
function asset(overrides = {}) {
  return { ownerUid: SELLER, listingId: LISTING, hash: HASH, publicId: PUBLIC_ID, version: 1,
    assetId: 'provider_asset_1', state: 'PENDING', createdAt: seededAt, ...overrides };
}
function lease(overrides = {}) {
  return { ownerUid: SELLER, listingId: LISTING, hash: HASH, publicId: PUBLIC_ID,
    createdAt: serverTimestamp(), expiresAt: Timestamp.fromMillis(Date.now() + 60000),
    attemptId: ATTEMPT, state: 'PENDING', receipt: '', ...overrides };
}
function room(overrides = {}) {
  return { buyerUid: BUYER, buyerName: 'Người mua', sellerUid: SELLER, sellerName: 'Người bán',
    participants: [BUYER, SELLER], listingId: LISTING, listingTitle: 'Máy ảnh cũ',
    listingPrice: '1.500.000 đ', listingPhotoUrl: '', postType: 'DO_CU',
    lastMessage: 'Đang trao đổi', lastSenderUid: BUYER, lastMessageId: 'buyer_message',
    createdAt: seededAt, updatedAt: seededAt, ...overrides };
}
function newRoom(overrides = {}) {
  return room({ lastMessage: '', lastSenderUid: '', lastMessageId: '',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...overrides });
}
function scrub(uid, overrides = {}) {
  return { participants: [uid === BUYER ? SELLER : BUYER],
    [uid === BUYER ? 'buyerName' : 'sellerName']: 'Tài khoản đã xóa',
    [uid === BUYER ? 'buyerDeleted' : 'sellerDeleted']: true,
    lastMessage: '', lastSenderUid: '', lastMessageId: '', updatedAt: serverTimestamp(),
    ...(uid === SELLER ? { listingTitle: 'Tin đăng đã xóa', listingPrice: '', listingPhotoUrl: '' } : {}),
    ...overrides };
}
function send(database, uid, id = 'new_message') {
  const batch = writeBatch(database), text = 'Tin nhắn mới';
  batch.set(doc(database, 'chatRooms', ROOM, 'messages', id), { senderUid: uid,
    senderName: uid === BUYER ? 'Người mua' : 'Người bán', text, sentAt: serverTimestamp() });
  batch.update(doc(database, 'chatRooms', ROOM), { lastMessage: text, lastSenderUid: uid,
    lastMessageId: id, updatedAt: serverTimestamp() });
  return batch;
}
async function seed(entries) {
  await environment.withSecurityRulesDisabled(async context => {
    const database = context.firestore(), batch = writeBatch(database);
    for (const [path, data] of entries) batch.set(doc(database, path), data);
    await batch.commit();
  });
}
async function begin(database = seller, uid = SELLER) {
  await assertSucceeds(setDoc(doc(database, 'accountDeletions', uid), marker()));
}
async function seedRoom() {
  await seed([
    [`chatRooms/${ROOM}`, room()],
    [`chatRooms/${ROOM}/messages/buyer_message`, { senderUid: BUYER, senderName: 'Người mua', text: 'Bên mua', sentAt: seededAt }],
    [`chatRooms/${ROOM}/messages/seller_message`, { senderUid: SELLER, senderName: 'Người bán', text: 'Bên bán', sentAt: seededAt }],
  ]);
}

describe('Loopi bounded account deletion Rules — ' + rulesFile, { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({ projectId: PROJECT_ID, firestore: {
      host: endpoint[1] === '[::1]' ? '::1' : endpoint[1], port: Number(endpoint[2]), rules } });
  });
  beforeEach(async () => {
    await environment.clearFirestore();
    buyer = freshContext(BUYER); seller = freshContext(SELLER); other = freshContext(OTHER);
    anonymous = environment.unauthenticatedContext().firestore();
    staleSeller = freshContext(SELLER, { auth_time: Math.floor(Date.now() / 1000) - 3600 });
  });
  after(async () => { if (environment) await environment.cleanup(); });

  test('only an owner gets their marker, including an absent marker; list is denied', async () => {
    assert.equal((await assertSucceeds(getDoc(doc(seller, 'accountDeletions', SELLER)))).exists(), false);
    for (const database of [buyer, other, anonymous])
      await assertFails(getDoc(doc(database, 'accountDeletions', SELLER)));
    await begin();
    await assertSucceeds(getDoc(doc(seller, 'accountDeletions', SELLER)));
    await assertFails(getDocs(collection(seller, 'accountDeletions')));
  });
  test('a recent owner creates exactly one immutable versioned deletion marker', async () => {
    await begin();
    await assertFails(setDoc(doc(seller, 'accountDeletions', SELLER), marker()));
    await assertFails(updateDoc(doc(seller, 'accountDeletions', SELLER), { status: 'DONE' }));
    await assertFails(deleteDoc(doc(seller, 'accountDeletions', SELLER)));
  });
  test('stale missing invalid or future authentication cannot begin deletion', async () => {
    const seconds = Math.floor(Date.now() / 1000);
    for (const auth_time of [null, '1', 0, -1, seconds - 301, seconds + 3600]) {
      const database = freshContext(SELLER, { auth_time });
      await assertFails(setDoc(doc(database, 'accountDeletions', SELLER), marker()));
    }
    await assertFails(setDoc(doc(staleSeller, 'accountDeletions', SELLER), marker()));
    for (const database of [buyer, anonymous])
      await assertFails(setDoc(doc(database, 'accountDeletions', SELLER), marker()));
  });
  test('marker schema timestamps and status cannot be forged', async () => {
    for (const overrides of [{ status: 'DONE' }, { startedAt: seededAt }, { schemaVersion: 2 },
      { schemaVersion: '1' }, { schemaVersion: 1.5 }, { admin: true }])
      await assertFails(setDoc(doc(seller, 'accountDeletions', SELLER), marker(overrides)));
    for (const key of ['status', 'startedAt', 'schemaVersion']) {
      const value = marker(); delete value[key];
      await assertFails(setDoc(doc(seller, 'accountDeletions', SELLER), value));
    }
  });
  test('checkpoints require committed own marker and recent authentication even for GET', async () => {
    const value = { payload: '{}', receipt: RECEIPT };
    await assertFails(getDoc(doc(seller, 'accountDeletionJobs', SELLER)));
    await assertFails(setDoc(doc(seller, 'accountDeletionJobs', SELLER), value));
    await begin();
    assert.equal((await assertSucceeds(getDoc(doc(seller, 'accountDeletionJobs', SELLER)))).exists(), false);
    await assertSucceeds(setDoc(doc(seller, 'accountDeletionJobs', SELLER), value));
    await assertSucceeds(updateDoc(doc(seller, 'accountDeletionJobs', SELLER), { payload: '{"phase":"photos"}' }));
    for (const database of [staleSeller, other, anonymous]) {
      await assertFails(getDoc(doc(database, 'accountDeletionJobs', SELLER)));
      await assertFails(setDoc(doc(database, 'accountDeletionJobs', SELLER), value));
    }
    await assertFails(getDocs(collection(seller, 'accountDeletionJobs')));
    await assertFails(deleteDoc(doc(seller, 'accountDeletionJobs', SELLER)));
  });
  test('checkpoint exact bounded opaque payload and lowercase receipt schema is enforced', async () => {
    await begin();
    for (const value of [{ payload: '{}', receipt: 'x' }, { payload: '{}', receipt: 'A'.repeat(64) },
      { payload: {}, receipt: RECEIPT }, { payload: 'x'.repeat(12001), receipt: RECEIPT },
      { payload: '{}', receipt: RECEIPT, phase: 'DONE' }, { payload: '{}' }, { receipt: RECEIPT }])
      await assertFails(setDoc(doc(seller, 'accountDeletionJobs', SELLER), value));
    await assertSucceeds(setDoc(doc(seller, 'accountDeletionJobs', SELLER), { payload: 'x'.repeat(12000), receipt: RECEIPT }));
  });
  test('marker freezes profile and listing normal writes but leaves public ACTIVE queries usable', async () => {
    await seed([[`listings/${LISTING}`, listing()], [`userProfiles/${SELLER}`, profile()]]);
    await begin();
    await assertFails(updateDoc(doc(seller, 'listings', LISTING), { title: 'Đổi tiêu đề', updatedAt: serverTimestamp() }));
    await assertFails(setDoc(doc(seller, 'listings', 'new_listing'), listing({ createdAt: serverTimestamp(), updatedAt: serverTimestamp() })));
    await assertFails(updateDoc(doc(seller, 'userProfiles', SELLER), { displayName: 'Tên mới', revision: 2, updatedAt: serverTimestamp() }));
    const result = await assertSucceeds(getDocs(query(collection(anonymous, 'listings'), where('status', '==', 'ACTIVE'))));
    assert.equal(result.size, 1);
    await assertSucceeds(getDoc(doc(seller, 'userProfiles', SELLER)));
  });
  test('a removed profile cannot be recreated while its deletion marker persists', async () => {
    await begin();
    await assertFails(setDoc(doc(seller, 'userProfiles', SELLER), profile({ createdAt: serverTimestamp(), updatedAt: serverTimestamp() })));
  });
  test('marker and personal-data creation in one atomic batch cannot bypass a freeze', async () => {
    await seed([[`listings/${LISTING}`, listing()]]);
    const writes = [
      batch => batch.set(doc(seller, 'listings', 'new_listing'), listing({ createdAt: serverTimestamp(), updatedAt: serverTimestamp() })),
      batch => batch.set(doc(seller, 'userProfiles', SELLER), profile({ createdAt: serverTimestamp(), updatedAt: serverTimestamp() })),
      batch => batch.set(doc(seller, 'photoAssets', ASSET), asset({ createdAt: serverTimestamp() })),
      batch => batch.set(doc(seller, 'photoUploadLeases', LEASE), lease()),
    ];
    for (const write of writes) {
      const batch = writeBatch(seller);
      batch.set(doc(seller, 'accountDeletions', SELLER), marker()); write(batch);
      await assertFails(batch.commit());
    }
    const batch = writeBatch(buyer);
    batch.set(doc(buyer, 'accountDeletions', BUYER), marker());
    batch.set(doc(buyer, 'chatRooms', ROOM), newRoom());
    await assertFails(batch.commit());
  });
  test('own malformed listing and profile can be removed only with the required deletion authorization', async () => {
    await seed([[`listings/${LISTING}`, { sellerUid: SELLER, malformed: true }], [`userProfiles/${SELLER}`, { broken: true }]]);
    await assertFails(deleteDoc(doc(seller, 'userProfiles', SELLER)));
    await begin();
    for (const database of [staleSeller, other, anonymous]) {
      await assertFails(deleteDoc(doc(database, 'listings', LISTING)));
      await assertFails(deleteDoc(doc(database, 'userProfiles', SELLER)));
    }
    await assertSucceeds(deleteDoc(doc(seller, 'listings', LISTING)));
    await assertSucceeds(deleteDoc(doc(seller, 'userProfiles', SELLER)));
  });
  test('owner listing deletion outside account deletion retains its existing permission', async () => {
    await seed([[`listings/${LISTING}`, { sellerUid: SELLER }]]);
    await assertSucceeds(deleteDoc(doc(staleSeller, 'listings', LISTING)));
  });
  test('a marker freezes new photo registry rows and pending activation', async () => {
    const photo = { provider: 'cloudinary', cloudName: 'py4nfxxx', publicId: PUBLIC_ID, version: 1 };
    await seed([[`photoAssets/${ASSET}`, asset()], [`listings/${LISTING}`, listing({ photos: [photo] })]]);
    await begin();
    await assertFails(setDoc(doc(seller, 'photoAssets', ASSET + '2'), asset({ version: 12, createdAt: serverTimestamp() })));
    await assertFails(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'ACTIVE' }));
  });
  test('pending photos of any age and active orphans drain through retirement and deletion', async () => {
    for (const state of ['PENDING', 'ACTIVE']) {
      await seed([[`photoAssets/${ASSET}`, asset({ state, createdAt: Timestamp.now() })]]);
      if (state === 'PENDING') await begin();
      await assertFails(deleteDoc(doc(seller, 'photoAssets', ASSET)));
      await assertSucceeds(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'RETIRED' }));
      await assertFails(deleteDoc(doc(seller, 'photoAssets', ASSET)));
      await assertSucceeds(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'DELETED' }));
      await assertSucceeds(deleteDoc(doc(seller, 'photoAssets', ASSET)));
    }
  });
  test('a young pending photo still cannot retire outside account deletion', async () => {
    await seed([[`photoAssets/${ASSET}`, asset({ createdAt: Timestamp.now() })]]);
    await assertFails(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'RETIRED' }));
  });
  test('cleanup cannot retire or purge a photo still referenced by an owned listing', async () => {
    const photo = { provider: 'cloudinary', cloudName: 'py4nfxxx', publicId: PUBLIC_ID, version: 1 };
    await seed([[`listings/${LISTING}`, listing({ photos: [photo] })], [`photoAssets/${ASSET}`, asset({ state: 'ACTIVE' })]]);
    await begin();
    await assertFails(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'RETIRED' }));
    await seed([[`photoAssets/${ASSET}`, asset({ state: 'DELETED' })]]);
    await assertFails(deleteDoc(doc(seller, 'photoAssets', ASSET)));
  });
  test('own listing deletion and photo retirement may be atomic during account cleanup', async () => {
    const photo = { provider: 'cloudinary', cloudName: 'py4nfxxx', publicId: PUBLIC_ID, version: 1 };
    await seed([[`listings/${LISTING}`, listing({ photos: [photo] })], [`photoAssets/${ASSET}`, asset({ state: 'ACTIVE' })]]);
    await begin();
    const batch = writeBatch(seller);
    batch.delete(doc(seller, 'listings', LISTING));
    batch.update(doc(seller, 'photoAssets', ASSET), { state: 'RETIRED' });
    await assertSucceeds(batch.commit());
  });
  test('deletion registry cleanup requires fresh own authentication and preserves the immutable asset tuple', async () => {
    await seed([[`photoAssets/${ASSET}`, asset({ state: 'RETIRED' })]]);
    await begin();
    for (const database of [staleSeller, other, anonymous])
      await assertFails(updateDoc(doc(database, 'photoAssets', ASSET), { state: 'DELETED' }));
    for (const overrides of [{ ownerUid: OTHER }, { publicId: 'forged' }, { assetId: 'forged' }, { version: 2 }, { createdAt: serverTimestamp() }])
      await assertFails(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'DELETED', ...overrides }));
    await assertSucceeds(updateDoc(doc(seller, 'photoAssets', ASSET), { state: 'DELETED' }));
    for (const database of [staleSeller, other, anonymous])
      await assertFails(deleteDoc(doc(database, 'photoAssets', ASSET)));
    await assertSucceeds(deleteDoc(doc(seller, 'photoAssets', ASSET)));
  });
  test('DELETED registry rows remain undeletable without an account tombstone', async () => {
    await seed([[`photoAssets/${ASSET}`, asset({ state: 'DELETED' })]]);
    await assertFails(deleteDoc(doc(seller, 'photoAssets', ASSET)));
  });
  test('only exact pre-deletion upload reservations with bounded expiry can be created', async () => {
    await assertSucceeds(setDoc(doc(seller, 'photoUploadLeases', LEASE), lease()));
    await begin();
    await assertFails(setDoc(doc(seller, 'photoUploadLeases', SELLER + '~' + 'd'.repeat(32)), lease({ attemptId: 'd'.repeat(32) })));
  });
  test('upload lease schema rejects foreign namespace identities metadata and invalid time bounds', async () => {
    for (const overrides of [{ ownerUid: OTHER }, { listingId: '../bad' }, { hash: 'A'.repeat(64) },
      { attemptId: 'B'.repeat(32) }, { publicId: PUBLIC_ID.replace(PHOTO_PROJECT, FOREIGN_PROJECT) },
      { createdAt: seededAt }, { expiresAt: seededAt }, { expiresAt: Timestamp.fromMillis(Date.now() + 120000) },
      { expiresAt: 'later' }, { state: 'RESOLVED', receipt: RECEIPT }, { receipt: RECEIPT }, { extra: true }])
      await assertFails(setDoc(doc(seller, 'photoUploadLeases', LEASE), lease(overrides)));
    for (const key of ['ownerUid', 'listingId', 'hash', 'publicId', 'createdAt', 'expiresAt', 'attemptId', 'state', 'receipt']) {
      const value = lease(); delete value[key];
      await assertFails(setDoc(doc(seller, 'photoUploadLeases', LEASE), value));
    }
    await assertFails(setDoc(doc(seller, 'photoUploadLeases', SELLER + '~' + 'd'.repeat(32)), lease()));
    for (const database of [other, anonymous])
      await assertFails(setDoc(doc(database, 'photoUploadLeases', LEASE), lease()));
  });
  test('upload lease get and query stay owner-scoped including absent own attempts', async () => {
    assert.equal((await assertSucceeds(getDoc(doc(seller, 'photoUploadLeases', LEASE)))).exists(), false);
    await assertSucceeds(setDoc(doc(seller, 'photoUploadLeases', LEASE), lease()));
    await assertSucceeds(getDoc(doc(seller, 'photoUploadLeases', LEASE)));
    assert.equal((await assertSucceeds(getDocs(query(collection(seller, 'photoUploadLeases'), where('ownerUid', '==', SELLER))))).size, 1);
    await assertFails(getDocs(collection(seller, 'photoUploadLeases')));
    for (const database of [other, anonymous]) {
      await assertFails(getDoc(doc(database, 'photoUploadLeases', LEASE)));
      await assertFails(getDoc(doc(database, 'photoUploadLeases', SELLER + '~' + 'd'.repeat(32))));
      await assertFails(getDocs(query(collection(database, 'photoUploadLeases'), where('ownerUid', '==', SELLER))));
    }
  });
  test('expired pre-freeze upload can resolve only its state and a fixed receipt after deletion starts', async () => {
    await seed([[`photoUploadLeases/${LEASE}`, lease({ createdAt: seededAt, expiresAt: seededAt })]]);
    await begin();
    for (const overrides of [{ receipt: 'x' }, { receipt: 'A'.repeat(64) }, { ownerUid: OTHER },
      { listingId: 'forged' }, { hash: 'd'.repeat(64) }, { publicId: 'forged' },
      { attemptId: 'd'.repeat(32) }, { expiresAt: Timestamp.now() }, { createdAt: Timestamp.now() }])
      await assertFails(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { state: 'RESOLVED', receipt: RECEIPT, ...overrides }));
    for (const database of [other, anonymous])
      await assertFails(updateDoc(doc(database, 'photoUploadLeases', LEASE), { state: 'RESOLVED', receipt: RECEIPT }));
    await assertSucceeds(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { state: 'RESOLVED', receipt: RECEIPT }));
    await assertSucceeds(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { state: 'RESOLVED', receipt: RECEIPT }));
    await assertFails(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { receipt: 'd'.repeat(64) }));
    await assertFails(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { state: 'PENDING', receipt: '' }));
    await assertFails(deleteDoc(doc(seller, 'photoUploadLeases', LEASE)));
  });
  test('pending leases cannot be renewed or have receipt-only mutations', async () => {
    await assertSucceeds(setDoc(doc(seller, 'photoUploadLeases', LEASE), lease()));
    await assertFails(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { expiresAt: Timestamp.fromMillis(Date.now() + 80000) }));
    await assertFails(updateDoc(doc(seller, 'photoUploadLeases', LEASE), { receipt: RECEIPT }));
    await assertFails(deleteDoc(doc(seller, 'photoUploadLeases', LEASE)));
  });
  test('either participant marker prevents new rooms and normal atomic message sends', async () => {
    await seed([[`listings/${LISTING}`, listing()]]);
    await begin(seller, SELLER);
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), newRoom()));
    await seedRoom();
    await assertFails(send(buyer, BUYER).commit());
    await assertFails(send(seller, SELLER).commit());
    await environment.clearFirestore();
    await seed([[`listings/${LISTING}`, listing()]]);
    await begin(buyer, BUYER);
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), newRoom()));
    await seedRoom();
    await assertFails(send(seller, SELLER).commit());
  });
  test('deleted flags cannot create apparently active rooms or permit new messages', async () => {
    await seed([[`listings/${LISTING}`, listing()]]);
    for (const overrides of [{ buyerDeleted: true }, { sellerDeleted: true }, { buyerDeleted: 'false' }])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), newRoom(overrides)));
    await assertSucceeds(setDoc(doc(buyer, 'chatRooms', ROOM), newRoom({ buyerDeleted: false, sellerDeleted: false })));
    await seed([[`chatRooms/${ROOM}`, room({ buyerDeleted: true })]]);
    await assertFails(send(seller, SELLER).commit());
  });
  test('only a recently authenticated deleting author may remove their messages', async () => {
    await seedRoom();
    const ownPath = ['chatRooms', ROOM, 'messages', 'buyer_message'];
    await assertFails(deleteDoc(doc(buyer, ...ownPath)));
    await begin(buyer, BUYER);
    for (const database of [freshContext(BUYER, { auth_time: Math.floor(Date.now() / 1000) - 3600 }), seller, other, anonymous])
      await assertFails(deleteDoc(doc(database, ...ownPath)));
    await assertFails(deleteDoc(doc(buyer, 'chatRooms', ROOM, 'messages', 'seller_message')));
    await assertFails(updateDoc(doc(buyer, ...ownPath), { text: 'Đã xóa' }));
    await assertSucceeds(deleteDoc(doc(buyer, ...ownPath)));
    assert.equal((await getDoc(doc(seller, 'chatRooms', ROOM, 'messages', 'seller_message'))).data().text, 'Bên bán');
  });
  test('buyer scrub removes only own identity and membership while preserving seller data and messages', async () => {
    await seedRoom(); await begin(buyer, BUYER);
    await assertSucceeds(deleteDoc(doc(buyer, 'chatRooms', ROOM, 'messages', 'buyer_message')));
    await assertSucceeds(updateDoc(doc(buyer, 'chatRooms', ROOM), scrub(BUYER)));
    const value = (await assertSucceeds(getDoc(doc(seller, 'chatRooms', ROOM)))).data();
    assert.deepEqual(value.participants, [SELLER]);
    assert.equal(value.buyerDeleted, true); assert.equal(value.buyerName, 'Tài khoản đã xóa');
    assert.equal(value.buyerUid, BUYER); assert.equal(value.sellerUid, SELLER);
    assert.equal(value.sellerName, 'Người bán'); assert.equal(value.listingTitle, 'Máy ảnh cũ');
    assert.equal(value.lastMessage, ''); assert.equal(value.lastMessageId, '');
    await assertFails(getDoc(doc(buyer, 'chatRooms', ROOM)));
    await assertFails(getDocs(collection(buyer, 'chatRooms', ROOM, 'messages')));
    assert.equal((await assertSucceeds(getDocs(query(collection(buyer, 'chatRooms'), where('participants', 'array-contains', BUYER))))).size, 0);
    assert.equal((await assertSucceeds(getDocs(query(collection(seller, 'chatRooms'), where('participants', 'array-contains', SELLER))))).size, 1);
    assert.equal((await getDocs(collection(seller, 'chatRooms', ROOM, 'messages'))).size, 1);
    await assertFails(send(seller, SELLER).commit());
  });
  test('seller scrub additionally clears listing snapshot without touching the buyer or buyer messages', async () => {
    await seedRoom(); await begin();
    await assertSucceeds(deleteDoc(doc(seller, 'chatRooms', ROOM, 'messages', 'seller_message')));
    await assertSucceeds(updateDoc(doc(seller, 'chatRooms', ROOM), scrub(SELLER)));
    const value = (await getDoc(doc(buyer, 'chatRooms', ROOM))).data();
    assert.equal(value.sellerName, 'Tài khoản đã xóa'); assert.equal(value.sellerDeleted, true);
    assert.equal(value.listingTitle, 'Tin đăng đã xóa'); assert.equal(value.listingPrice, ''); assert.equal(value.listingPhotoUrl, '');
    assert.equal(value.buyerName, 'Người mua'); assert.equal(value.buyerUid, BUYER); assert.equal(value.sellerUid, SELLER);
    assert.deepEqual(value.participants, [BUYER]);
    assert.equal((await getDocs(collection(buyer, 'chatRooms', ROOM, 'messages'))).size, 1);
    await assertFails(deleteDoc(doc(buyer, 'chatRooms', ROOM)));
  });
  test('second participant deletion may empty membership only through their own authorized scrub', async () => {
    await seedRoom(); await begin(buyer, BUYER);
    await deleteDoc(doc(buyer, 'chatRooms', ROOM, 'messages', 'buyer_message'));
    await updateDoc(doc(buyer, 'chatRooms', ROOM), scrub(BUYER));
    await begin();
    await assertSucceeds(deleteDoc(doc(seller, 'chatRooms', ROOM, 'messages', 'seller_message')));
    await assertSucceeds(updateDoc(doc(seller, 'chatRooms', ROOM), scrub(SELLER, { participants: [] })));
    await environment.withSecurityRulesDisabled(async context => {
      const value = (await getDoc(doc(context.firestore(), 'chatRooms', ROOM))).data();
      assert.deepEqual(value.participants, []); assert.equal(value.buyerDeleted, true); assert.equal(value.sellerDeleted, true);
      assert.equal(value.buyerUid, BUYER); assert.equal(value.sellerUid, SELLER);
    });
  });
  test('a scrub requires marker and recent authentication and cannot redact the counterpart', async () => {
    await seedRoom();
    await assertFails(updateDoc(doc(buyer, 'chatRooms', ROOM), scrub(BUYER)));
    await begin(buyer, BUYER);
    const staleBuyer = freshContext(BUYER, { auth_time: Math.floor(Date.now() / 1000) - 3600 });
    for (const database of [staleBuyer, seller, other, anonymous])
      await assertFails(updateDoc(doc(database, 'chatRooms', ROOM), scrub(BUYER)));
    for (const overrides of [{ buyerName: 'Ẩn danh khác' }, { buyerDeleted: false }, { sellerName: 'Đã sửa' },
      { sellerDeleted: true }, { sellerUid: OTHER }, { buyerUid: OTHER }, { participants: [] },
      { participants: [SELLER, OTHER] }, { participants: [BUYER, SELLER] }, { listingTitle: 'Đã xóa' },
      { listingId: 'forged' }, { postType: 'TANG_DO' }, { lastMessage: 'Còn nội dung' },
      { lastSenderUid: SELLER }, { lastMessageId: 'seller_message' }, { updatedAt: seededAt }, { createdAt: serverTimestamp() }])
      await assertFails(updateDoc(doc(buyer, 'chatRooms', ROOM), scrub(BUYER, overrides)));
  });
  test('seller scrub must clear the listing snapshot and cannot change counterpart metadata', async () => {
    await seedRoom(); await begin();
    for (const overrides of [{ sellerName: 'Khác' }, { sellerDeleted: false }, { listingTitle: 'Giữ tên' },
      { listingPrice: '1 đ' }, { listingPhotoUrl: 'https://example.test/p.jpg' }, { buyerName: 'Đã sửa' },
      { buyerDeleted: true }, { participants: [] }, { buyerUid: OTHER }, { sellerUid: OTHER }])
      await assertFails(updateDoc(doc(seller, 'chatRooms', ROOM), scrub(SELLER, overrides)));
  });
});
