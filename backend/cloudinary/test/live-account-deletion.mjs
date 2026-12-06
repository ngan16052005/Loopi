// Explicit production opt-in; all destructive operations are limited to accounts created by this run.
import assert from 'node:assert/strict';
import { readFile, writeFile, unlink } from 'node:fs/promises';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { createRequire } from 'node:module';

assert.equal(process.env.LOOPI_LIVE_ACCOUNT_DELETION, 'campusshare-bfa0b');
assert.ok(!process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST);
const project = 'campusshare-bfa0b';
const origin = 'https://loopi-photos.loopi-firestore-tests.workers.dev';
const root = new URL('../../../', import.meta.url);
const config = JSON.parse(await readFile(new URL('app/google-services.json', root), 'utf8'));
assert.equal(config.project_info.project_id, project);
const key = config.client.find(c => c.client_info.android_client_info.package_name === 'com.campus.share').api_key[0].current_key;
const runId = `qa-account-delete-${Date.now()}-${randomUUID().slice(0, 8)}`;
const reportUrl = new URL(`.freebuff/${runId}.json`, root);
const recoveryUrl = new URL(`.freebuff/${runId}.recovery.json`, root);
const documentRoot = `projects/${project}/databases/(default)/documents`;
const firestore = `https://firestore.googleapis.com/v1/${documentRoot}`;
const accounts = [];
const assets = [];
const listings = [];
const report = { project, origin, runId, startedAt: new Date().toISOString(), accounts: [], assets, checks: [], phases: [] };

