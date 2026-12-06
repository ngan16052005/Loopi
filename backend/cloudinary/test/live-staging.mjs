// Explicit opt-in only. Uses isolated REST sessions; never touches Android sign-in.
import assert from 'node:assert/strict';
import { readFile, writeFile } from 'node:fs/promises';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { jpegDimensions } from '../src/gateway.mjs';

const production = process.env.LOOPI_LIVE_PRODUCTION !== undefined;
if (production) {
  assert.equal(process.env.LOOPI_LIVE_PRODUCTION, 'campusshare-bfa0b', 'Explicit production opt-in required.');
  assert.ok(!process.env.LOOPI_LIVE_STAGING, 'Do not mix production and staging opt-ins.');
} else {
  assert.equal(process.env.LOOPI_LIVE_STAGING, 'loopi-staging', 'Explicit staging opt-in required.');
}
assert.ok(!process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST);
const project = production ? 'campusshare-bfa0b' : 'loopi-staging';
const otherProject = production ? 'loopi-staging' : 'campusshare-bfa0b';
const cloud = 'py4nfxxx';
const origin = production ? 'https://loopi-photos.loopi-firestore-tests.workers.dev'
  : 'https://loopi-photos-staging.loopi-firestore-tests.workers.dev';
const config = JSON.parse(await readFile(production ? 'app/google-services.json' : 'app/src/staging/google-services.json', 'utf8'));
assert.equal(config.project_info.project_id, project);
const client = config.client.find(c => c.client_info.android_client_info.package_name === (production ? 'com.campus.share' : 'com.campus.share.staging'));
assert.ok(client);
const key = client.api_key[0].current_key;
const firestore = `https://firestore.googleapis.com/v1/projects/${project}/databases/(default)/documents`;
const runId = `qa-photo-${production ? 'production-' : ''}${Date.now()}-${randomUUID().slice(0, 8)}`;
const accounts = [];
const listings = [];
const report = { project, origin, runId, startedAt: new Date().toISOString(), checks: [], assets: [], cleanup: [] };
const reportPath = `.freebuff/${runId}.json`;

