import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  doc, getDoc, runTransaction, serverTimestamp, setDoc, setLogLevel, updateDoc,
} from 'firebase/firestore';

const PROJECT_ID = 'demo-loopi-rules';
const address = process.env.FIRESTORE_EMULATOR_HOST ?? '';
const endpoint = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(address);
if (!endpoint) {
  throw new Error('FIRESTORE_EMULATOR_HOST must be loopback host:port. Run npm run test:firestore.');
}
const host = endpoint[1] === '[::1]' ? '::1' : endpoint[1];
const rulesFile = process.env.LOOPI_PROFILE_RULES_FILE ?? 'firestore.rules';
const rules = await readFile(new URL('../../' + rulesFile, import.meta.url), 'utf8');

let environment;
let seller;
let buyer;
let anonymous;

describe('Loopi publicProfiles & seller ratings rules', { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host, port: Number(endpoint[2]), rules },
    });
    seller = environment.authenticatedContext('seller-1').firestore();
    buyer = environment.authenticatedContext('buyer-1').firestore();
    anonymous = environment.unauthenticatedContext().firestore();
  });

  beforeEach(async () => {
    await environment.clearFirestore();
  });

  after(async () => {
    if (environment) await environment.cleanup();
  });

  test('owner creates and updates own public avatar without forging rating counters', async () => {
    const ref = doc(seller, 'publicProfiles', 'seller-1');
    await assertSucceeds(setDoc(ref, {
      uid: 'seller-1',
      displayName: 'Nguyễn Minh An',
      avatarUrl: 'data:image/jpeg;base64,/9j/4AAQSkZJRg==',
      ratingSum: 0,
      ratingCount: 0,
      updatedAt: serverTimestamp(),
    }));

    const publicSnap = await assertSucceeds(getDoc(doc(anonymous, 'publicProfiles', 'seller-1')));
    assert.equal(publicSnap.data().displayName, 'Nguyễn Minh An');

    await assertSucceeds(updateDoc(ref, {
      displayName: 'Minh An Loopi',
      avatarUrl: 'data:image/jpeg;base64,/9j/2wBDAA==',
      updatedAt: serverTimestamp(),
    }));

    // Owner cannot inflate own ratingCount directly.
    await assertFails(updateDoc(ref, {
      ratingSum: 50,
      ratingCount: 10,
      updatedAt: serverTimestamp(),
    }));

    // Rejects arbitrary external URLs or malformed avatar payloads.
    await assertFails(updateDoc(ref, {
      avatarUrl: 'https://evil.example/avatar.jpg',
      updatedAt: serverTimestamp(),
    }));
  });

  test('signed-in buyer can atomically bootstrap or rate another seller once and update rating', async () => {
    const sellerProfileRef = doc(buyer, 'publicProfiles', 'seller-2');
    const ratingRef = doc(buyer, 'publicProfiles', 'seller-2', 'ratings', 'buyer-1');

    await assertSucceeds(runTransaction(buyer, async (tx) => {
      tx.set(sellerProfileRef, {
        uid: 'seller-2',
        displayName: 'Bạn B',
        avatarUrl: '',
        ratingSum: 5,
        ratingCount: 1,
        updatedAt: serverTimestamp(),
      });
      tx.set(ratingRef, {
        raterUid: 'buyer-1',
        raterName: 'Người mua 1',
        score: 5,
        updatedAt: serverTimestamp(),
      });
    }));

    await assertSucceeds(runTransaction(buyer, async (tx) => {
      tx.update(sellerProfileRef, {
        ratingSum: 4,
        ratingCount: 1,
        updatedAt: serverTimestamp(),
      });
      tx.set(ratingRef, {
        raterUid: 'buyer-1',
        raterName: 'Người mua 1',
        score: 4,
        updatedAt: serverTimestamp(),
      });
    }));

    const snap = await getDoc(doc(anonymous, 'publicProfiles', 'seller-2'));
    assert.equal(snap.data().ratingSum, 4);
    assert.equal(snap.data().ratingCount, 1);
  });

  test('seller cannot self-rate or tamper with rating without writing matching rating doc', async () => {
    await assertFails(setDoc(doc(seller, 'publicProfiles', 'seller-1', 'ratings', 'seller-1'), {
      raterUid: 'seller-1',
      raterName: 'Self',
      score: 5,
      updatedAt: serverTimestamp(),
    }));

    await assertFails(setDoc(doc(buyer, 'publicProfiles', 'seller-3'), {
      uid: 'seller-3',
      displayName: 'Fake',
      avatarUrl: '',
      ratingSum: 5,
      ratingCount: 1,
      updatedAt: serverTimestamp(),
    }));
  });
});