async function request(url, method = 'GET', body, token, extra = {}) {
  const response = await fetch(url, { method, redirect: 'error', signal: AbortSignal.timeout(90_000),
    headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), ...extra }, body });
  const bytes = Buffer.from(await response.arrayBuffer());
  assert.ok(bytes.length <= 256 * 1024, 'Unexpected QA response size.');
  let json = null;
  if (response.headers.get('content-type')?.includes('json')) {
    try { json = JSON.parse(bytes.toString('utf8')); } catch { /* checked by caller */ }
  }
  return { status: response.status, json };
}
const jsonRequest = (url, value, token) => request(url, 'POST', JSON.stringify(value), token, { 'Content-Type': 'application/json' });
function expect(result, status, label) {
  const code = result.json?.error?.code;
  assert.equal(result.status, status, `${label}: HTTP ${result.status}; ${typeof code === 'string' && /^[A-Z_]+$/.test(code) ? code : 'unexpected response'}`);
}
async function save() {
  await writeFile(reportUrl, JSON.stringify(report, null, 2));
  // Disposable-session recovery only, never logged or committed. Removed after successful QA cleanup.
  await writeFile(recoveryUrl, JSON.stringify({ project, runId, accounts, listings, assets }), { mode: 0o600 });
}
async function passed(label) { report.checks.push(label); console.log(`PASS ${label}`); await save(); }
function field(value) {
  if (typeof value === 'string') return { stringValue: value };
  if (typeof value === 'boolean') return { booleanValue: value };
  if (typeof value === 'number') return { integerValue: String(value) };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(field) } };
  return { mapValue: { fields: Object.fromEntries(Object.entries(value).map(([k, v]) => [k, field(v)])) } };
}
const fields = value => Object.fromEntries(Object.entries(value).map(([k, v]) => [k, field(v)]));
function createWrite(path, values, timestamps = []) {
  return { update: { name: `${documentRoot}/${path}`, fields: fields(values) }, currentDocument: { exists: false },
    ...(timestamps.length ? { updateTransforms: timestamps.map(fieldPath => ({ fieldPath, setToServerValue: 'REQUEST_TIME' })) } : {}) };
}
async function commit(account, writes, label) {
  const result = await jsonRequest(`${firestore}:commit`, { writes }, account.token);
  expect(result, 200, label); return result.json;
}
async function createAccount(role) {
  const email = `${runId}-${role}@example.invalid`;
  const password = `${randomBytes(24).toString('base64url')}aA1!`;
  const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${key}`,
    { email, password, returnSecureToken: true });
  expect(result, 200, 'Create disposable QA account');
  assert.match(result.json.localId, /^[A-Za-z0-9_-]{1,128}$/);
  const account = { uid: result.json.localId, email, password, token: result.json.idToken, deleted: false };
  accounts.push(account); report.accounts.push({ uid: account.uid, email }); await save(); return account;
}
async function upload(account, listingId, bytes) {
  const hash = createHash('sha256').update(bytes).digest('hex');
  const publicId = `loopi/${project}/listing-images/${account.uid}/${listingId}/${hash}`;
  const asset = { listingId, publicId, hash, ownerUid: account.uid, uploadAttempted: true };
  listings.push(listingId); assets.push(asset); await save();
  const result = await request(`${origin}/v1/listing-photos/${listingId}/${hash}`, 'POST', bytes, account.token, { 'Content-Type': 'image/jpeg' });
  expect(result, 201, 'Upload real QA image');
  assert.equal(result.json.publicId, publicId); assert.equal(result.json.cloudName, 'py4nfxxx');
  asset.version = result.json.version;
  asset.key = `${account.uid}~${listingId}~${hash}~${asset.version}`;
  asset.cdn = `https://res.cloudinary.com/py4nfxxx/image/upload/v${asset.version}/${publicId}.jpg`;
  await save(); return { photo: result.json, asset };
}
async function queryOwned(account, collectionId, ownerField = 'ownerUid') {
  const result = await jsonRequest(`${firestore}:runQuery`, { structuredQuery: {
    from: [{ collectionId }], where: { fieldFilter: { field: { fieldPath: ownerField }, op: 'EQUAL', value: field(account.uid) } }, limit: 100,
  } }, account.token);
  expect(result, 200, `Query QA ${collectionId}`); return result.json.filter(row => row.document).map(row => row.document);
}
async function prepareDeletion(account, beforeNext) {
  async function reauthenticate() {
    assert.ok(account.email.startsWith(runId) && account.email.endsWith('@example.invalid'));
    const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${key}`,
      { email: account.email, password: account.password, returnSecureToken: true });
    expect(result, 200, 'Reauthenticate disposable QA identity');
    assert.equal(result.json.localId, account.uid); account.token = result.json.idToken; await save();
  }
  await reauthenticate();
  for (let step = 0; step < 80; step++) {
    const result = await jsonRequest(`${origin}/v1/account-deletion/step`, {}, account.token);
    if (result.status === 429) { await new Promise(resolve => setTimeout(resolve, 60_000)); continue; }
    if (result.status === 401) { await reauthenticate(); continue; }
    expect(result, 200, 'Bounded account deletion');
    const value = result.json;
    assert.equal(value.projectId, project); assert.equal(value.uid, account.uid);
    assert.ok(['RUNNING', 'READY_FOR_AUTH_DELETE'].includes(value.status));
    assert.ok(Number.isInteger(value.retryAfterMs) && value.retryAfterMs >= 0 && value.retryAfterMs <= 60_000);
    assert.equal(typeof value.phase, 'string');
    report.phases.push({ uid: account.uid, status: value.status, phase: value.phase }); await save();
    if (beforeNext) { const check = beforeNext; beforeNext = null; await check(); }
    if (value.status === 'READY_FOR_AUTH_DELETE') return;
    if (value.retryAfterMs) await new Promise(resolve => setTimeout(resolve, value.retryAfterMs));
  }
  throw new Error('QA deletion did not reach confirmed completion within bounded steps.');
}
async function deleteAuth(account) {
  const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:delete?key=${key}`, { idToken: account.token });
  expect(result, 200, 'Delete QA Auth only after data completion'); account.deleted = true; await save();
}
async function privilegedCleanup() {
  const require = createRequire(import.meta.url);
  const { fileURLToPath } = await import('node:url');
  const auth = require('../../../node_modules/firebase-tools/lib/auth');
  const { requireAuth } = require('../../../node_modules/firebase-tools/lib/requireAuth');
  const { Client } = require('../../../node_modules/firebase-tools/lib/apiv2');
  const cli = auth.getProjectDefaultAccount(fileURLToPath(root)); assert.ok(cli);
  await requireAuth({ project, nonInteractive: true, ...cli });
  const api = new Client({ auth: true, apiVersion: 'v1', urlPrefix: 'https://firestore.googleapis.com' });
  const allowedUids = new Set(accounts.map(account => account.uid));
  const paths = [];
  async function inspect(path) {
    try { return (await api.get(`${documentRoot}/${path}`)).body; }
    catch (error) { if (error.status === 404 || error.context?.response?.statusCode === 404) return null; throw error; }
  }
  for (const account of accounts) {
    assert.equal(account.deleted, true, 'Refuse QA metadata cleanup before Auth deletion.');
    assert.ok(account.email.startsWith(runId) && account.email.endsWith('@example.invalid'));
    assert.equal(await inspect(`userProfiles/${account.uid}`), null, 'Deleted QA profile must be absent.');
    for (const collectionId of ['listings', 'photoAssets', 'photoUploadLeases']) {
      const ownerField = collectionId === 'listings' ? 'sellerUid' : 'ownerUid';
      const rows = (await api.post(`${documentRoot}:runQuery`, { structuredQuery: { from: [{ collectionId }],
        where: { fieldFilter: { field: { fieldPath: ownerField }, op: 'EQUAL', value: field(account.uid) } }, limit: 100 } })).body;
      const documents = rows.filter(row => row.document).map(row => row.document);
      if (collectionId === 'photoUploadLeases') {
        assert.ok(documents.length <= 10);
        for (const document of documents) { assert.equal(document.fields.ownerUid.stringValue, account.uid); paths.push(document); }
      } else assert.equal(documents.length, 0, `Deleted QA ${collectionId} must be absent.`);
    }
    for (const collectionId of ['accountDeletions', 'accountDeletionJobs']) {
      const document = await inspect(`${collectionId}/${account.uid}`); if (document) paths.push(document);
    }
  }
  const roomId = `${runId}-listing_${accounts[1].uid}`;
  const room = await inspect(`chatRooms/${roomId}`);
  if (room) {
    assert.ok(allowedUids.has(room.fields.buyerUid.stringValue) && allowedUids.has(room.fields.sellerUid.stringValue));
    assert.equal((room.fields.participants.arrayValue.values || []).length, 0);
    const response = await api.get(`${room.name}/messages`, { queryParams: { pageSize: 10 } });
    assert.equal((response.body.documents || []).length, 0, 'Both QA authors deleted; no shared messages should remain.');
    paths.push(room);
  }
  if (paths.length) await api.post(`${documentRoot}:commit`, { writes: paths.map(document => ({ delete: document.name,
    currentDocument: { updateTime: document.updateTime } })) });
  report.qaMetadataDeleted = paths.length; await passed('Privileged QA cleanup verified exact fixture ownership; no marketplace user data touched');
}

