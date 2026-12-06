import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import {
  Timestamp, collection, deleteDoc, deleteField, doc, documentId, getDoc, getDocs,
  query, serverTimestamp, setDoc, setLogLevel, updateDoc, where,
} from 'firebase/firestore';

// This suite must never use a configured application's Firebase endpoint.
const PROJECT_ID = 'demo-loopi-rules';
const address = process.env.FIRESTORE_EMULATOR_HOST ?? '';
const endpoint = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(address);
if (!endpoint || Number(endpoint[2]) < 1 || Number(endpoint[2]) > 65535) {
  throw new Error('FIRESTORE_EMULATOR_HOST must be loopback host:port. Run npm run test:firestore.');
}
const host = endpoint[1] === '[::1]' ? '::1' : endpoint[1];
const rulesFile = process.env.LOOPI_PROFILE_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(rulesFile));
const rules = await readFile(new URL('../../' + rulesFile, import.meta.url), 'utf8');
const seededAt = Timestamp.fromMillis(Date.UTC(2026, 0, 1));
let environment;
let owner;
let other;
let newOwner;
let anonymous;

function profile(overrides = {}) {
  return {
    displayName: 'Nguyễn Minh An',
    contactEmail: 'an@example.com',
    phone: '0901234567',
    address: 'Quận 3',
    city: 'TP.HCM',
    revision: 1,
    createdAt: seededAt,
    updatedAt: seededAt,
    ...overrides,
  };
}

function freshProfile(overrides = {}) {
  return profile({ createdAt: serverTimestamp(), updatedAt: serverTimestamp(), ...overrides });
}

function ref(database, uid = 'profile-a') {
  return doc(database, 'userProfiles', uid);
}

function changed(overrides = {}) {
  return { revision: 2, updatedAt: serverTimestamp(), ...overrides };
}

