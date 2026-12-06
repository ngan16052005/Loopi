// Explicit opt-in script to provision the demo Admin account (admin@loopi.vn) on
// Firebase production (campusshare-bfa0b), write /admins/{uid} using the project
// owner's Firebase CLI OAuth session, and record credentials ONLY in gitignored
// .freebuff/seed-accounts-production.json.
import assert from 'node:assert/strict';
import dns from 'node:dns';
import { randomBytes } from 'node:crypto';
import { readFile, writeFile } from 'node:fs/promises';
import firebaseAuth from 'firebase-tools/lib/auth.js';

dns.setDefaultResultOrder('ipv4first');

assert.equal(
  process.env.LOOPI_SEED_ADMIN,
  'campusshare-bfa0b',
  'Set LOOPI_SEED_ADMIN=campusshare-bfa0b explicitly to provision the Admin account.'
);
assert.ok(!process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST);

const PROJECT = 'campusshare-bfa0b';
const FIRESTORE = `https://firestore.googleapis.com/v1/projects/${PROJECT}/databases/(default)/documents`;
const MANIFEST_PATH = '.freebuff/seed-accounts-production.json';

const gs = JSON.parse(await readFile('app/google-services.json', 'utf8'));
assert.equal(gs.project_info.project_id, PROJECT);
const API_KEY = gs.client.find(
  c => c.client_info.android_client_info.package_name === 'com.campus.share'
).api_key[0].current_key;

async function http(url, method = 'GET', body, bearerToken, headers = {}) {
  const res = await fetch(url, {
    method,
    headers: {
      ...(bearerToken ? { Authorization: `Bearer ${bearerToken}` } : {}),
      ...headers,
    },
    body,
    redirect: 'error',
    signal: AbortSignal.timeout(30_000),
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch {}
  return { status: res.status, json, text };
}

function fsField(val) {
  if (typeof val === 'string') return { stringValue: val };
  if (typeof val === 'number') return { integerValue: String(val) };
  return val;
}

const manifest = JSON.parse(await readFile(MANIFEST_PATH, 'utf8'));
const email = 'admin@loopi.vn';
let adminEntry = manifest.accounts.find(a => a.email === email || a.key === 'admin');
const password = adminEntry?.password ?? `Loopi@${randomBytes(5).toString('hex')}9`;

let authRes = await http(
  `https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${API_KEY}`,
  'POST',
  JSON.stringify({ email, password, returnSecureToken: true }),
  undefined,
  { 'Content-Type': 'application/json' }
);
if (authRes.status !== 200) {
  authRes = await http(
    `https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${API_KEY}`,
    'POST',
    JSON.stringify({ email, password, returnSecureToken: true }),
    undefined,
    { 'Content-Type': 'application/json' }
  );
  assert.equal(authRes.status, 200, `Admin signUp failed: ${authRes.text}`);
}

const adminUid = authRes.json.localId;
const userIdToken = authRes.json.idToken;

// Ensure private userProfiles/{adminUid} exists
const profileCheck = await http(`${FIRESTORE}/userProfiles/${adminUid}`, 'GET', undefined, userIdToken);
if (profileCheck.status === 404) {
  const profileDocName = `projects/${PROJECT}/databases/(default)/documents/userProfiles/${adminUid}`;
  const profileCommit = await http(
    `${FIRESTORE}:commit`,
    'POST',
    JSON.stringify({
      writes: [{
        update: {
          name: profileDocName,
          fields: {
            displayName: fsField('Quản Trị Viên Loopi'),
            contactEmail: fsField(email),
            phone: fsField('0901999888'),
            address: fsField('Ban Quản Trị Cộng Đồng Loopi'),
            city: fsField('Hà Nội'),
            revision: fsField(1),
          },
        },
        currentDocument: { exists: false },
        updateTransforms: [
          { fieldPath: 'createdAt', setToServerValue: 'REQUEST_TIME' },
          { fieldPath: 'updatedAt', setToServerValue: 'REQUEST_TIME' },
        ],
      }],
    }),
    userIdToken,
    { 'Content-Type': 'application/json' }
  );
  assert.equal(profileCommit.status, 200, `Admin profile commit failed: ${profileCommit.text}`);
}

// Write /admins/{adminUid} using Firebase CLI project-owner OAuth token
const cliAccount = firebaseAuth.getGlobalDefaultAccount();
assert.ok(cliAccount?.tokens?.refresh_token, 'Firebase CLI must be signed in.');
const cliTokenObj = await firebaseAuth.getAccessToken(
  cliAccount.tokens.refresh_token,
  cliAccount.tokens.scopes
);
assert.ok(cliTokenObj?.access_token, 'Could not obtain Firebase CLI access token.');

const adminDocName = `projects/${PROJECT}/databases/(default)/documents/admins/${adminUid}`;
const rosterCommit = await http(
  `${FIRESTORE}:commit`,
  'POST',
  JSON.stringify({
    writes: [{
      update: {
        name: adminDocName,
        fields: {
          role: fsField('ADMIN'),
          email: fsField(email),
        },
      },
      updateTransforms: [
        { fieldPath: 'grantedAt', setToServerValue: 'REQUEST_TIME' },
      ],
    }],
  }),
  cliTokenObj.access_token,
  { 'Content-Type': 'application/json' }
);
assert.equal(rosterCommit.status, 200, `Admin roster write failed: ${rosterCommit.text}`);

// Verify client self-read via Security Rules succeeds for adminUid!
const selfCheck = await http(`${FIRESTORE}/admins/${adminUid}`, 'GET', undefined, userIdToken);
assert.equal(selfCheck.status, 200, `Admin self-read under Security Rules failed: ${selfCheck.text}`);

const updatedEntry = {
  key: 'admin',
  roleLabel: 'Quản trị viên Hệ thống (Kiểm duyệt báo cáo & Gỡ/Khôi phục tin Cloud)',
  displayName: 'Quản Trị Viên Loopi',
  email,
  password,
  uid: adminUid,
  phone: '0901999888',
  city: 'Hà Nội',
};

if (adminEntry) {
  Object.assign(adminEntry, updatedEntry);
} else {
  manifest.accounts.unshift(updatedEntry);
}
await writeFile(MANIFEST_PATH, JSON.stringify(manifest, null, 2));

console.log(`ADMIN_SEEDED_OK email=${email} uid=${adminUid}`);