try {
  expect(await request(`${origin}/v1/account-deletion/step`, 'POST', '{}', undefined, { 'Content-Type': 'application/json' }), 401, 'Reject unauthenticated deletion');
  const seller = await createAccount('seller');
  const buyer = await createAccount('buyer');
  const profile = { displayName: 'Loopi QA deletion seller', contactEmail: '', phone: '0900000001', address: 'QA address', city: 'QA', revision: 1 };
  await commit(seller, [createWrite(`userProfiles/${seller.uid}`, profile, ['createdAt', 'updatedAt'])], 'Create private QA profile');
  const bytes = await readFile(new URL('.freebuff/cloudinary-small.jpg', root));
  const active = await upload(seller, `${runId}-listing`, bytes);
  await upload(seller, `${runId}-pending`, bytes);
  const listing = { sellerUid: seller.uid, sellerName: 'Loopi QA seller', title: 'Loopi QA deletion — không giao dịch',
    description: 'Temporary automated test fixture.', priceAmount: 100000, priceText: '100.000 đ', location: 'Loopi QA',
    status: 'ACTIVE', postType: 'DO_CU', imagePaths: [], photos: [active.photo] };
  await commit(seller, [{ update: { name: `${documentRoot}/photoAssets/${active.asset.key}`, fields: fields({ state: 'ACTIVE' }) },
    updateMask: { fieldPaths: ['state'] } }, createWrite(`listings/${active.asset.listingId}`, listing, ['createdAt', 'updatedAt'])], 'Publish QA photo atomically');
  const roomId = `${active.asset.listingId}_${buyer.uid}`;
  await commit(buyer, [createWrite(`chatRooms/${roomId}`, { buyerUid: buyer.uid, buyerName: 'Loopi QA buyer',
    sellerUid: seller.uid, sellerName: listing.sellerName, participants: [buyer.uid, seller.uid], listingId: active.asset.listingId,
    listingTitle: listing.title, listingPrice: listing.priceText, listingPhotoUrl: active.asset.cdn, postType: 'DO_CU',
    lastMessage: '', lastSenderUid: '' }, ['createdAt', 'updatedAt'])], 'Create real QA chat');
  for (const [account, name, text] of [[buyer, 'Loopi QA buyer', 'Counterpart content must be preserved'], [seller, 'Loopi QA seller', 'Own content must be removed']]) {
    const messageId = account === buyer ? 'buyer_message' : 'seller_message';
    await commit(account, [createWrite(`chatRooms/${roomId}/messages/${messageId}`, { senderUid: account.uid, senderName: name, text }, ['sentAt']),
      { update: { name: `${documentRoot}/chatRooms/${roomId}`, fields: fields({ lastMessage: text, lastSenderUid: account.uid, lastMessageId: messageId }) },
        updateMask: { fieldPaths: ['lastMessage', 'lastSenderUid', 'lastMessageId'] },
        updateTransforms: [{ fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' }] }], 'Write paired QA message and summary');
  }
  assert.equal((await queryOwned(seller, 'photoAssets')).length, 2);
  await passed('Real profile, ACTIVE listing photo, fresh PENDING photo and two-sided chat created');
  await prepareDeletion(seller, async () => {
    const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${key}`, { idToken: seller.token });
    expect(result, 200, 'Auth retained during cleanup');
    const mutation = await jsonRequest(`${firestore}:commit`, { writes: [createWrite(`listings/${runId}-blocked`, listing, ['createdAt', 'updatedAt'])] }, seller.token);
    expect(mutation, 403, 'New writes frozen by deletion marker');
    await passed('Auth remains available while deletion marker blocks new data');
  });
  expect(await request(`${firestore}/userProfiles/${seller.uid}`, 'GET', undefined, seller.token), 404, 'Private profile removed');
  assert.equal((await queryOwned(seller, 'listings', 'sellerUid')).length, 0);
  assert.equal((await queryOwned(seller, 'photoAssets')).length, 0);
  const room = await request(`${firestore}/chatRooms/${roomId}`, 'GET', undefined, buyer.token); expect(room, 200, 'Counterpart retains shared history');
  assert.equal(room.json.fields.sellerName.stringValue, 'Tài khoản đã xóa');
  assert.equal(room.json.fields.listingPhotoUrl.stringValue, '');
  assert.equal(room.json.fields.lastMessage.stringValue, '');
  assert.deepEqual(room.json.fields.participants.arrayValue.values.map(value => value.stringValue), [buyer.uid]);
  const messages = await request(`${firestore}/chatRooms/${roomId}/messages`, 'GET', undefined, buyer.token); expect(messages, 200, 'Read retained counterpart message');
  assert.equal(messages.json.documents.length, 1); assert.equal(messages.json.documents[0].fields.senderUid.stringValue, buyer.uid);
  await passed('Cleanup removes own data and messages; counterpart message survives with anonymized room');
  await prepareDeletion(seller); await passed('Repeated completion request remains idempotent');
  await deleteAuth(seller); await passed('Seller Auth deleted only after confirmed cleanup');
  await prepareDeletion(buyer); await deleteAuth(buyer); await passed('Counterpart can later complete its own independent deletion');
  for (const asset of assets) {
    const response = await fetch(asset.cdn, { redirect: 'error', signal: AbortSignal.timeout(45_000) });
    if (response.body) await response.body.cancel();
    assert.equal(response.status, 404, 'Deleted QA image must no longer be served by CDN.');
    asset.cdnStatusAfterDeletion = 404;
  }
  await passed('Both actual Cloudinary QA images return HTTP 404');
  await privilegedCleanup(); report.success = true; report.finishedAt = new Date().toISOString();
  await writeFile(reportUrl, JSON.stringify(report, null, 2)); await unlink(recoveryUrl);
  console.log(JSON.stringify({ success: true, runId, checks: report.checks.length, report: reportUrl.pathname }));
} catch (error) {
  report.success = false; report.failure = String(error.message).slice(0, 500); await save();
  console.error(`QA failed: ${report.failure}. Disposable fixture recovery retained locally; no real user was targeted.`);
  process.exitCode = 1;
}