describe('Loopi private profile Security Rules (local emulator only)', { concurrency: false }, () => {
  before(async () => {
    setLogLevel('silent');
    environment = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host, port: Number(endpoint[2]), rules },
    });
    owner = environment.authenticatedContext('profile-a').firestore();
    other = environment.authenticatedContext('profile-b').firestore();
    newOwner = environment.authenticatedContext('profile-new').firestore();
    anonymous = environment.unauthenticatedContext().firestore();
  });

  beforeEach(async () => {
    await environment.clearFirestore();
    await environment.withSecurityRulesDisabled(async (context) => {
      await Promise.all([
        setDoc(ref(context.firestore()), profile()),
        setDoc(ref(context.firestore(), 'profile-b'), profile({ displayName: 'Bình' })),
      ]);
    });
  });

  after(async () => {
    if (environment) await environment.cleanup();
  });

  test('an owner can read only their own profile including an absent initial profile', async () => {
    assert.equal((await assertSucceeds(getDoc(ref(owner)))).data().phone, '0901234567');
    assert.equal((await assertSucceeds(getDoc(ref(newOwner, 'profile-new')))).exists(), false);
  });

  test('an anonymous client cannot read an existing or missing profile', async () => {
    await assertFails(getDoc(ref(anonymous)));
    await assertFails(getDoc(ref(anonymous, 'missing-profile')));
  });

  test('another account cannot read an existing or missing private profile', async () => {
    await assertFails(getDoc(ref(other)));
    await assertFails(getDoc(ref(other, 'profile-new')));
  });

  test('collection listing is denied even when restricted to the owner document ID', async () => {
    for (const database of [owner, other, anonymous]) {
      await assertFails(getDocs(collection(database, 'userProfiles')));
    }
    await assertFails(getDocs(query(collection(owner, 'userProfiles'), where(documentId(), '==', 'profile-a'))));
  });

  test('the owner can create a profile with server timestamps and revision one', async () => {
    const target = ref(newOwner, 'profile-new');
    await assertSucceeds(setDoc(target, freshProfile()));
    const data = (await getDoc(target)).data();
    assert.equal(data.revision, 1);
    assert.equal(Object.keys(data).length, 8);
    assert(data.createdAt instanceof Timestamp);
    assert(data.createdAt.isEqual(data.updatedAt));
  });

  test('anonymous clients cannot create profiles', async () => {
    await assertFails(setDoc(ref(anonymous, 'profile-new'), freshProfile()));
  });

  test('an account cannot create a profile under another UID', async () => {
    await assertFails(setDoc(ref(owner, 'profile-new'), freshProfile()));
    await assertFails(setDoc(ref(other, 'profile-new'), freshProfile()));
  });

  test('new profiles must start with integer revision one', async () => {
    for (const revision of [0, -1, 2, 1.5, '1', null]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile({ revision })));
    }
  });

  test('new profiles reject client-selected or invalid timestamps', async () => {
    for (const fields of [
      { createdAt: seededAt }, { updatedAt: seededAt },
      { createdAt: 'now' }, { updatedAt: 0 },
    ]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile(fields)));
    }
  });

  test('all eight profile fields are required', async () => {
    for (const key of Object.keys(freshProfile())) {
      const data = freshProfile();
      delete data[key];
      await assertFails(setDoc(ref(newOwner, 'profile-new'), data));
    }
  });

  test('UID, password, device avatar, roles and verification fields are rejected', async () => {
    for (const [key, value] of Object.entries({
      uid: 'profile-new', password: 'secret', avatarUri: 'file:///private/avatar.jpg',
      avatarUrl: 'https://example.com/photo.jpg', roles: ['admin'], emailVerified: true,
    })) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile({ [key]: value })));
    }
  });

  test('display names reject empty, whitespace-only, oversized and non-string values', async () => {
    for (const displayName of ['', '   ', '\t\r\n', 'x'.repeat(81), 123, null]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile({ displayName })));
    }
  });

  test('contact email requires a valid optional address within its length limit', async () => {
    for (const contactEmail of [
      'missing-at', 'a@example', 'a@@example.com', 'a b@example.com', 'a@example.com\n',
      `${'a'.repeat(243)}@example.com`, 123, null,
    ]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile({ contactEmail })));
    }
  });

  test('phone numbers accept only normalized ASCII digits of supported length', async () => {
    for (const phone of ['12345678', '123456789012', '+84901234567', '090 123 4567',
      'abcdefghij', '０９０１２３４５６７', ' '.repeat(33), 901234567, null]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile({ phone })));
    }
  });

  test('address and city require strings within the allowed lengths', async () => {
    for (const fields of [{ address: 'x'.repeat(301) }, { city: 'x'.repeat(161) },
      { address: {} }, { city: [] }, { address: null }, { city: false }]) {
      await assertFails(setDoc(ref(newOwner, 'profile-new'), freshProfile(fields)));
    }
  });

  test('the maximum supported text lengths and nine to eleven digit phones are accepted', async () => {
    const target = ref(newOwner, 'profile-new');
    await assertSucceeds(setDoc(target, freshProfile({
      displayName: 'x'.repeat(80), contactEmail: `${'a'.repeat(242)}@example.com`,
      address: 'x'.repeat(300), city: 'x'.repeat(160), phone: '123456789',
    })));
    await assertSucceeds(updateDoc(target, changed({ phone: '1234567890' })));
    await assertSucceeds(updateDoc(target, changed({ phone: '12345678901', revision: 3 })));
  });

  test('optional contact fields may be empty without preventing profile creation', async () => {
    await assertSucceeds(setDoc(ref(newOwner, 'profile-new'), freshProfile({
      contactEmail: '', phone: '', address: '', city: '',
    })));
  });

  test('the owner can edit contact details and advance the revision without resetting creation time', async () => {
    await assertSucceeds(updateDoc(ref(owner), changed({
      displayName: 'An mới', contactEmail: 'new@example.com', phone: '0912345678',
      address: 'Hải Châu', city: 'Đà Nẵng',
    })));
    const data = (await getDoc(ref(owner))).data();
    assert.equal(data.displayName, 'An mới');
    assert.equal(data.revision, 2);
    assert(data.createdAt.isEqual(seededAt));
    assert(!data.updatedAt.isEqual(seededAt));
  });

  test('anonymous and other accounts cannot edit or replace another profile', async () => {
    for (const database of [anonymous, other]) {
      await assertFails(updateDoc(ref(database), changed({ displayName: 'Hijacked' })));
      await assertFails(setDoc(ref(database), freshProfile({ revision: 2 })));
    }
  });

  test('updates require the next integer revision and cannot skip, reuse or remove it', async () => {
    for (const revision of [0, 1, 3, 2.5, '2', null, deleteField()]) {
      await assertFails(updateDoc(ref(owner), changed({ revision })));
    }
    await assertFails(updateDoc(ref(owner), { displayName: 'No revision', updatedAt: serverTimestamp() }));
  });

  test('creation time is immutable even when replacing the whole profile', async () => {
    await assertFails(updateDoc(ref(owner), changed({ createdAt: serverTimestamp() })));
    await assertFails(setDoc(ref(owner), freshProfile({ revision: 2 })));
  });

  test('updates require a fresh server timestamp', async () => {
    await assertFails(updateDoc(ref(owner), { displayName: 'Missing timestamp', revision: 2 }));
    await assertFails(updateDoc(ref(owner), changed({ updatedAt: seededAt })));
    await assertFails(updateDoc(ref(owner), changed({ updatedAt: 'now' })));
  });

  test('updates cannot remove required fields or add fields outside the schema', async () => {
    for (const key of ['displayName', 'contactEmail', 'phone', 'address', 'city', 'createdAt', 'updatedAt']) {
      await assertFails(updateDoc(ref(owner), changed({ [key]: deleteField() })));
    }
    for (const fields of [{ uid: 'profile-b' }, { password: 'secret' },
      { avatarUri: 'content://photo' }, { roles: ['admin'] }, { emailVerified: true }]) {
      await assertFails(updateDoc(ref(owner), changed(fields)));
    }
  });

  test('field validation still applies when updating an existing profile', async () => {
    for (const fields of [{ displayName: '   ' }, { contactEmail: 'invalid' },
      { phone: '123' }, { address: 'x'.repeat(301) }, { city: 'x'.repeat(161) }]) {
      await assertFails(updateDoc(ref(owner), changed(fields)));
    }
  });

  test('a stale second edit cannot silently overwrite a newer revision', async () => {
    const secondDevice = environment.authenticatedContext('profile-a').firestore();
    const initialRevision = (await getDoc(ref(secondDevice))).data().revision;
    await assertSucceeds(updateDoc(ref(owner), changed({ displayName: 'First device saved' })));
    await assertFails(updateDoc(ref(secondDevice), changed({
      displayName: 'Stale second device', revision: initialRevision + 1,
    })));
    assert.equal((await getDoc(ref(owner))).data().displayName, 'First device saved');
  });

  test('clients cannot delete private profiles including their own', async () => {
    for (const database of [owner, other, anonymous]) await assertFails(deleteDoc(ref(database)));
    assert.equal((await getDoc(ref(owner))).exists(), true);
  });

  test('profile ownership does not grant access to arbitrary nested collections', async () => {
    const nested = doc(owner, 'userProfiles', 'profile-a', 'roles', 'admin');
    await assertFails(setDoc(nested, { admin: true }));
    await assertFails(getDoc(nested));
  });
});
