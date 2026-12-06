import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDoc, getDocs, setDoc, setLogLevel, updateDoc } from 'firebase/firestore';

// Test the production quarantine on a fixed demo project and explicit local emulator only.
const endpoint = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(process.env.FIRESTORE_EMULATOR_HOST ?? '');
assert.ok(endpoint && Number(endpoint[2]) > 0 && Number(endpoint[2]) <= 65535,
  'FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port.');
const rules = await readFile(new URL('../../firestore.production.rules', import.meta.url), 'utf8');
assert.ok(rules.includes('loopi/campusshare-bfa0b/listing-images/'));
assert.ok(!rules.includes('loopi/loopi-staging/listing-images/'));
const legacyCollections = ['users', 'posts', 'conversations', 'notifications', 'reviews'];
const value = { ownerUid: 'legacy-a', sellerUid: 'legacy-a', userId: 'legacy-a',
  recipientUid: 'legacy-a', participants: ['legacy-a', 'legacy-b'], text: 'Preserved legacy data' };
let environment, owner, other, anonymous;

describe('Loopi production unused legacy collections are quarantined without deleting data', { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({ projectId: 'demo-loopi-rules',
      firestore: { host: endpoint[1] === '[::1]' ? '::1' : endpoint[1], port: Number(endpoint[2]), rules } });
    owner = environment.authenticatedContext('legacy-a').firestore();
    other = environment.authenticatedContext('legacy-b').firestore();
    anonymous = environment.unauthenticatedContext().firestore();
  });
  beforeEach(async () => {
    await environment.clearFirestore();
    await environment.withSecurityRulesDisabled(async context => {
      for (const name of legacyCollections) {
        await setDoc(doc(context.firestore(), name, 'legacy-a'), value);
        await setDoc(doc(context.firestore(), name, 'legacy-a', 'messages', 'preserved'), value);
      }
    });
  });
  after(async () => { if (environment) await environment.cleanup(); });

  for (const name of legacyCollections) {
    test(name + ': authenticated claimed owners other users and visitors cannot read or list', async () => {
      for (const database of [owner, other, anonymous]) {
        await assertFails(getDoc(doc(database, name, 'legacy-a')));
        await assertFails(getDocs(collection(database, name)));
      }
    });
    test(name + ': all client creates updates and deletes are denied even with owner-like fields', async () => {
      for (const database of [owner, other, anonymous]) {
        await assertFails(setDoc(doc(database, name, 'new-fixture'), value));
        await assertFails(updateDoc(doc(database, name, 'legacy-a'), { text: 'Changed' }));
        await assertFails(deleteDoc(doc(database, name, 'legacy-a')));
      }
    });
    test(name + ': recursive subcollections have no client access', async () => {
      for (const database of [owner, other, anonymous]) {
        const nested = doc(database, name, 'legacy-a', 'messages', 'preserved');
        await assertFails(getDoc(nested));
        await assertFails(getDocs(collection(database, name, 'legacy-a', 'messages')));
        await assertFails(setDoc(doc(database, name, 'legacy-a', 'messages', 'new'), value));
        await assertFails(updateDoc(nested, { text: 'Changed' }));
        await assertFails(deleteDoc(nested));
      }
    });
  }

  test('the quarantine retains existing records for trusted migration or administrative review', async () => {
    await environment.withSecurityRulesDisabled(async context => {
      for (const name of legacyCollections) {
        assert.deepEqual((await getDoc(doc(context.firestore(), name, 'legacy-a'))).data(), value);
        assert.deepEqual((await getDoc(doc(context.firestore(), name, 'legacy-a', 'messages', 'preserved'))).data(), value);
      }
    });
  });

  test('unknown collection and unrelated nested paths remain denied', async () => {
    await assertFails(setDoc(doc(owner, 'unreviewed', 'fixture'), value));
    await assertFails(setDoc(doc(owner, 'photoAssets', 'fixture', 'unreviewed', 'nested'), value));
    await assertFails(setDoc(doc(owner, 'chatRooms', 'fixture', 'unreviewed', 'nested'), value));
  });
});
