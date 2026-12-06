import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  Timestamp,
  collection,
  deleteDoc,
  deleteField,
  doc,
  documentId,
  getDoc,
  getDocs,
  orderBy,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  setLogLevel,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';

// Never let a test fall back to a Firebase production endpoint or project.
const PROJECT_ID = 'demo-loopi-rules';
const emulatorAddress = process.env.FIRESTORE_EMULATOR_HOST ?? '';
const emulatorMatch = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(emulatorAddress);
if (!emulatorMatch || Number(emulatorMatch[2]) < 1 || Number(emulatorMatch[2]) > 65535) {
  throw new Error('FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port. Run npm run test:firestore.');
}
const emulatorHost = emulatorMatch[1] === '[::1]' ? '::1' : emulatorMatch[1];
const emulatorPort = Number(emulatorMatch[2]);
const listingRulesFile = process.env.LOOPI_LISTING_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(listingRulesFile),
  'Only the reviewed staging or production Rules source may be tested.');
const PHOTO_PROJECT = listingRulesFile === 'firestore.production.rules' ? 'campusshare-bfa0b' : 'loopi-staging';
const FOREIGN_PHOTO_PROJECT = PHOTO_PROJECT === 'loopi-staging' ? 'campusshare-bfa0b' : 'loopi-staging';
const rules = await readFile(new URL('../../' + listingRulesFile, import.meta.url), 'utf8');
const seededAt = Timestamp.fromMillis(Date.UTC(2026, 0, 1));
let environment;
let sellerA;
let sellerB;
let anonymous;

function listing(overrides = {}) {
  return {
    sellerUid: 'seller-a',
    sellerName: 'Người bán A',
    title: 'Máy ảnh đã qua sử dụng',
    description: 'Máy còn hoạt động tốt, có thể xem trực tiếp.',
    priceAmount: 1250000,
    priceText: '1.250.000 đ',
    location: 'Hà Nội',
    status: 'ACTIVE',
    createdAt: seededAt,
    updatedAt: seededAt,
    ...overrides,
  };
}

function newListing(overrides = {}) {
  return listing({ createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...overrides });
}

function ref(database, id = 'active-a') {
  return doc(database, 'listings', id);
}

function imagePath(id, hashCharacter = 'a', uid = 'seller-a') {
  return `listing-images/${uid}/${id}/${hashCharacter.repeat(64)}.jpg`;
}

function cloudinaryPhoto(id, hashCharacter = 'a', overrides = {}) {
  return {
    ...cloudinaryPhotoFor('seller-a', id, hashCharacter),
    ...overrides,
  };
}

function cloudinaryPhotoFor(uid, id, hashCharacter = 'a', version = 1) {
  return {
    provider: 'cloudinary', cloudName: 'py4nfxxx', version,
    publicId: `loopi/${PHOTO_PROJECT}/listing-images/${uid}/${id}/${hashCharacter.repeat(64)}`,
  };
}

function photoAssetKey(photo) {
  const parts = photo.publicId.split('/');
  return `${parts[3]}~${parts[4]}~${parts[5]}~${photo.version}`;
}

function photoAsset(photo, state = 'PENDING') {
  const parts = photo.publicId.split('/');
  return {
    ownerUid: parts[3], listingId: parts[4], hash: parts[5],
    publicId: photo.publicId, version: photo.version, assetId: parts[5].slice(0, 32),
    state, createdAt: serverTimestamp(),
  };
}

function assetRef(database, photo) {
  return doc(database, 'photoAssets', photoAssetKey(photo));
}

async function seedPhotoAssets(photos, state = 'ACTIVE', createdAt = serverTimestamp()) {
  await environment.withSecurityRulesDisabled(async (context) => {
    const database = context.firestore();
    const unique = new Map(photos.filter(photo => photo?.provider === 'cloudinary')
      .map(photo => [photoAssetKey(photo), photo]));
    await Promise.all([...unique.values()].map(photo =>
      setDoc(assetRef(database, photo), { ...photoAsset(photo, state), createdAt })));
  });
}

async function setListingWithSeededAssets(databaseRef, value) {
  await seedPhotoAssets(value.photos ?? []);
  await assertSucceeds(setDoc(databaseRef, value));
}

