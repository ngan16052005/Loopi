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
  doc,
  getDoc,
  getDocs,
  runTransaction,
  serverTimestamp,
  setDoc,
  setLogLevel,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';

const PROJECT_ID = 'demo-loopi-rules';
const emulatorAddress = process.env.FIRESTORE_EMULATOR_HOST ?? '';
const emulatorMatch = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(emulatorAddress);
if (!emulatorMatch || Number(emulatorMatch[2]) < 1 || Number(emulatorMatch[2]) > 65535) {
  throw new Error('FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port.');
}
const emulatorHost = emulatorMatch[1] === '[::1]' ? '::1' : emulatorMatch[1];
const emulatorPort = Number(emulatorMatch[2]);
const listingRulesFile = process.env.LOOPI_LISTING_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(listingRulesFile));
const rules = await readFile(new URL('../../' + listingRulesFile, import.meta.url), 'utf8');
const seededAt = Timestamp.fromMillis(Date.UTC(2026, 0, 1));

let environment;
let sellerDb;
let buyerDb;
let rosterAdminDb;
let claimAdminDb;
let anonDb;

function sampleListing(overrides = {}) {
  return {
    sellerUid: 'seller-a',
    sellerName: 'Anh Tuấn',
    title: 'Máy ảnh Nikon D7200',
    description: 'Máy còn hoạt động tốt.',
    priceAmount: 6500000,
    priceText: '6.500.000 đ',
    location: 'Đống Đa, Hà Nội',
    status: 'ACTIVE',
    postType: 'DO_CU',
    subStatus: '',
    createdAt: seededAt,
    updatedAt: seededAt,
    ...overrides,
  };
}

function validReport(overrides = {}) {
  return {
    targetType: 'LISTING',
    targetId: 'item-1',
    listingId: 'item-1',
    listingTitle: 'Máy ảnh Nikon D7200',
    sellerUid: 'seller-a',
    sellerName: 'Anh Tuấn',
    reporterUid: 'buyer-a',
    reason: 'Yêu cầu chuyển khoản đặt cọc đáng ngờ',
    status: 'OPEN',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    ...overrides,
  };
}

