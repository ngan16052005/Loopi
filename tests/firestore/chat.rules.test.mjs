import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDoc, getDocs, query, serverTimestamp,
  setDoc, setLogLevel, updateDoc, where, writeBatch } from 'firebase/firestore';

// Every source variant stays on the same explicit loopback demo project.
const PROJECT_ID = 'demo-loopi-rules';
const endpoint = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(process.env.FIRESTORE_EMULATOR_HOST ?? '');
assert.ok(endpoint && Number(endpoint[2]) > 0 && Number(endpoint[2]) <= 65535,
  'FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port.');
const rulesFile = process.env.LOOPI_CHAT_RULES_FILE ?? process.env.LOOPI_LISTING_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(rulesFile),
  'Only reviewed staging or production Rules may be tested.');
const rules = await readFile(new URL('../../' + rulesFile, import.meta.url), 'utf8');
const BUYER = 'buyer_123', SELLER = 'seller_456', STRANGER = 'stranger_789';
const LISTING = 'listing_001', ROOM = LISTING + '_' + BUYER;
const seededAt = new Date('2026-01-01T00:00:00Z');
let environment, buyer, seller, stranger, anonymous, sequence = 0;

function listingData(overrides = {}) {
  return { sellerUid: SELLER, sellerName: 'Người bán', title: 'Máy ảnh cũ hoạt động tốt',
    description: 'Tin kiểm thử', priceAmount: 1500000, priceText: '1.500.000 đ', location: 'Hà Nội',
    status: 'ACTIVE', postType: 'DO_CU', createdAt: seededAt, updatedAt: seededAt, ...overrides };
}
function roomData(overrides = {}) {
  return { buyerUid: BUYER, buyerName: 'Người mua', sellerUid: SELLER, sellerName: 'Người bán',
    participants: [BUYER, SELLER], listingId: LISTING, listingTitle: 'Máy ảnh cũ hoạt động tốt',
    listingPrice: '1.500.000 đ', listingPhotoUrl: '', postType: 'DO_CU',
    lastMessage: '', lastSenderUid: '', createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...overrides };
}
function messageData(database, overrides = {}) {
  return { senderUid: database === seller ? SELLER : BUYER, senderName: database === seller ? 'Người bán' : 'Người mua',
    text: 'Máy ảnh còn không bạn?', sentAt: serverTimestamp(), ...overrides };
}
function messageBatch(database, { roomId = ROOM, messageId = 'message_' + (++sequence),
  message = {}, summary = {}, omit = [] } = {}) {
  const value = messageData(database, message);
  for (const key of omit) delete value[key];
  const roomRef = doc(database, 'chatRooms', roomId);
  const messageRef = doc(roomRef, 'messages', messageId);
  const batch = writeBatch(database);
  batch.set(messageRef, value);
  batch.update(roomRef, { lastMessage: value.text, lastSenderUid: value.senderUid,
    lastMessageId: messageId, updatedAt: serverTimestamp(), ...summary });
  return { batch, roomRef, messageRef, messageId };
}
async function seedListing(id = LISTING, overrides = {}) {
  await environment.withSecurityRulesDisabled(async context => {
    await setDoc(doc(context.firestore(), 'listings', id), listingData(overrides));
  });
}
async function createRoom(database = buyer, overrides = {}, roomId = ROOM) {
  const reference = doc(database, 'chatRooms', roomId);
  await assertSucceeds(setDoc(reference, roomData(overrides)));
  return reference;
}