describe('Loopi listings Security Rules (local emulator only)', { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: emulatorHost, port: emulatorPort, rules },
    });
    sellerA = environment.authenticatedContext('seller-a').firestore();
    sellerB = environment.authenticatedContext('seller-b').firestore();
    anonymous = environment.unauthenticatedContext().firestore();
  });

  beforeEach(async () => {
    await environment.clearFirestore();
    await environment.withSecurityRulesDisabled(async (context) => {
      const database = context.firestore();
      await Promise.all([
        setDoc(ref(database), listing()),
        setDoc(ref(database, 'active-b'), listing({ sellerUid: 'seller-b', sellerName: 'Người bán B' })),
        setDoc(ref(database, 'sold-a'), listing({ status: 'SOLD' })),
      ]);
    });
  });

  after(async () => {
    if (environment) await environment.cleanup();
  });

  test('a visitor can read an active listing', async () => {
    const snapshot = await assertSucceeds(getDoc(ref(anonymous)));
    assert.equal(snapshot.data().sellerUid, 'seller-a');
  });

  test('a visitor cannot read a sold listing', async () => {
    await assertFails(getDoc(ref(anonymous, 'sold-a')));
  });

  test('a different seller cannot read another seller’s sold listing', async () => {
    await assertFails(getDoc(ref(sellerB, 'sold-a')));
  });

  test('the owner can still read their sold listing', async () => {
    const snapshot = await assertSucceeds(getDoc(ref(sellerA, 'sold-a')));
    assert.equal(snapshot.data().status, 'SOLD');
  });

  test('a signed-in seller can check an unused draft ID', async () => {
    const snapshot = await assertSucceeds(getDoc(ref(sellerA, 'unused-draft-id')));
    assert.equal(snapshot.exists(), false);
  });

  test('an anonymous visitor cannot check an unused document ID', async () => {
    await assertFails(getDoc(ref(anonymous, 'unused-draft-id')));
  });

  test('the public feed query returns only active listings', async () => {
    const feed = query(collection(anonymous, 'listings'), where('status', '==', 'ACTIVE'), orderBy('createdAt', 'desc'));
    const snapshots = await assertSucceeds(getDocs(feed));
    assert.deepEqual(snapshots.docs.map((item) => item.id).sort(), ['active-a', 'active-b']);
  });

  test('the owner query includes both active and sold listings', async () => {
    const owned = query(collection(sellerA, 'listings'), where('sellerUid', '==', 'seller-a'), orderBy('createdAt', 'desc'));
    const snapshots = await assertSucceeds(getDocs(owned));
    assert.deepEqual(snapshots.docs.map((item) => item.id).sort(), ['active-a', 'sold-a']);
  });

  test('another account cannot run an owner query for seller A', async () => {
    const others = query(collection(sellerB, 'listings'), where('sellerUid', '==', 'seller-a'));
    await assertFails(getDocs(others));
  });

  test('unfiltered collection queries are denied even for a signed-in seller', async () => {
    await assertFails(getDocs(collection(sellerA, 'listings')));
  });

  test('saved-ID hydration reads active IDs and skips sold or missing IDs', async () => {
    const visibleIds = [];
    for (const id of ['active-a', 'sold-a', 'missing-id']) {
      try {
        const snapshot = await getDoc(ref(anonymous, id));
        if (snapshot.exists() && snapshot.data().status === 'ACTIVE') visibleIds.push(snapshot.id);
      } catch (error) {
        if (error.code !== 'permission-denied') throw error;
      }
    }
    assert.deepEqual(visibleIds, ['active-a']);
  });

  test('saved-ID queries cannot omit the active-status constraint', async () => {
    const saved = query(collection(sellerB, 'listings'), where(documentId(), 'in', ['active-a', 'sold-a']));
    await assertFails(getDocs(saved));
  });

  test('a seller can create an active listing using server timestamps', async () => {
    await assertSucceeds(setDoc(ref(sellerA, 'new-a'), newListing()));
    const snapshot = await getDoc(ref(sellerA, 'new-a'));
    assert.equal(snapshot.data().status, 'ACTIVE');
    assert(snapshot.data().createdAt instanceof Timestamp);
    assert(snapshot.data().createdAt.isEqual(snapshot.data().updatedAt));
  });

  test('anonymous creation is denied', async () => {
    await assertFails(setDoc(ref(anonymous, 'new-a'), newListing()));
  });

  test('a seller cannot create a listing with another seller UID', async () => {
    await assertFails(setDoc(ref(sellerB, 'new-a'), newListing()));
  });

  test('creation requires every field in the public document schema', async () => {
    for (const key of Object.keys(newListing())) {
      const data = newListing();
      delete data[key];
      await assertFails(setDoc(ref(sellerA, `missing-${key}`), data));
    }
  });

  test('phone numbers, image URIs and arbitrary fields cannot be published', async () => {
    for (const [key, value] of Object.entries({
      contactPhone: '0900000000', sellerPhone: '0900000000',
      imageUris: ['file:///private/photo.jpg'], imageUrl: 'file:///private/photo.jpg', admin: true,
    })) {
      await assertFails(setDoc(ref(sellerA, `private-${key}`), newListing({ [key]: value })));
    }
  });

  test('canonical image paths are optional and accept empty or five ordered photos', async () => {
    await assertSucceeds(setDoc(ref(sellerA, 'empty-gallery'), newListing({ imagePaths: [] })));
    const paths = ['e', 'd', 'c', 'b', 'a'].map((hash) => imagePath('five-photos', hash));
    await assertSucceeds(setDoc(ref(sellerA, 'five-photos'), newListing({ imagePaths: paths })));
    assert.deepEqual((await getDoc(ref(anonymous, 'five-photos'))).data().imagePaths, paths);
  });

  test('provider galleries support ordered Cloudinary and legacy Firebase photos', async () => {
    const id = 'mixed-provider-gallery';
    const photos = [cloudinaryPhoto(id), { provider: 'firebase', path: imagePath(id, 'b') }];
    await setListingWithSeededAssets(ref(sellerA, id), newListing({ photos }));
    assert.deepEqual((await getDoc(ref(anonymous, id))).data().photos, photos);
    const five = ['a', 'b', 'c', 'd', 'e'].map((hash) => cloudinaryPhoto('five-provider-photos', hash));
    await setListingWithSeededAssets(ref(sellerA, 'five-provider-photos'), newListing({ photos: five }));
    await assertSucceeds(updateDoc(ref(sellerA, 'five-provider-photos'), {
      photos: [...five].reverse(), updatedAt: serverTimestamp(),
    }));
    const legacyFive = ['a', 'b', 'c', 'd', 'e'].map((hash) => imagePath('five-legacy-provider-photos', hash));
    await assertSucceeds(setDoc(ref(sellerA, 'five-legacy-provider-photos'), newListing({
      photos: legacyFive.map((path) => ({ provider: 'firebase', path })), imagePaths: [],
    })));
  });

  test('provider galleries accept explicit empty and coexist with valid legacy fields', async () => {
    const id = 'empty-provider-gallery';
    await assertFails(setDoc(ref(sellerA, id), newListing({ photos: [], imagePaths: [imagePath(id)] })));
    await assertSucceeds(setDoc(ref(sellerA, id), newListing({ photos: [], imagePaths: [] })));
    assert.deepEqual((await getDoc(ref(anonymous, id))).data().photos, []);
    const photo = cloudinaryPhoto(id);
    await seedPhotoAssets([photo], 'ACTIVE');
    await assertSucceeds(updateDoc(ref(sellerA, id), { photos: [photo], updatedAt: serverTimestamp() }));
    await assertSucceeds(runTransaction(sellerA, async transaction => {
      transaction.update(assetRef(sellerA, photo), { state: 'RETIRED' });
      transaction.update(ref(sellerA, id), { photos: [], updatedAt: serverTimestamp() });
    }));
    await assertFails(updateDoc(ref(sellerA, id), {
      imagePaths: [imagePath(id, 'b', 'seller-b')], updatedAt: serverTimestamp(),
    }));
  });

  test('provider galleries reject duplicate identical photo references', async () => {
    const id = 'duplicate-provider-gallery';
    const same = cloudinaryPhoto(id);
    const firebase = { provider: 'firebase', path: imagePath(id) };
    await seedPhotoAssets([same]);
    for (const photos of [
      [same, firebase, same], [firebase, firebase],
      ['a', 'b', 'c', 'd', 'e', 'f'].map((hash) => cloudinaryPhoto(id, hash)),
    ]) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ photos })));
    }
  });

  test('provider galleries enforce cloud project owner and listing boundaries', async () => {
    const id = 'provider-boundary';
    const own = cloudinaryPhoto(id);
    const otherSeller = cloudinaryPhotoFor('seller-b', id);
    const otherListing = cloudinaryPhoto('different-listing');
    await seedPhotoAssets([own, otherSeller, otherListing]);
    for (const photo of [
      { ...own, cloudName: 'other-cloud' },
      { ...own, publicId: own.publicId.replace(PHOTO_PROJECT, FOREIGN_PHOTO_PROJECT) },
      otherSeller, otherListing,
      { provider: 'firebase', path: imagePath(id, 'a', 'seller-b') },
    ]) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ photos: [photo] })));
    }
  });

  test('photo-only edits cannot introduce provider photos alongside legacy paths', async () => {
    const id = 'legacy-path-migration';
    const path = imagePath(id);
    await assertSucceeds(setDoc(ref(sellerA, id), newListing({ imagePaths: [path] })));
    const photos = [{ provider: 'firebase', path }];
    await assertFails(updateDoc(ref(sellerA, id), { photos, updatedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(ref(sellerA, id), { photos, imagePaths: [], updatedAt: serverTimestamp() }));
  });

  test('pre-registry photos can be kept through an edit and removed, but never added back unregistered', async () => {
    const id = 'pre-registry-edit';
    const oldPhoto = cloudinaryPhoto(id);
    const firebasePhoto = { provider: 'firebase', path: imagePath(id, 'b') };
    const newPhoto = cloudinaryPhoto(id, 'c');
    await environment.withSecurityRulesDisabled(async (context) => {
      await setDoc(ref(context.firestore(), id), listing({ photos: [oldPhoto], imagePaths: [] }));
    });

    await assertFails(updateDoc(ref(sellerA, id), {
      photos: [oldPhoto, newPhoto], updatedAt: serverTimestamp(),
    }));
    await assertSucceeds(updateDoc(ref(sellerA, id), {
      photos: [firebasePhoto, oldPhoto], updatedAt: serverTimestamp(),
    }));
    await assertSucceeds(updateDoc(ref(sellerA, id), {
      photos: [firebasePhoto], updatedAt: serverTimestamp(),
    }));
    await assertFails(updateDoc(ref(sellerA, id), {
      photos: [firebasePhoto, oldPhoto], updatedAt: serverTimestamp(),
    }));
  });

  test('legacy listing deletion allows pre-registry and unactivated legacy uploads', async () => {
    const id = 'pre-registry-delete';
    const oldPhoto = cloudinaryPhoto(id);
    const pendingPhoto = cloudinaryPhoto(id, 'b');
    await environment.withSecurityRulesDisabled(async (context) => {
      await setDoc(ref(context.firestore(), id), listing({ photos: [oldPhoto, pendingPhoto], imagePaths: [] }));
    });
    await seedPhotoAssets([pendingPhoto], 'PENDING');

    await assertSucceeds(deleteDoc(ref(sellerA, id)));
    assert.equal((await getDoc(assetRef(sellerA, pendingPhoto))).data().state, 'PENDING');
  });

  test('provider maps reject unknown providers extra fields unsafe IDs and invalid versions', async () => {
    const id = 'malformed-provider-gallery';
    const own = cloudinaryPhoto(id);
    const invalid = [
      { ...own, provider: 'unknown' }, { ...own, url: 'https://example.com/image.jpg' },
      { ...own, publicId: 'file:///private/photo.jpg' },
      { ...own, publicId: `${own.publicId}.jpg` },
      { ...own, publicId: `${own.publicId}?download=1` },
      { ...own, publicId: own.publicId.replace(id, `${id}/..`) },
      { ...own, publicId: own.publicId.replace(id, `${id}%2Fother`) },
      { ...own, publicId: own.publicId.replace('a'.repeat(64), 'A'.repeat(64)) },
      { ...own, version: 0 }, { ...own, version: -1 }, { ...own, version: 1.5 },
      { ...own, version: '1' }, { ...own, version: 9007199254740992 },
      { provider: 'cloudinary' }, { provider: 'firebase', path: imagePath(id), cloudName: 'py4nfxxx' },
      {}, null, 'https://example.com/image.jpg',
    ];
    for (const photo of invalid) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ photos: [photo] })));
    }
    for (const photos of [null, {}, 'not-an-array']) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ photos })));
    }
  });

  test('provider gallery edits retain owner and timestamp requirements', async () => {
    const photos = [cloudinaryPhoto('active-a')];
    await seedPhotoAssets(photos);
    await assertFails(updateDoc(ref(sellerB), { photos, updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref(anonymous), { photos, updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref(sellerA), { photos }));
    await assertSucceeds(updateDoc(ref(sellerA), { photos, imagePaths: [], updatedAt: serverTimestamp() }));
    await assertSucceeds(runTransaction(sellerA, async transaction => {
      transaction.update(assetRef(sellerA, photos[0]), { state: 'RETIRED' });
      transaction.update(ref(sellerA), { photos: [], imagePaths: [], updatedAt: serverTimestamp() });
    }));
  });

  test('Cloudinary asset registrations are owner-private and begin only as PENDING', async () => {
    const photo = cloudinaryPhoto('asset-owner-private');
    const ownAssetRef = assetRef(sellerA, photo);
    const missingPhoto = cloudinaryPhoto('asset-owner-missing');
    assert.equal((await assertSucceeds(getDoc(assetRef(sellerA, missingPhoto)))).exists(), false);
    await assertFails(getDoc(assetRef(sellerB, missingPhoto)));
    await assertFails(getDoc(assetRef(anonymous, missingPhoto)));
    await assertSucceeds(setDoc(ownAssetRef, photoAsset(photo)));
    assert.equal((await getDoc(ownAssetRef)).data().state, 'PENDING');
    await assertFails(getDoc(assetRef(sellerB, photo)));
    await assertFails(getDoc(assetRef(anonymous, photo)));
    const ownerAssets = query(collection(sellerA, 'photoAssets'), where('ownerUid', '==', 'seller-a'));
    assert.equal((await getDocs(ownerAssets)).docs.length, 1);
    await assertFails(getDocs(collection(sellerA, 'photoAssets')));
    await assertFails(setDoc(assetRef(sellerA, cloudinaryPhoto('active-on-create')), {
      ...photoAsset(cloudinaryPhoto('active-on-create'), 'ACTIVE'), createdAt: serverTimestamp(),
    }));

    const badIdPhoto = cloudinaryPhoto('invalid-asset-id');
    await assertFails(setDoc(assetRef(sellerA, badIdPhoto), {
      ...photoAsset(badIdPhoto), assetId: '../unsafe-id',
    }));
    const extraFieldPhoto = cloudinaryPhoto('asset-extra-field');
    await assertFails(setDoc(assetRef(sellerA, extraFieldPhoto), {
      ...photoAsset(extraFieldPhoto), admin: true,
    }));
    const missingFieldPhoto = cloudinaryPhoto('asset-missing-field');
    const missingField = photoAsset(missingFieldPhoto);
    delete missingField.assetId;
    await assertFails(setDoc(assetRef(sellerA, missingFieldPhoto), missingField));
  });

  test('tilde-separated asset keys remain unique when owner and listing IDs contain underscores', async () => {
    const ownerListingSplit = {
      first: { uid: 'a_b', listingId: 'c' },
      second: { uid: 'a', listingId: 'b_c' },
    };
    const firstDatabase = environment.authenticatedContext(ownerListingSplit.first.uid).firestore();
    const secondDatabase = environment.authenticatedContext(ownerListingSplit.second.uid).firestore();
    const firstPhoto = cloudinaryPhotoFor(ownerListingSplit.first.uid, ownerListingSplit.first.listingId);
    const secondPhoto = cloudinaryPhotoFor(ownerListingSplit.second.uid, ownerListingSplit.second.listingId);
    const firstAsset = assetRef(firstDatabase, firstPhoto);
    const secondAsset = assetRef(secondDatabase, secondPhoto);
    assert.notEqual(photoAssetKey(firstPhoto), photoAssetKey(secondPhoto));

    await assertSucceeds(setDoc(firstAsset, photoAsset(firstPhoto)));
    await assertSucceeds(setDoc(secondAsset, photoAsset(secondPhoto)));
    await assertSucceeds(runTransaction(firstDatabase, async transaction => {
      transaction.update(firstAsset, { state: 'ACTIVE' });
      transaction.set(doc(firstDatabase, 'listings', ownerListingSplit.first.listingId), newListing({
        sellerUid: ownerListingSplit.first.uid, photos: [firstPhoto], imagePaths: [],
      }));
    }));
    await assertSucceeds(runTransaction(secondDatabase, async transaction => {
      transaction.update(secondAsset, { state: 'ACTIVE' });
      transaction.set(doc(secondDatabase, 'listings', ownerListingSplit.second.listingId), newListing({
        sellerUid: ownerListingSplit.second.uid, photos: [secondPhoto], imagePaths: [],
      }));
    }));
    assert.equal((await getDoc(firstAsset)).data().listingId, ownerListingSplit.first.listingId);
    assert.equal((await getDoc(secondAsset)).data().listingId, ownerListingSplit.second.listingId);
  });

  test('Cloudinary references require an asset activated with the listing in one commit', async () => {
    const id = 'atomic-photo-activation';
    const photo = cloudinaryPhoto(id);
    await assertFails(setDoc(ref(sellerA, id), newListing({ photos: [photo], imagePaths: [] })));
    await assertSucceeds(setDoc(assetRef(sellerA, photo), photoAsset(photo)));
    await assertFails(setDoc(ref(sellerA, id), newListing({ photos: [photo], imagePaths: [] })));
    await assertFails(updateDoc(assetRef(sellerA, photo), {
      assetId: '0'.repeat(32), state: 'ACTIVE',
    }));

    await assertSucceeds(runTransaction(sellerA, async transaction => {
      transaction.update(assetRef(sellerA, photo), { state: 'ACTIVE' });
      transaction.set(ref(sellerA, id), newListing({ photos: [photo], imagePaths: [] }));
    }));
    assert.equal((await getDoc(assetRef(sellerA, photo))).data().state, 'ACTIVE');
    assert.deepEqual((await getDoc(ref(anonymous, id))).data().photos, [photo]);
  });

  test('retirement cannot precede unlink and stale references cannot be restored', async () => {
    const id = 'atomic-photo-retirement';
    const photo = cloudinaryPhoto(id);
    await seedPhotoAssets([photo]);
    await assertSucceeds(setDoc(ref(sellerA, id), newListing({ photos: [photo], imagePaths: [] })));

    await assertFails(updateDoc(assetRef(sellerA, photo), { state: 'RETIRED' }));
    await assertSucceeds(updateDoc(ref(sellerA, id), { photos: [], imagePaths: [], updatedAt: serverTimestamp() }));
    assert.equal((await getDoc(assetRef(sellerA, photo))).data().state, 'ACTIVE');
    await assertSucceeds(updateDoc(assetRef(sellerA, photo), { state: 'RETIRED' }));
    await assertFails(updateDoc(assetRef(sellerA, photo), { state: 'ACTIVE' }));
    await assertFails(updateDoc(ref(sellerA, id), { photos: [photo], updatedAt: serverTimestamp() }));

    const deletedId = 'atomic-photo-listing-delete';
    const deletePhoto = cloudinaryPhoto(deletedId, 'b');
    await seedPhotoAssets([deletePhoto]);
    await assertSucceeds(setDoc(ref(sellerA, deletedId), newListing({ photos: [deletePhoto], imagePaths: [] })));
    await assertSucceeds(deleteDoc(ref(sellerA, deletedId)));
    assert.equal((await getDoc(assetRef(sellerA, deletePhoto))).data().state, 'ACTIVE');
    await assertSucceeds(updateDoc(assetRef(sellerA, deletePhoto), { state: 'RETIRED' }));
    assert.equal((await getDoc(ref(sellerA, deletedId))).exists(), false);
  });

  test('abandoned PENDING assets require a seven-day grace period before retirement', async () => {
    const freshPhoto = cloudinaryPhoto('fresh-pending-asset');
    await assertSucceeds(setDoc(assetRef(sellerA, freshPhoto), photoAsset(freshPhoto)));
    await assertFails(updateDoc(assetRef(sellerA, freshPhoto), { state: 'RETIRED' }));
    await assertFails(updateDoc(assetRef(sellerA, freshPhoto), { state: 'DELETED' }));

    const recentPhoto = cloudinaryPhoto('recent-pending-asset');
    await seedPhotoAssets([recentPhoto], 'PENDING', Timestamp.fromMillis(Date.now() - 6 * 86400000));
    await assertFails(updateDoc(assetRef(sellerA, recentPhoto), { state: 'RETIRED' }));

    const oldPhoto = cloudinaryPhoto('old-pending-asset');
    await seedPhotoAssets([oldPhoto], 'PENDING', Timestamp.fromMillis(Date.now() - 8 * 86400000));
    await assertSucceeds(updateDoc(assetRef(sellerA, oldPhoto), { state: 'RETIRED' }));
    await assertFails(setDoc(ref(sellerA, 'old-pending-asset'), newListing({ photos: [oldPhoto] })));
  });

  test('cleanup completion is terminal and never permits registry deletion or republishing', async () => {
    const photo = cloudinaryPhoto('completed-cleanup');
    await seedPhotoAssets([photo], 'RETIRED');
    await assertFails(updateDoc(assetRef(sellerB, photo), { state: 'DELETED' }));
    await assertFails(updateDoc(assetRef(anonymous, photo), { state: 'DELETED' }));
    await assertSucceeds(updateDoc(assetRef(sellerA, photo), { state: 'DELETED' }));
    for (const state of ['PENDING', 'ACTIVE', 'RETIRED', 'DELETED']) {
      await assertFails(updateDoc(assetRef(sellerA, photo), { state }));
    }
    await assertFails(deleteDoc(assetRef(sellerA, photo)));
    await assertFails(setDoc(ref(sellerA, 'completed-cleanup'), newListing({ photos: [photo] })));

    const activePhoto = cloudinaryPhoto('active-cannot-skip-retirement');
    await seedPhotoAssets([activePhoto]);
    await assertFails(updateDoc(assetRef(sellerA, activePhoto), { state: 'DELETED' }));
  });

  test('a five-photo Cloudinary gallery activates and retires within Rules access limits', async () => {
    const id = 'five-photo-atomic-lifecycle';
    const photos = ['a', 'b', 'c', 'd', 'e'].map(hash => cloudinaryPhoto(id, hash));
    const replacements = ['f', '1', '2', '3', '4'].map(hash => cloudinaryPhoto(id, hash));
    await seedPhotoAssets(photos, 'PENDING');
    await assertSucceeds(runTransaction(sellerA, async transaction => {
      for (const photo of photos) transaction.update(assetRef(sellerA, photo), { state: 'ACTIVE' });
      transaction.set(ref(sellerA, id), newListing({ photos, imagePaths: [] }));
    }));
    await seedPhotoAssets(replacements, 'PENDING');
    await assertSucceeds(runTransaction(sellerA, async transaction => {
      for (const photo of photos) transaction.update(assetRef(sellerA, photo), { state: 'RETIRED' });
      for (const photo of replacements) transaction.update(assetRef(sellerA, photo), { state: 'ACTIVE' });
      transaction.update(ref(sellerA, id), {
        photos: replacements, title: 'Bộ ảnh vừa thay mới', sellerName: 'Người bán cập nhật',
        description: 'Nội dung mới cùng bộ ảnh mới', priceAmount: 990000, priceText: '990.000 đ',
        location: 'Đà Nẵng', status: 'SOLD', postType: 'TANG_DO', subStatus: 'Đã tặng',
        updatedAt: serverTimestamp(),
      });
    }));
    assert.deepEqual((await getDoc(ref(sellerA, id))).data().photos, replacements);
    await assertSucceeds(runTransaction(sellerA, async transaction => {
      for (const photo of replacements) transaction.update(assetRef(sellerA, photo), { state: 'RETIRED' });
      transaction.update(ref(sellerA, id), { photos: [], imagePaths: [], updatedAt: serverTimestamp() });
    }));
    assert.deepEqual((await getDoc(ref(sellerA, id))).data().photos, []);
  });

  test('photo arrays reject duplicates, more than five entries and wrong element types', async () => {
    const id = 'invalid-gallery';
    const path = imagePath(id);
    for (const imagePaths of [
      [path, path], ['a', 'b', 'c', 'd', 'e', 'f'].map((hash) => imagePath(id, hash)),
      null, path, {}, [null], [1], [{}], [true],
    ]) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ imagePaths })));
    }
  });

  test('photo references cannot use another seller or listing namespace', async () => {
    const id = 'own-gallery';
    for (const path of [imagePath(id, 'a', 'seller-b'), imagePath('another-listing')]) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ imagePaths: [path] })));
    }
  });

  test('device URIs, remote URLs, traversal and malformed photo names are denied', async () => {
    const id = 'own-gallery';
    const prefix = `listing-images/seller-a/${id}/`;
    for (const path of [
      'file:///private/photo.jpg', 'content://media/1', 'https://example.com/photo.jpg',
      `${prefix}../${'a'.repeat(64)}.jpg`, `${prefix}${'a'.repeat(63)}.jpg`,
      `${prefix}${'A'.repeat(64)}.jpg`, `${prefix}${'a'.repeat(64)}xjpg`,
      `${prefix}${'a'.repeat(64)}.png`, `${prefix}${'a'.repeat(64)}.jpg?alt=media`,
      `listing-images/seller-a/${id}%2Fother/${'a'.repeat(64)}.jpg`,
    ]) {
      await assertFails(setDoc(ref(sellerA, id), newListing({ imagePaths: [path] })));
    }
  });

  test('unsafe namespace identifiers cannot become regular-expression path wildcards', async () => {
    const id = 'literal-.*';
    await assertFails(setDoc(ref(sellerA, id), newListing({ imagePaths: [imagePath(id)] })));
    await assertFails(setDoc(ref(sellerA, id), newListing({ imagePaths: [imagePath('literal-other')] })));
  });

  test('the owner can add reorder and explicitly clear photos on a legacy listing', async () => {
    const paths = [imagePath('active-a', 'a'), imagePath('active-a', 'b')];
    await assertSucceeds(updateDoc(ref(sellerA), { imagePaths: paths, updatedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(ref(sellerA), {
      imagePaths: [...paths].reverse(), updatedAt: serverTimestamp(),
    }));
    assert.deepEqual((await getDoc(ref(anonymous))).data().imagePaths, [...paths].reverse());
    await assertSucceeds(updateDoc(ref(sellerA), { imagePaths: [], updatedAt: serverTimestamp() }));
    assert.deepEqual((await getDoc(ref(anonymous))).data().imagePaths, []);
  });

  test('photo edits still require ownership correct namespace and fresh timestamps', async () => {
    await assertFails(updateDoc(ref(sellerB), { imagePaths: [], updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref(anonymous), { imagePaths: [], updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref(sellerA), {
      imagePaths: [imagePath('active-a', 'a', 'seller-b')], updatedAt: serverTimestamp(),
    }));
    await assertFails(updateDoc(ref(sellerA), {
      imagePaths: [imagePath('active-a', 'a'), 'file:///private/photo.jpg'], updatedAt: serverTimestamp(),
    }));
    await assertFails(updateDoc(ref(sellerA), { imagePaths: [imagePath('active-a')] }));
  });

  test('new listings must be active rather than sold or an arbitrary status', async () => {
    for (const status of ['SOLD', 'DRAFT', '', 1]) {
      await assertFails(setDoc(ref(sellerA, 'invalid-status'), newListing({ status })));
    }
  });

  test('client-selected creation and update timestamps are rejected', async () => {
    await assertFails(setDoc(ref(sellerA, 'old-created'), newListing({ createdAt: seededAt })));
    await assertFails(setDoc(ref(sellerA, 'old-updated'), newListing({ updatedAt: seededAt })));
    await assertFails(setDoc(ref(sellerA, 'wrong-created'), newListing({ createdAt: 'now' })));
  });

  test('text fields reject empty required values, oversized content and wrong types', async () => {
    const invalidFields = [
      { title: '' }, { title: 'x'.repeat(121) }, { title: 123 },
      { description: 'x'.repeat(2001) }, { description: [] },
      { sellerName: 'x'.repeat(81) }, { sellerName: true },
      { priceText: 'x'.repeat(41) }, { priceText: 1250000 },
      { location: '' }, { location: 'x'.repeat(161) }, { location: {} },
    ];
    for (const fields of invalidFields) {
      await assertFails(setDoc(ref(sellerA, 'invalid-text'), newListing(fields)));
    }
  });

  test('price amounts must be integers within the supported nonnegative range', async () => {
    for (const priceAmount of [-1, 1.5, '1250000', 100000000001, null]) {
      await assertFails(setDoc(ref(sellerA, 'invalid-price'), newListing({ priceAmount })));
    }
  });

  test('the maximum supported field lengths and zero price are accepted', async () => {
    await assertSucceeds(setDoc(ref(sellerA, 'boundary-values'), newListing({
      sellerName: 'x'.repeat(80), title: 'x'.repeat(120), description: 'x'.repeat(2000),
      location: 'x'.repeat(160), priceText: 'x'.repeat(40), priceAmount: 0,
    })));
    await assertSucceeds(setDoc(ref(sellerA, 'maximum-price'), newListing({ priceAmount: 100000000000 })));
  });

  test('the owner can edit all supported public content fields', async () => {
    await assertSucceeds(updateDoc(ref(sellerA), {
      sellerName: 'Tên mới', title: 'Tiêu đề mới', description: 'Nội dung đã cập nhật',
      priceAmount: 900000, priceText: '900.000 đ', location: 'Đà Nẵng', updatedAt: serverTimestamp(),
    }));
    const snapshot = await getDoc(ref(sellerA));
    assert.equal(snapshot.data().title, 'Tiêu đề mới');
    assert(snapshot.data().createdAt.isEqual(seededAt));
  });

  test('the owner can mark their listing sold and remove it from the public feed', async () => {
    await assertSucceeds(updateDoc(ref(sellerA), { status: 'SOLD', updatedAt: serverTimestamp() }));
    await assertFails(getDoc(ref(anonymous)));
    const feed = query(collection(anonymous, 'listings'), where('status', '==', 'ACTIVE'));
    assert.deepEqual((await getDocs(feed)).docs.map((item) => item.id), ['active-b']);
  });

  test('a different seller cannot edit or mark another seller’s listing sold', async () => {
    await assertFails(updateDoc(ref(sellerB), { title: 'Hijacked', updatedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref(sellerB), { status: 'SOLD', updatedAt: serverTimestamp() }));
  });

  test('an anonymous visitor cannot edit a public listing', async () => {
    await assertFails(updateDoc(ref(anonymous), { title: 'Hijacked', updatedAt: serverTimestamp() }));
  });

  test('the owner cannot transfer their listing to a different UID', async () => {
    await assertFails(updateDoc(ref(sellerA), { sellerUid: 'seller-b', updatedAt: serverTimestamp() }));
  });

  test('the owner cannot reset the original creation timestamp', async () => {
    await assertFails(updateDoc(ref(sellerA), { createdAt: serverTimestamp(), updatedAt: serverTimestamp() }));
  });

  test('updates must carry a fresh server update timestamp', async () => {
    await assertFails(updateDoc(ref(sellerA), { title: 'Missing update time' }));
    await assertFails(updateDoc(ref(sellerA), { title: 'Old update time', updatedAt: seededAt }));
  });

  test('the owner cannot add private contact, device image or unknown data during updates', async () => {
    for (const fields of [{ contactPhone: '0900000000' }, { imageUris: ['file:///photo.jpg'] }, { privileged: true }]) {
      await assertFails(updateDoc(ref(sellerA), { ...fields, updatedAt: serverTimestamp() }));
    }
  });

  test('updates still validate public field values and required fields', async () => {
    for (const fields of [
      { title: '' }, { status: 'DELETED' }, { priceAmount: -1 },
      { location: 'x'.repeat(161) }, { description: deleteField() },
    ]) {
      await assertFails(updateDoc(ref(sellerA), { ...fields, updatedAt: serverTimestamp() }));
    }
  });

  test('the owner can delete their active or sold listings', async () => {
    await assertSucceeds(deleteDoc(ref(sellerA)));
    await assertSucceeds(deleteDoc(ref(sellerA, 'sold-a')));
    assert.equal((await getDoc(ref(sellerA))).exists(), false);
  });

  test('a different seller cannot delete another seller’s active or sold listings', async () => {
    await assertFails(deleteDoc(ref(sellerB)));
    await assertFails(deleteDoc(ref(sellerB, 'sold-a')));
  });

  test('an anonymous visitor cannot delete a public listing', async () => {
    await assertFails(deleteDoc(ref(anonymous)));
  });

  test('a stable draft ID supports transaction create and a no-write retry', async () => {
    const listingRef = ref(sellerA, 'stable-draft-id');
    const createdId = await assertSucceeds(runTransaction(sellerA, async (transaction) => {
      const existing = await transaction.get(listingRef);
      assert.equal(existing.exists(), false);
      transaction.set(listingRef, newListing());
      return listingRef.id;
    }));
    const createdAt = (await getDoc(listingRef)).data().createdAt;
    const retriedId = await assertSucceeds(runTransaction(sellerA, async (transaction) => {
      const existing = await transaction.get(listingRef);
      assert.equal(existing.data().sellerUid, 'seller-a');
      return listingRef.id;
    }));
    assert.equal(createdId, retriedId);
    assert((await getDoc(listingRef)).data().createdAt.isEqual(createdAt));
    const owned = query(collection(sellerA, 'listings'), where('sellerUid', '==', 'seller-a'));
    assert.equal((await getDocs(owned)).docs.filter((item) => item.id === createdId).length, 1);
  });

  test('a retry transaction can save changed content without resetting createdAt', async () => {
    await assertSucceeds(runTransaction(sellerA, async (transaction) => {
      const existing = await transaction.get(ref(sellerA));
      assert.equal(existing.data().sellerUid, 'seller-a');
      transaction.update(ref(sellerA), { title: 'Updated draft retry', updatedAt: serverTimestamp() });
    }));
    const snapshot = await getDoc(ref(sellerA));
    assert.equal(snapshot.data().title, 'Updated draft retry');
    assert(snapshot.data().createdAt.isEqual(seededAt));
  });

  test('a transaction cannot overwrite another seller’s document', async () => {
    await assertFails(runTransaction(sellerB, async (transaction) => {
      await transaction.get(ref(sellerB));
      transaction.set(ref(sellerB), newListing({ sellerUid: 'seller-b' }));
    }));
    assert.equal((await getDoc(ref(sellerA))).data().sellerUid, 'seller-a');
  });

  test('rewriting an existing draft as a new document cannot reset its timestamp', async () => {
    await assertFails(runTransaction(sellerA, async (transaction) => {
      await transaction.get(ref(sellerA));
      transaction.set(ref(sellerA), newListing());
    }));
  });

  test('all five community post types and room subStatus values can be published and edited by owner', async () => {
    for (const postType of ['DO_CU', 'THAT_LAC', 'NHAT_DUOC', 'NHA_TRO', 'TANG_DO']) {
      const id = `pillar-${postType.toLowerCase()}`;
      const subStatus = postType === 'NHA_TRO' ? 'Tìm ở ghép' : '';
      await assertSucceeds(setDoc(ref(sellerA, id), newListing({ postType, subStatus })));
      const created = await getDoc(ref(anonymous, id));
      assert.equal(created.data().postType, postType);
      assert.equal(created.data().subStatus, subStatus);
    }

    await assertSucceeds(updateDoc(ref(sellerA, 'pillar-nha_tro'), {
      postType: 'DO_CU',
      subStatus: '',
      updatedAt: serverTimestamp(),
    }));
    const updated = await getDoc(ref(anonymous, 'pillar-nha_tro'));
    assert.equal(updated.data().postType, 'DO_CU');
    assert.equal(updated.data().subStatus, '');

    await assertFails(updateDoc(ref(sellerB, 'pillar-nha_tro'), {
      postType: 'THAT_LAC',
      updatedAt: serverTimestamp(),
    }));
  });

  test('unsupported postType and oversized or non-string subStatus are denied on create and update', async () => {
    for (const postType of ['DICH_VU', 'ADMIN', '', 123, null]) {
      await assertFails(setDoc(ref(sellerA, 'bad-type'), newListing({ postType })));
      await assertFails(updateDoc(ref(sellerA), { postType, updatedAt: serverTimestamp() }));
    }
    for (const subStatus of ['x'.repeat(41), 123, null]) {
      await assertFails(setDoc(ref(sellerA, 'bad-sub'), newListing({ postType: 'NHA_TRO', subStatus })));
      await assertFails(updateDoc(ref(sellerA), { subStatus, updatedAt: serverTimestamp() }));
    }
  });
});