describe(`Admin & UGC Moderation Rules (${listingRulesFile})`, () => {
  before(async () => {
    setLogLevel('error');
    environment = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: emulatorHost, port: emulatorPort, rules },
    });
    sellerDb = environment.authenticatedContext('seller-a').firestore();
    buyerDb = environment.authenticatedContext('buyer-a').firestore();
    rosterAdminDb = environment.authenticatedContext('admin-roster').firestore();
    claimAdminDb = environment.authenticatedContext('admin-claim', { admin: true }).firestore();
    anonDb = environment.unauthenticatedContext().firestore();
  });

  after(async () => {
    await environment?.cleanup();
  });

  beforeEach(async () => {
    await environment.clearFirestore();
    await environment.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      await setDoc(doc(db, 'admins', 'admin-roster'), { role: 'ADMIN', grantedAt: seededAt });
      await setDoc(doc(db, 'listings', 'item-1'), sampleListing());
      await setDoc(doc(db, 'listings', 'sold-1'), sampleListing({ status: 'SOLD' }));
    });
  });

  test('admins roster allows self-check only and blocks enumeration or self-promotion', async () => {
    const ownSnap = await assertSucceeds(getDoc(doc(rosterAdminDb, 'admins', 'admin-roster')));
    assert.equal(ownSnap.exists(), true);

    const nonAdminOwnSnap = await assertSucceeds(getDoc(doc(buyerDb, 'admins', 'buyer-a')));
    assert.equal(nonAdminOwnSnap.exists(), false);

    await assertFails(getDoc(doc(buyerDb, 'admins', 'admin-roster')));
    await assertFails(getDocs(collection(rosterAdminDb, 'admins')));
    await assertFails(setDoc(doc(buyerDb, 'admins', 'buyer-a'), { role: 'ADMIN' }));
    await assertFails(deleteDoc(doc(rosterAdminDb, 'admins', 'admin-roster')));
  });

  test('buyer creates deterministic OPEN report while spoofing, self-reporting, and listing enumeration fail', async () => {
    const reportRef = doc(buyerDb, 'moderationReports', 'LISTING_item-1_buyer-a');
    const absentSnap = await assertSucceeds(getDoc(reportRef));
    assert.equal(absentSnap.exists(), false);

    await assertSucceeds(setDoc(reportRef, validReport()));
    const createdSnap = await assertSucceeds(getDoc(reportRef));
    assert.equal(createdSnap.exists(), true);

    // Duplicate overwrite by reporter is rejected
    await assertFails(setDoc(reportRef, validReport({ reason: 'Ghi đè lần 2' })));
    // Non-deterministic ID rejected
    await assertFails(setDoc(doc(buyerDb, 'moderationReports', 'random-id'), validReport()));
    // Self-report rejected
    await assertFails(setDoc(
      doc(sellerDb, 'moderationReports', 'LISTING_item-1_seller-a'),
      validReport({ reporterUid: 'seller-a' })
    ));
    // Non-existent listing rejected
    await assertFails(setDoc(
      doc(buyerDb, 'moderationReports', 'LISTING_missing_buyer-a'),
      validReport({ targetId: 'missing', listingId: 'missing' })
    ));
    // Spoofed sellerUid rejected
    await assertFails(setDoc(
      doc(buyerDb, 'moderationReports', 'LISTING_sold-1_buyer-a'),
      validReport({ targetId: 'sold-1', listingId: 'sold-1', sellerUid: 'someone-else' })
    ));
    // Unauthenticated & non-admin list/read-other rejected
    await assertFails(getDocs(collection(buyerDb, 'moderationReports')));
    await assertFails(getDoc(doc(sellerDb, 'moderationReports', 'LISTING_item-1_buyer-a')));
    await assertFails(getDoc(doc(anonDb, 'moderationReports', 'LISTING_item-1_buyer-a')));
  });

  test('admin (roster or custom claim) lists reports, removes violating listing, and blocks seller self-reopen', async () => {
    await setDoc(doc(buyerDb, 'moderationReports', 'LISTING_item-1_buyer-a'), validReport());

    // Roster admin lists reports and all listings (including SOLD)
    const reportList = await assertSucceeds(getDocs(collection(rosterAdminDb, 'moderationReports')));
    assert.equal(reportList.size, 1);
    const allListings = await assertSucceeds(getDocs(collection(rosterAdminDb, 'listings')));
    assert.equal(allListings.size, 2);

    // Atomic batch: remove listing + resolve report
    const batch = writeBatch(rosterAdminDb);
    batch.update(doc(rosterAdminDb, 'listings', 'item-1'), {
      status: 'REMOVED',
      updatedAt: serverTimestamp(),
    });
    batch.update(doc(rosterAdminDb, 'moderationReports', 'LISTING_item-1_buyer-a'), {
      status: 'RESOLVED',
      resolvedBy: 'admin-roster',
      resolutionAction: 'REMOVED_LISTING',
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(batch.commit());

    // Public reader can no longer read REMOVED listing
    await assertFails(getDoc(doc(buyerDb, 'listings', 'item-1')));

    // Seller CANNOT reopen or edit a REMOVED listing
    await assertFails(updateDoc(doc(sellerDb, 'listings', 'item-1'), {
      status: 'ACTIVE',
      updatedAt: serverTimestamp(),
    }));
    await assertFails(updateDoc(doc(sellerDb, 'listings', 'item-1'), {
      title: 'Đổi tiêu đề lách kiểm duyệt',
      updatedAt: serverTimestamp(),
    }));

    // Custom-claim admin can restore listing back to ACTIVE and cannot delete audit report
    await assertSucceeds(updateDoc(doc(claimAdminDb, 'listings', 'item-1'), {
      status: 'ACTIVE',
      updatedAt: serverTimestamp(),
    }));
    await assertFails(deleteDoc(doc(claimAdminDb, 'moderationReports', 'LISTING_item-1_buyer-a')));

    // Seller can still delete their own REMOVED listing if removed again
    await assertSucceeds(updateDoc(doc(rosterAdminDb, 'listings', 'item-1'), {
      status: 'REMOVED',
      updatedAt: serverTimestamp(),
    }));
    await assertSucceeds(deleteDoc(doc(sellerDb, 'listings', 'item-1')));
  });

  test('automated PENDING_REVIEW protection and 3-report community quarantine', async () => {
    const buyer2Db = environment.authenticatedContext('buyer-2').firestore();
    const buyer3Db = environment.authenticatedContext('buyer-3').firestore();
    await environment.withSecurityRulesDisabled(async (context) => {
      const db = context.firestore();
      await setDoc(doc(db, 'admins', 'admin-roster'), { role: 'ADMIN' });
      await setDoc(doc(db, 'listings', 'item-quarantine'), sampleListing());
    });

    // Helper: buyer reports + atomically increments reportCount
    for (const [idx, [ctxDb, uid]] of [
      [buyerDb, 'buyer-a'],
      [buyer2Db, 'buyer-2'],
      [buyer3Db, 'buyer-3'],
    ].entries()) {
      const nextCount = idx + 1;
      await assertSucceeds(runTransaction(ctxDb, async (tx) => {
        const lRef = doc(ctxDb, 'listings', 'item-quarantine');
        const rRef = doc(ctxDb, 'moderationReports', `LISTING_item-quarantine_${uid}`);
        tx.set(rRef, validReport({
          targetId: 'item-quarantine',
          listingId: 'item-quarantine',
          reporterUid: uid,
        }));
        tx.update(lRef, {
          reportCount: nextCount,
          moderationStatus: nextCount >= 3 ? 'PENDING_REVIEW' : 'APPROVED',
          moderationReason: nextCount >= 3 ? 'Tạm ẩn tự động sau 3 báo cáo từ cộng đồng' : '',
          updatedAt: serverTimestamp(),
        });
      }));
    }

    const quarantined = (await getDoc(doc(sellerDb, 'listings', 'item-quarantine'))).data();
    assert.equal(quarantined.reportCount, 3);
    assert.equal(quarantined.moderationStatus, 'PENDING_REVIEW');

    // Seller CANNOT reset their own moderationStatus back to APPROVED or reset reportCount
    await assertFails(updateDoc(doc(sellerDb, 'listings', 'item-quarantine'), {
      moderationStatus: 'APPROVED',
      updatedAt: serverTimestamp(),
    }));
    await assertFails(updateDoc(doc(sellerDb, 'listings', 'item-quarantine'), {
      reportCount: 0,
      updatedAt: serverTimestamp(),
    }));

    // Admin approves listing cleanly
    await assertSucceeds(updateDoc(doc(rosterAdminDb, 'listings', 'item-quarantine'), {
      status: 'ACTIVE',
      moderationStatus: 'APPROVED',
      moderationReason: '',
      updatedAt: serverTimestamp(),
    }));
  });
});