async function request(url, method = 'GET', body, token, headers = {}) {
  const response = await fetch(url, { method, headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), ...headers },
    body, redirect: 'error', signal: AbortSignal.timeout(45_000) });
  const bytes = Buffer.from(await response.arrayBuffer());
  let json;
  if (response.headers.get('content-type')?.includes('application/json')) {
    try { json = JSON.parse(bytes.toString('utf8')); } catch { /* status is still checked */ }
  }
  return { status: response.status, json, bytes, type: response.headers.get('content-type') };
}
function expectStatus(result, expected, label) {
  if (result.status !== expected) {
    const rawCode = result.json?.error?.code;
    const code = typeof rawCode === 'string' && /^[A-Z0-9_-]+$/.test(rawCode) ? rawCode : 'UPSTREAM_ERROR';
    throw new Error(`${label}: HTTP ${result.status}, expected ${expected}, ${code}`);
  }
}
function passed(name) { report.checks.push(name); console.log(`PASS ${name}`); }
async function jsonRequest(url, value, token) {
  return request(url, 'POST', JSON.stringify(value), token, { 'Content-Type': 'application/json' });
}
async function createAccount(role) {
  const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${key}`, {
    email: `${runId}-${role}@example.invalid`, password: `${randomBytes(24).toString('base64url')}aA1!`, returnSecureToken: true,
  });
  expectStatus(result, 200, 'create isolated QA account');
  assert.ok(result.json?.localId && result.json?.idToken, 'Missing test identity.');
  const account = { uid: result.json.localId, token: result.json.idToken };
  accounts.push(account);
  return account;
}
function field(value) {
  if (typeof value === 'string') return { stringValue: value };
  if (typeof value === 'number') return { integerValue: String(value) };
  if (Array.isArray(value)) return { arrayValue: { values: value.map(field) } };
  return { mapValue: { fields: Object.fromEntries(Object.entries(value).map(([k, v]) => [k, field(v)])) } };
}
async function publish(account, listingId, photos) {
  const name = `projects/${project}/databases/(default)/documents/listings/${listingId}`;
  const values = { sellerUid: account.uid, sellerName: 'Loopi QA', title: 'Ảnh kiểm thử tự động — không mua bán',
    description: 'Dữ liệu thử tạm, tự dọn sau kiểm thử.', priceAmount: 0, priceText: '0 đ', location: 'Staging QA',
    status: 'ACTIVE', imagePaths: [], photos };
  const fields = Object.fromEntries(Object.entries(values).map(([k, v]) => [k, field(v)]));
  const current = await request(`${firestore}/listings/${listingId}`, 'GET', undefined, account.token);
  assert.ok([200, 404].includes(current.status), 'Cannot inspect isolated QA listing.');
  const writes = [];
  for (const photo of photos) {
    const hash = photo.publicId.split('/').at(-1);
    assert.equal(photo.publicId, `loopi/${project}/listing-images/${account.uid}/${listingId}/${hash}`);
    const assetKey = `${account.uid}~${listingId}~${hash}~${photo.version}`;
    const asset = await request(`${firestore}/photoAssets/${assetKey}`, 'GET', undefined, account.token);
    expectStatus(asset, 200, 'read registered fixture photo');
    assert.equal(asset.json.fields.ownerUid.stringValue, account.uid);
    assert.equal(asset.json.fields.publicId.stringValue, photo.publicId);
    const state = asset.json.fields.state.stringValue;
    assert.ok(['PENDING', 'ACTIVE'].includes(state), 'Fixture asset must be usable before publication.');
    if (state === 'PENDING') writes.push({ update: { name: asset.json.name, fields: { state: field('ACTIVE') } },
      updateMask: { fieldPaths: ['state'] }, currentDocument: { updateTime: asset.json.updateTime } });
  }
  const existing = current.status === 200;
  writes.push({ update: { name, fields: existing ? { photos: field(photos), imagePaths: field([]) } : fields },
    ...(existing ? { updateMask: { fieldPaths: ['photos', 'imagePaths'] }, currentDocument: { updateTime: current.json.updateTime } }
      : { currentDocument: { exists: false } }),
    updateTransforms: (existing ? ['updatedAt'] : ['createdAt', 'updatedAt'])
      .map(fieldPath => ({ fieldPath, setToServerValue: 'REQUEST_TIME' })) });
  const result = await jsonRequest(`${firestore}:commit`, { writes }, account.token);
  expectStatus(result, 200, 'publish confirmed provider photo with live Rules');
}
async function registeredAssets(account) {
  const result = await jsonRequest(`${firestore}:runQuery`, { structuredQuery: {
    from: [{ collectionId: 'photoAssets' }], where: { fieldFilter: {
      field: { fieldPath: 'ownerUid' }, op: 'EQUAL', value: field(account.uid),
    } }, limit: 100,
  } }, account.token);
  expectStatus(result, 200, 'query isolated QA photo registry');
  assert.ok(Array.isArray(result.json) && result.json.length < 100, 'Unexpected QA registry volume.');
  return result.json.flatMap(row => row.document ? [row.document] : []);
}
async function cleanFixture(account, fixture, assets) {
  const owned = assets.filter(asset => asset.fields?.listingId?.stringValue === fixture.listingId);
  for (const asset of owned) {
    assert.equal(asset.fields.ownerUid.stringValue, account.uid);
    assert.equal(asset.fields.publicId.stringValue, fixture.publicId);
    assert.equal(asset.fields.hash.stringValue, fixture.hash);
    assert.ok(['PENDING', 'ACTIVE', 'RETIRED', 'DELETED'].includes(asset.fields.state.stringValue));
  }
  if (!owned.length && fixture.uploadAttempted) {
    throw new Error('Upload outcome lacks a registry row; retain QA identity and inspect the reported publicId.');
  }
  const usable = owned.filter(asset => ['PENDING', 'ACTIVE'].includes(asset.fields.state.stringValue));
  if (usable.length) {
    // Fresh PENDING rows cannot be retired before seven days. Publish only these
    // isolated fixture photos first, then retire/delete atomically below.
    await publish(account, fixture.listingId, usable.map(asset => ({ provider: 'cloudinary', cloudName: cloud,
      publicId: asset.fields.publicId.stringValue, version: Number(asset.fields.version.integerValue) })));
  }
  const current = await request(`${firestore}/listings/${fixture.listingId}`, 'GET', undefined, account.token);
  assert.ok([200, 404].includes(current.status), 'Cannot inspect fixture before deletion.');
  if (current.status === 200) {
    const writes = usable.map(asset => ({ update: { name: asset.name, fields: { state: field('RETIRED') } },
      updateMask: { fieldPaths: ['state'] }, currentDocument: { exists: true } }));
    writes.push({ delete: current.json.name, currentDocument: { updateTime: current.json.updateTime } });
    expectStatus(await jsonRequest(`${firestore}:commit`, { writes }, account.token), 200, 'retire fixture assets and delete listing atomically');
  } else {
    assert.equal(usable.length, 0, 'Usable fixture asset must be published before retirement.');
  }
  const cleanup = await request(`${origin}/v1/photo-assets/cleanup`, 'POST', undefined, account.token);
  expectStatus(cleanup, 200, 'cleanup isolated owner assets before deleting auth');
  const remaining = (await registeredAssets(account)).filter(asset => asset.fields?.listingId?.stringValue === fixture.listingId);
  assert.equal(remaining.length, owned.length);
  assert.ok(remaining.every(asset => asset.fields.state.stringValue === 'DELETED'), 'Some QA assets still need authenticated cleanup.');
  report.cleanup.push({ listingId: fixture.listingId, listingDeleted: true, assetsDeleted: remaining.length });
  const entry = report.assets.find(asset => asset.publicId === fixture.publicId);
  if (entry) { entry.automaticDeletion = owned.length > 0; entry.registryState = owned.length ? 'DELETED' : 'NOT_UPLOADED'; }
}
async function saveReport() { await writeFile(reportPath, JSON.stringify(report, null, 2)); }

try {
  expectStatus(await request(`${origin}/health`), 200, 'gateway configuration');
  expectStatus(await request(`${origin}/v1/listing-photos/${runId}/${'a'.repeat(64)}`), 401, 'unauthenticated denial');
  passed('configured gateway and unauthenticated denial');
  const owner = await createAccount('owner');
  const buyer = await createAccount('buyer');
  const crossProject = ['eyJhbGciOiJSUzI1NiJ9', Buffer.from(JSON.stringify({ aud: otherProject,
    iss: `https://securetoken.google.com/${otherProject}`, sub: owner.uid,
    iat: Math.floor(Date.now()/1000), exp: Math.floor(Date.now()/1000)+3600 })).toString('base64url'), 'invalidsignature'].join('.');
  expectStatus(await request(`${origin}/v1/listing-photos/${runId}/${'a'.repeat(64)}`, 'GET', undefined, crossProject), 401, 'cross-project denial');
  passed('cross-project token prefilter denial');

  for (const size of ['small', 'max']) {
    const bytes = await readFile(`.freebuff/cloudinary-${size}.jpg`);
    const dimensions = jpegDimensions(bytes);
    if (size === 'max') { assert.equal(bytes.length, 2 * 1024 * 1024); assert.equal(dimensions.width, 1600); }
    const hash = createHash('sha256').update(bytes).digest('hex');
    const listingId = `${runId}-${size}`;
    const publicId = `loopi/${project}/listing-images/${owner.uid}/${listingId}/${hash}`;
    const fixture = { listingId, account: owner, hash, publicId, uploadAttempted: false };
    listings.push(fixture);
    report.assets.push({ publicId, bytes: bytes.length, ...dimensions, testOnly: true, automaticDeletion: false });
    await saveReport();
    const route = `${origin}/v1/listing-photos/${listingId}/${hash}`;
    expectStatus(await request(route, 'GET', undefined, owner.token), 404, `${size} initially missing`);
    fixture.uploadAttempted = true;
    const uploaded = await request(route, 'POST', bytes, owner.token, { 'Content-Type': 'image/jpeg' });
    expectStatus(uploaded, 201, `${size} fresh upload`);
    const photo = uploaded.json;
    assert.equal(photo?.publicId, publicId); assert.equal(photo?.cloudName, cloud); assert.equal(photo?.provider, 'cloudinary');
    assert.ok(Number.isSafeInteger(photo.version) && photo.version > 0, 'Valid immutable version required.');
    const confirmed = await request(route, 'GET', undefined, owner.token);
    expectStatus(confirmed, 200, `${size} confirmed photo`); assert.deepEqual(confirmed.json, photo);
    const retry = await request(route, 'POST', bytes, owner.token, { 'Content-Type': 'image/jpeg' });
    expectStatus(retry, 200, `${size} idempotent retry`); assert.deepEqual(retry.json, photo);
    passed(`${size}: real upload, GET confirmation, identical retry`);
    const image = `https://res.cloudinary.com/${cloud}/image/upload/v${photo.version}/${publicId}.jpg`;
    const delivered = await request(image);
    expectStatus(delivered, 200, `${size} public HTTPS delivery`);
    assert.ok(delivered.type?.startsWith('image/jpeg'), 'Expected JPEG delivery.');
    assert.deepEqual(jpegDimensions(delivered.bytes), dimensions);
    assert.equal(createHash('sha256').update(delivered.bytes).digest('hex'), hash, 'Delivered original bytes must match.');
    passed(`${size}: public HTTPS delivery, dimensions and SHA-256`);
    await publish(owner, listingId, [photo]);
    const visible = await request(`${firestore}/listings/${listingId}`, 'GET', undefined, buyer.token);
    expectStatus(visible, 200, `${size} second account reads listing`);
    assert.equal(visible.json?.fields?.photos?.arrayValue?.values?.[0]?.mapValue?.fields?.publicId?.stringValue, publicId);
    expectStatus(await request(route, 'POST', bytes, buyer.token, { 'Content-Type': 'image/jpeg' }), 403, `${size} foreign upload denial`);
    expectStatus(await request(route, 'GET', undefined, buyer.token), 403, `${size} foreign confirmation denial`);
    passed(`${size}: live Rules publication, buyer reads, foreign writes denied`);
  }
  report.passed = true;
} catch (error) {
  report.passed = false;
  report.failure = error instanceof Error ? error.message : 'Live test failed.';
  console.error(report.failure);
  process.exitCode = 1;
} finally {
  for (const account of accounts.reverse()) {
    let photosClean = true;
    for (const fixture of listings.filter(item => item.account.uid === account.uid).reverse()) {
      try { await cleanFixture(account, fixture, await registeredAssets(account)); }
      catch {
        photosClean = false;
        report.cleanup.push({ listingId: fixture.listingId, assetsDeleted: false, ownerCleanupRequired: true });
        process.exitCode = 1;
      }
    }
    if (!photosClean) {
      report.cleanup.push({ temporaryUid: account.uid, deleted: false, retainedForPhotoCleanup: true });
      continue;
    }
    try {
      const result = await jsonRequest(`https://identitytoolkit.googleapis.com/v1/accounts:delete?key=${key}`, { idToken: account.token });
      expectStatus(result, 200, 'delete temporary auth account');
      report.cleanup.push({ temporaryUid: account.uid, deleted: true });
    } catch { report.cleanup.push({ temporaryUid: account.uid, deleted: false }); process.exitCode = 1; }
  }
  report.finishedAt = new Date().toISOString();
  if (process.exitCode === 1) report.passed = false;
  await saveReport();
  console.log(`Report: ${reportPath}; inspect cleanup status for any retained QA identities or assets.`);
}