describe('Loopi private atomic chat Rules — ' + rulesFile, { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({ projectId: PROJECT_ID, firestore: {
      host: endpoint[1] === '[::1]' ? '::1' : endpoint[1], port: Number(endpoint[2]), rules } });
    buyer = environment.authenticatedContext(BUYER).firestore();
    seller = environment.authenticatedContext(SELLER).firestore();
    stranger = environment.authenticatedContext(STRANGER).firestore();
    anonymous = environment.unauthenticatedContext().firestore();
  });
  beforeEach(async () => { sequence = 0; await environment.clearFirestore(); await seedListing(); });
  after(async () => { if (environment) await environment.cleanup(); });

  test('anonymous room reads lists creation and messages are denied', async () => {
    await assertFails(getDoc(doc(anonymous, 'chatRooms', ROOM)));
    await assertFails(getDocs(collection(anonymous, 'chatRooms')));
    await assertFails(setDoc(doc(anonymous, 'chatRooms', ROOM), roomData()));
    await createRoom();
    await assertFails(getDocs(collection(anonymous, 'chatRooms', ROOM, 'messages')));
    await assertFails(messageBatch(anonymous).batch.commit());
  });
  test('the real buyer creates a deterministic room with an empty summary', async () => {
    const snapshot = await getDoc(await createRoom());
    assert.equal(snapshot.data().lastMessage, '');
    assert.equal(snapshot.data().lastSenderUid, '');
  });
  test('new rooms may initialize lastMessageId to empty', async () => {
    await createRoom(buyer, { lastMessageId: '' });
  });
  test('the seller and stranger cannot impersonate the buyer at creation', async () => {
    for (const database of [seller, stranger])
      await assertFails(setDoc(doc(database, 'chatRooms', ROOM), roomData()));
  });
  test('self-chat and a mismatched deterministic room ID are denied', async () => {
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM),
      roomData({ sellerUid: BUYER, participants: [BUYER, BUYER] })));
    await assertFails(setDoc(doc(buyer, 'chatRooms', 'arbitrary-room'), roomData()));
  });
  test('participants must be exactly the canonical buyer and seller pair', async () => {
    for (const participants of [[], [BUYER], [BUYER, BUYER], [SELLER, BUYER],
      [BUYER, STRANGER], [BUYER, SELLER, STRANGER], BUYER])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ participants })));
  });
  test('missing sold and forged-owner listings cannot create rooms', async () => {
    await assertFails(setDoc(doc(buyer, 'chatRooms', 'missing_' + BUYER), roomData({ listingId: 'missing' })));
    await seedListing(LISTING, { status: 'SOLD' });
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData()));
    await seedListing();
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM),
      roomData({ sellerUid: STRANGER, participants: [BUYER, STRANGER] })));
  });
  test('title price and type must match the current active listing', async () => {
    for (const overrides of [{ listingTitle: 'Tin giả' }, { listingPrice: '1 đ' }, { postType: 'TANG_DO' }])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData(overrides)));
  });
  test('all five community post types remain supported', async () => {
    for (const postType of ['DO_CU', 'THAT_LAC', 'NHAT_DUOC', 'NHA_TRO', 'TANG_DO']) {
      const id = 'listing_' + postType;
      await seedListing(id, { postType });
      await createRoom(buyer, { listingId: id, postType }, id + '_' + BUYER);
    }
  });
  test('legacy listing without postType keeps the DO_CU fallback', async () => {
    await environment.withSecurityRulesDisabled(async context => {
      const value = listingData(); delete value.postType;
      await setDoc(doc(context.firestore(), 'listings', LISTING), value);
    });
    await createRoom();
  });
  test('required room fields cannot be omitted and unknown fields are denied', async () => {
    for (const key of ['buyerName', 'sellerName', 'listingPrice', 'listingPhotoUrl', 'lastMessage', 'lastSenderUid']) {
      const value = roomData(); delete value[key];
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), value));
    }
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ isAdmin: true })));
  });
  test('buyer and seller names are bounded nonblank strings', async () => {
    for (const key of ['buyerName', 'sellerName'])
      for (const value of ['', '   ', 42, 'x'.repeat(81)])
        await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ [key]: value })));
  });
  test('invalid metadata bounds types or insecure image URLs are denied', async () => {
    for (const overrides of [{ listingTitle: '' }, { listingTitle: 'x'.repeat(121) },
      { listingPrice: 'x'.repeat(65) }, { listingPhotoUrl: 'http://example.test/a.jpg' },
      { listingPhotoUrl: 'https://example.test/a b' }, { listingPhotoUrl: 'https://' + 'x'.repeat(2049) },
      { postType: 'DICH_VU' }])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData(overrides)));
  });
  test('valid upper metadata bounds remain usable', async () => {
    const listingTitle = 'x'.repeat(120), sellerName = 'x'.repeat(80);
    await seedListing(LISTING, { title: listingTitle, sellerName });
    await createRoom(buyer, { buyerName: 'x'.repeat(80), sellerName, listingTitle });
  });
  test('fabricated initial previews and client timestamps are denied', async () => {
    for (const overrides of [{ lastMessage: 'Tin chưa gửi' }, { lastSenderUid: BUYER },
      { lastMessageId: 'not-created' }, { createdAt: seededAt }, { updatedAt: seededAt }])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData(overrides)));
  });
  test('only a prospective buyer probes their absent deterministic ID', async () => {
    await assertSucceeds(getDoc(doc(buyer, 'chatRooms', ROOM)));
    await assertFails(getDoc(doc(stranger, 'chatRooms', ROOM)));
    await assertFails(getDoc(doc(buyer, 'chatRooms', 'arbitrary-room')));
  });
  test('only the two participants read existing rooms', async () => {
    await createRoom();
    await assertSucceeds(getDoc(doc(buyer, 'chatRooms', ROOM)));
    await assertSucceeds(getDoc(doc(seller, 'chatRooms', ROOM)));
    await assertFails(getDoc(doc(stranger, 'chatRooms', ROOM)));
  });
  test('list queries must constrain participants to the authenticated UID', async () => {
    await createRoom();
    for (const [database, uid] of [[buyer, BUYER], [seller, SELLER], [stranger, STRANGER]]) {
      const snapshot = await assertSucceeds(getDocs(query(collection(database, 'chatRooms'),
        where('participants', 'array-contains', uid))));
      assert.equal(snapshot.size, database === stranger ? 0 : 1);
    }
    await assertFails(getDocs(collection(buyer, 'chatRooms')));
    await assertFails(getDocs(query(collection(stranger, 'chatRooms'), where('participants', 'array-contains', BUYER))));
  });
  test('both participants atomically send and advance room previews', async () => {
    await createRoom();
    for (const database of [buyer, seller]) {
      const operation = messageBatch(database); await assertSucceeds(operation.batch.commit());
      const snapshot = await getDoc(operation.roomRef);
      assert.equal(snapshot.data().lastMessageId, operation.messageId);
      assert.equal(snapshot.data().lastSenderUid, database === seller ? SELLER : BUYER);
    }
    assert.equal((await getDocs(collection(seller, 'chatRooms', ROOM, 'messages'))).size, 2);
  });
  test('the 1000-character text upper bound remains valid', async () => {
    await createRoom();
    await assertSucceeds(messageBatch(buyer, { message: { text: 'x'.repeat(1000) } }).batch.commit());
  });
  test('strangers cannot send forge summaries or read messages', async () => {
    await createRoom();
    const operation = messageBatch(buyer); await operation.batch.commit();
    await assertFails(messageBatch(stranger, { message: { senderUid: STRANGER } }).batch.commit());
    await assertFails(updateDoc(doc(stranger, 'chatRooms', ROOM),
      { lastMessage: 'Giả mạo', lastSenderUid: STRANGER, updatedAt: serverTimestamp() }));
    await assertFails(getDoc(doc(stranger, 'chatRooms', ROOM, 'messages', operation.messageId)));
    await assertFails(getDocs(collection(stranger, 'chatRooms', ROOM, 'messages')));
  });
  test('a participant cannot forge another sender UID', async () => {
    await createRoom();
    await assertFails(messageBatch(buyer, { message: { senderUid: SELLER } }).batch.commit());
  });
  test('message sender names must match the bounded frozen participant identity', async () => {
    await createRoom(buyer, { buyerName: 'x'.repeat(80) });
    for (const senderName of ['', '  ', 42, 'x'.repeat(81), 'Nhân viên hỗ trợ'])
      await assertFails(messageBatch(buyer, { message: { senderName } }).batch.commit());
    await assertSucceeds(messageBatch(buyer, { message: { senderName: 'x'.repeat(80) } }).batch.commit());
  });
  test('blank non-string and overlong messages are denied', async () => {
    await createRoom();
    for (const text of ['', '   ', '\n\t ', 42, 'x'.repeat(1001)])
      await assertFails(messageBatch(buyer, { message: { text } }).batch.commit());
  });
  test('message unknown fields and missing sender names are denied', async () => {
    await createRoom();
    await assertFails(messageBatch(buyer, { message: { admin: true } }).batch.commit());
    await assertFails(messageBatch(buyer, { omit: ['senderName'] }).batch.commit());
  });
  test('client-chosen message and summary timestamps are denied', async () => {
    await createRoom();
    await assertFails(messageBatch(buyer, { message: { sentAt: seededAt } }).batch.commit());
    await assertFails(messageBatch(buyer, { summary: { updatedAt: seededAt } }).batch.commit());
  });
  test('a message without the matching atomic summary is denied', async () => {
    await createRoom();
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM, 'messages', 'unlinked'), messageData(buyer)));
  });
  test('a summary without a new matching message is denied', async () => {
    await createRoom();
    await assertFails(updateDoc(doc(buyer, 'chatRooms', ROOM), { lastMessage: 'Không có tin nhắn',
      lastSenderUid: BUYER, lastMessageId: 'missing', updatedAt: serverTimestamp() }));
  });
  test('summary text or sender cannot disagree with the linked message', async () => {
    await createRoom();
    await assertFails(messageBatch(buyer, { summary: { lastMessage: 'Nội dung giả' } }).batch.commit());
    await assertFails(messageBatch(buyer, { summary: { lastSenderUid: SELLER } }).batch.commit());
  });
  test('summaries cannot link a message in another room', async () => {
    await createRoom();
    const id = 'listing_other', otherRoom = id + '_' + BUYER;
    await seedListing(id); await createRoom(buyer, { listingId: id }, otherRoom);
    const batch = writeBatch(buyer);
    batch.set(doc(buyer, 'chatRooms', ROOM, 'messages', 'cross_room'), messageData(buyer));
    batch.update(doc(buyer, 'chatRooms', otherRoom), { lastMessage: 'Máy ảnh còn không bạn?',
      lastSenderUid: BUYER, lastMessageId: 'cross_room', updatedAt: serverTimestamp() });
    await assertFails(batch.commit());
  });
  test('messages require a parent that existed before the write batch', async () => {
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM, 'messages', 'orphan'), messageData(buyer)));
    const batch = writeBatch(buyer);
    batch.set(doc(buyer, 'chatRooms', ROOM), roomData());
    batch.set(doc(buyer, 'chatRooms', ROOM, 'messages', 'same_batch'), messageData(buyer));
    await assertFails(batch.commit());
  });
  test('one summary cannot authorize several distinct new messages', async () => {
    await createRoom();
    const operation = messageBatch(buyer);
    operation.batch.set(doc(buyer, 'chatRooms', ROOM, 'messages', 'extra'), messageData(buyer));
    await assertFails(operation.batch.commit());
  });
  test('messages cannot be overwritten edited or deleted even by the sender', async () => {
    await createRoom();
    const operation = messageBatch(buyer); await operation.batch.commit();
    await assertFails(setDoc(operation.messageRef, messageData(buyer, { text: 'Ghi đè' })));
    await assertFails(updateDoc(operation.messageRef, { text: 'Sửa' }));
    await assertFails(deleteDoc(operation.messageRef));
    await assertFails(messageBatch(buyer, { messageId: operation.messageId }).batch.commit());
  });
  test('an old message cannot be replayed to forge a fresh preview', async () => {
    await createRoom();
    const operation = messageBatch(buyer); await operation.batch.commit();
    await assertFails(updateDoc(operation.roomRef, { lastMessage: 'Máy ảnh còn không bạn?',
      lastSenderUid: BUYER, lastMessageId: operation.messageId, updatedAt: serverTimestamp() }));
  });
  test('identity participants and listing metadata remain immutable', async () => {
    await createRoom();
    for (const summary of [{ buyerUid: STRANGER }, { sellerUid: STRANGER }, { participants: [BUYER, STRANGER] },
      { buyerName: 'Giả' }, { sellerName: 'Giả' }, { listingId: 'fake' }, { listingTitle: 'Tin khác' },
      { listingPrice: '0 đ' }, { listingPhotoUrl: 'https://example.test/fake' }, { postType: 'TANG_DO' },
      { createdAt: serverTimestamp() }, { admin: true }])
      await assertFails(messageBatch(buyer, { summary }).batch.commit());
  });
  test('room overwrite and deletion are denied to both participants', async () => {
    await createRoom();
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ listingTitle: 'Ghi đè' })));
    await assertFails(deleteDoc(doc(buyer, 'chatRooms', ROOM)));
    await assertFails(deleteDoc(doc(seller, 'chatRooms', ROOM)));
  });
  test('existing rooms without lastMessageId can receive a valid atomic send', async () => {
    await environment.withSecurityRulesDisabled(async context => {
      await setDoc(doc(context.firestore(), 'chatRooms', ROOM), roomData({ createdAt: seededAt, updatedAt: seededAt }));
    });
    await assertSucceeds(messageBatch(buyer).batch.commit());
  });
  test('conversation survives the listing becoming sold or deleted', async () => {
    await createRoom(); await seedListing(LISTING, { status: 'SOLD' });
    await assertSucceeds(messageBatch(buyer).batch.commit());
    await environment.withSecurityRulesDisabled(async context => {
      await deleteDoc(doc(context.firestore(), 'listings', LISTING));
    });
    await assertSucceeds(messageBatch(seller).batch.commit());
  });
  test('the seller display name is bound to its authoritative trimmed listing value', async () => {
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ sellerName: 'Người bán giả' })));
    await seedListing(LISTING, { sellerName: '  Người bán  ' });
    await createRoom();
  });
  test('empty or whitespace legacy seller names use the same safe fallback', async () => {
    for (const [index, sellerName] of ['', '   '].entries()) {
      const id = 'fallback_' + index;
      await seedListing(id, { sellerName });
      await createRoom(buyer, { listingId: id }, id + '_' + BUYER);
    }
  });
  test('only the exact first Cloudinary listing photo may become a nonempty thumbnail', async () => {
    const project = rulesFile === 'firestore.production.rules' ? 'campusshare-bfa0b' : 'loopi-staging';
    const first = { provider: 'cloudinary', cloudName: 'py4nfxxx', version: 1730000000,
      publicId: 'loopi/' + project + '/listing-images/' + SELLER + '/' + LISTING + '/' + 'a'.repeat(64) };
    const second = { ...first, publicId: first.publicId.slice(0, -64) + 'b'.repeat(64) };
    const url = photo => 'https://res.cloudinary.com/py4nfxxx/image/upload/v' + photo.version + '/' + photo.publicId + '.jpg';
    await seedListing(LISTING, { photos: [first, second], imagePaths: [] });
    for (const listingPhotoUrl of ['https://example.test/tracker.jpg', url(second),
      url({ ...first, version: first.version + 1 })])
      await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM), roomData({ listingPhotoUrl })));
    await createRoom(buyer, { listingPhotoUrl: url(first) });
  });
  test('legacy Firebase listing photos permit an empty new-room thumbnail without accepting arbitrary URLs', async () => {
    await seedListing(LISTING, { photos: [{ provider: 'firebase',
      path: 'listing-images/' + SELLER + '/' + LISTING + '/' + 'a'.repeat(64) + '.jpg' }], imagePaths: [] });
    await assertFails(setDoc(doc(buyer, 'chatRooms', ROOM),
      roomData({ listingPhotoUrl: 'https://firebasestorage.googleapis.com/v0/b/example/o/fake' })));
    await createRoom();
  });

  test('message IDs and summary pointers use bounded safe identifiers', async () => {
    await createRoom();
    for (const messageId of ['x'.repeat(129), 'space id'])
      await assertFails(messageBatch(buyer, { messageId }).batch.commit());
    await assertFails(messageBatch(buyer, { summary: { lastMessageId: '' } }).batch.commit());
  });
});
