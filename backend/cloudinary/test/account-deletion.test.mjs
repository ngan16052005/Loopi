import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { createGateway } from "../src/gateway.mjs";

const PROJECT = process.env.LOOPI_GATEWAY_TEST_PROJECT ?? "loopi-staging";
assert.ok(["loopi-staging", "campusshare-bfa0b"].includes(PROJECT));
const UID = "deleting_seller";
const OTHER = "remaining_buyer";
const NOW = Date.UTC(2026, 10, 19, 8);
const SECRET = "account_delete_test_secret_only";
const IMAGE = new Uint8Array([255, 216, 255, 192, 0, 17, 8, 1, 44, 1, 144,
  3, 1, 17, 0, 2, 17, 0, 3, 17, 0, 255, 218, 0, 2, 255, 217]);
const HASH = createHash("sha256").update(IMAGE).digest("hex");
const environment = { FIREBASE_PROJECT_ID: PROJECT, FIREBASE_STORAGE_BUCKET: `${PROJECT}.firebasestorage.app`,
  CLOUDINARY_CLOUD_NAME: "py4nfxxx", FIREBASE_WEB_API_KEY: "not_a_real_firebase_api_key",
  CLOUDINARY_API_KEY: "123456789012345", CLOUDINARY_API_SECRET: SECRET, ENABLE_UPLOADS: "true",
  IP_RATE_LIMITER: { limit: async () => ({ success: true }) }, USER_RATE_LIMITER: { limit: async () => ({ success: true }) } };

function token(overrides = {}) {
  const seconds = NOW / 1000;
  const claims = { aud: PROJECT, iss: `https://securetoken.google.com/${PROJECT}`, sub: UID,
    iat: seconds, exp: seconds + 3600, auth_time: seconds, ...overrides };
  return `${Buffer.from('{"alg":"RS256"}').toString("base64url")}.${Buffer.from(JSON.stringify(claims)).toString("base64url")}.signature`;
}

function encode(input) {
  if (typeof input === "string") return { stringValue: input };
  if (typeof input === "boolean") return { booleanValue: input };
  if (typeof input === "number") return { integerValue: String(input) };
  if (input instanceof Date) return { timestampValue: input.toISOString() };
  if (Array.isArray(input)) return { arrayValue: { values: input.map(encode) } };
  return { mapValue: { fields: Object.fromEntries(Object.entries(input).map(([key, entry]) => [key, encode(entry)])) } };
}

function decode(input) {
  if ("stringValue" in input) return input.stringValue;
  if ("integerValue" in input) return Number(input.integerValue);
  if ("booleanValue" in input) return input.booleanValue;
  if ("timestampValue" in input) return new Date(input.timestampValue);
  if ("arrayValue" in input) return (input.arrayValue.values ?? []).map(decode);
  return Object.fromEntries(Object.entries(input.mapValue.fields).map(([key, entry]) => [key, decode(entry)]));
}

const response = (value, status = 200) => new Response(JSON.stringify(value), { status });
const absent = () => response({ error: { status: "NOT_FOUND" } }, 404);

function harness({ uploadFailure, storageStatus = 204, freezeDuringUpload = false, freezeAfterLease = false,
  preflightMarkerFailure = false, loseLeaseCreateResponse = false, malformedQueryRows } = {}) {
  const documents = new Map();
  const cloud = new Map();
  const calls = [];
  const destroyed = [];
  const storageDeletes = [];
  let clock = NOW;
  const fullName = path => `projects/${PROJECT}/databases/(default)/documents/${path}`;
  const pathOf = name => name.slice(fullName("").length);
  let version = 1777777777;
  function put(path, data) {
    const document = { name: fullName(path), fields: encode(data).mapValue.fields, updateTime: new Date(NOW).toISOString() };
    documents.set(path, document);
    return document;
  }
  function data(path) { const doc = documents.get(path); return doc && decode({ mapValue: { fields: doc.fields } }); }
  function media(listingId, options = {}) {
    const publicId = `loopi/${PROJECT}/listing-images/${UID}/${listingId}/${HASH}`;
    const asset = { public_id: publicId, resource_type: "image", type: "upload", format: "jpg",
      asset_id: `asset_${listingId}`, version: version++, bytes: IMAGE.length, width: 400, height: 300,
      context: { custom: { loopi_sha256: HASH, loopi_project: PROJECT } }, ...options };
    cloud.set(asset.asset_id, asset);
    return asset;
  }
  async function fetcher(url, init) {
    calls.push({ url, init });
    assert.equal(init.redirect, "manual");
    if (url.includes("accounts:lookup")) return response({ users: [{ localId: UID }] });
    if (url.startsWith("https://firebasestorage.googleapis.com/")) {
      storageDeletes.push(decodeURIComponent(new URL(url).pathname.split("/o/")[1]));
      return storageStatus === 204 ? new Response(null, { status: 204 }) : response({ error: "storage failure" }, storageStatus);
    }
    if (url.endsWith("/image/upload") && init.method === "POST") {
      const lease = [...documents.values()].filter(doc => pathOf(doc.name).startsWith("photoUploadLeases/"))
        .map(doc => decode({ mapValue: { fields: doc.fields } })).find(item => item.state === "PENDING");
      assert.ok(lease, "Provider must never be called before committing a PENDING lease.");
      if (uploadFailure === "network") throw new Error("provider connection lost");
      if (uploadFailure === "bad_metadata") return response({ public_id: "foreign" });
      const publicId = init.body.get("public_id");
      let entry = [...cloud.values()].find(item => item.public_id === publicId);
      const existing = Boolean(entry);
      if (!entry) entry = media(publicId.split("/")[4]);
      if (uploadFailure === "denied") return response({ error: { message: "rejected" } }, 400);
      if (freezeDuringUpload) put(`accountDeletions/${UID}`, { status: "DELETING", schemaVersion: 1, startedAt: new Date(clock) });
      return response({ ...entry, existing });
    }
    if (url.includes("/resources/image/upload?")) {
      const parsed = new URL(url);
      const rows = [...cloud.values()].filter(item => item.public_id.startsWith(parsed.searchParams.get("prefix")))
        .slice(0, Number(parsed.searchParams.get("max_results")));
      return response({ resources: rows });
    }
    if (url.includes("/resources/image/upload/")) {
      const publicId = decodeURIComponent(url.split("/resources/image/upload/")[1].split("?")[0]);
      const entry = [...cloud.values()].find(item => item.public_id === publicId);
      return entry ? response(entry) : absent();
    }
    if (url.includes("/resources/")) {
      const id = url.split("/resources/")[1].split("?")[0];
      return cloud.has(id) ? response(cloud.get(id)) : absent();
    }
    if (url.endsWith("/asset/destroy")) {
      const id = init.body.get("asset_id");
      destroyed.push(id);
      const found = cloud.delete(id);
      return response({ result: found ? "ok" : "not found" });
    }
    const parsed = new URL(url);
    const resource = decodeURIComponent(parsed.pathname.split("/documents")[1]);
    if (resource === ":commit") {
      const { writes } = JSON.parse(init.body);
      for (const write of writes) {
        const path = pathOf(write.update?.name ?? write.delete);
        const old = documents.get(path);
        if (write.currentDocument?.exists === false && old) return response({ error: { status: "ALREADY_EXISTS" } }, 409);
        if (write.currentDocument?.exists === false && path.startsWith("photoAssets/")
            && documents.has(`accountDeletions/${UID}`)) return response({ error: { status: "PERMISSION_DENIED" } }, 403);
        if (write.delete) { documents.delete(path); continue; }
        const fields = write.updateMask ? { ...old?.fields, ...write.update.fields } : { ...write.update.fields };
        for (const transform of write.updateTransforms ?? []) fields[transform.fieldPath] = { timestampValue: new Date(clock).toISOString() };
        documents.set(path, { name: fullName(path), fields, updateTime: new Date(NOW).toISOString() });
      }
      if (loseLeaseCreateResponse && writes.some(write => write.currentDocument?.exists === false
          && write.update?.name.includes("/photoUploadLeases/"))) throw new Error("create response lost");
      return response({});
    }
    if (resource.endsWith(":runQuery")) {
      const parent = resource.slice(1, -":runQuery".length);
      const query = JSON.parse(init.body).structuredQuery;
      if (malformedQueryRows && query.from[0].collectionId === "photoUploadLeases") return response(malformedQueryRows);
      const prefix = `${parent ? `${parent}/` : ""}${query.from[0].collectionId}/`;
      const filter = query.where.fieldFilter;
      let rows = [...documents.entries()].filter(([path, doc]) => {
        if (!path.startsWith(prefix) || path.slice(prefix.length).includes("/")) return false;
        const typed = doc.fields[filter.field.fieldPath];
        const entry = typed && decode(typed);
        return filter.op === "ARRAY_CONTAINS" ? entry?.includes(filter.value.stringValue) : entry === filter.value.stringValue;
      }).map(([, doc]) => doc).sort((a, b) => a.name.localeCompare(b.name));
      if (query.startAt) rows = rows.filter(doc => doc.name > query.startAt.values[0].referenceValue);
      return response(rows.slice(0, query.limit).map(document => ({ document })));
    }
    const path = resource.slice(1);
    if (preflightMarkerFailure && path === `accountDeletions/${UID}`
        && [...documents.keys()].some(key => key.startsWith("photoUploadLeases/"))) return response({ error: "unavailable" }, 502);
    if (freezeAfterLease && path.startsWith("photoUploadLeases/")) {
      put(`accountDeletions/${UID}`, { status: "DELETING", schemaVersion: 1, startedAt: new Date(clock) });
    }
    return documents.has(path) ? response(documents.get(path)) : absent();
  }
  const gateway = createGateway({ fetch: fetcher, now: () => clock });
  const step = (body = {}, auth = token()) => gateway.fetch(new Request("https://photos.test/v1/account-deletion/step", {
    method: "POST", headers: { "CF-Connecting-IP": "192.0.2.1", Authorization: `Bearer ${auth}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  }), environment);
  const upload = listingId => gateway.fetch(new Request(`https://photos.test/v1/listing-photos/${listingId}/${HASH}`, {
    method: "POST", headers: { "CF-Connecting-IP": "192.0.2.1", Authorization: `Bearer ${token()}`, "Content-Type": "image/jpeg" }, body: IMAGE,
  }), environment);
  async function finish(max = 50) {
    const results = [];
    for (let i = 0; i < max; i++) {
      const reply = await step();
      const body = await reply.json();
      assert.equal(reply.status, 200, JSON.stringify(body));
      results.push(body);
      if (body.status === "READY_FOR_AUTH_DELETE") return results;
    }
    assert.fail(`Account deletion did not finish in ${max} bounded steps`);
  }
  return { gateway, documents, cloud, calls, destroyed, storageDeletes, put, data, media, step, upload, finish, fullName,
    advance: milliseconds => { clock += milliseconds; } };
}

test("deletion requires recent authoritative identity and rejects body-selected UID/project", async () => {
  for (const auth of [token({ auth_time: NOW / 1000 - 301 }), token({ auth_time: undefined }), token({ auth_time: NOW / 1000 + 61 })]) {
    const h = harness();
    const reply = await h.step({}, auth);
    assert.equal(reply.status, 401);
    assert.equal((await reply.json()).error.code, "RECENT_LOGIN_REQUIRED");
    assert.equal(h.documents.size, 0);
  }
  for (const body of [{ uid: OTHER }, { projectId: "foreign" }, [], null]) {
    const h = harness();
    assert.equal((await h.step(body)).status, 400);
    assert.equal(h.documents.size, 0);
  }
});

test("empty account freezes first, persists signed checkpoints, and returns exact pinned readiness", async () => {
  const h = harness();
  const first = await (await h.step()).json();
  assert.equal(first.phase, "FREEZE");
  assert.deepEqual(h.data(`accountDeletions/${UID}`), { status: "DELETING", schemaVersion: 1, startedAt: new Date(NOW) });
  const results = await h.finish();
  const ready = results.at(-1);
  assert.deepEqual(Object.keys(ready).sort(), ["counts", "phase", "projectId", "retryAfterMs", "status", "uid"]);
  assert.equal(ready.projectId, PROJECT);
  assert.equal(ready.uid, UID);
  assert.equal(ready.status, "READY_FOR_AUTH_DELETE");
  assert.equal(ready.retryAfterMs, 0);
  assert.match(h.data(`accountDeletionJobs/${UID}`).receipt, /^[0-9a-f]{64}$/);
  assert.equal(h.calls.filter(call => call.url.includes("accounts:delete")).length, 0, "Auth deletion belongs strictly to the client after READY.");
});

test("successful uploads commit a lease before provider and signed receipt before registry", async () => {
  const h = harness();
  assert.equal((await h.upload("listing_one")).status, 201);
  const lease = [...h.documents.entries()].find(([path]) => path.startsWith("photoUploadLeases/"));
  assert.equal(h.data(lease[0]).state, "RESOLVED");
  assert.match(h.data(lease[0]).receipt, /^[0-9a-f]{64}$/);
  const uploadIndex = h.calls.findIndex(call => call.url.endsWith("/image/upload"));
  const leaseIndex = h.calls.findIndex(call => call.url.endsWith("documents:commit") && call.init.body.includes("photoUploadLeases"));
  assert.ok(leaseIndex < uploadIndex);
  await h.finish();
  assert.equal(h.cloud.size, 0);
  assert.equal([...h.documents.keys()].filter(path => path.startsWith("photoAssets/")).length, 0);
});

test("ambiguous uploads and forged client resolution remain blocked even after nominal lease expiry", async () => {
  for (const uploadFailure of ["network", "bad_metadata"]) {
    const h = harness({ uploadFailure });
    assert.equal((await h.upload("uncertain_listing")).status, 502);
    await h.step();
    let body = await (await h.step()).json();
    assert.equal(body.phase, "WAITING_UPLOADS");
    h.advance(120_000);
    const expired = await h.step();
    assert.equal(expired.status, 409);
    assert.equal((await expired.json()).error.code, "UPLOAD_OUTCOME_UNCERTAIN");
    const [path] = [...h.documents.keys()].filter(path => path.startsWith("photoUploadLeases/"));
    const forged = h.data(path);
    forged.state = "RESOLVED";
    forged.receipt = "0".repeat(64);
    h.put(path, forged);
    const forgedResponse = await h.step();
    assert.equal(forgedResponse.status, 409);
    assert.equal((await forgedResponse.json()).error.code, "UPLOAD_OUTCOME_UNCERTAIN");
    assert.equal(h.calls.filter(call => call.url.includes("/asset/destroy")).length, 0);
  }
});

test("confirmed pre-provider failure signs cancellation, but lost lease-create response never fabricates proof", async () => {
  const cancelled = harness({ preflightMarkerFailure: true });
  assert.equal((await cancelled.upload("preflight_failed")).status, 502);
  const [cancelledPath] = [...cancelled.documents.keys()].filter(path => path.startsWith("photoUploadLeases/"));
  assert.equal(cancelled.data(cancelledPath).state, "RESOLVED");
  assert.match(cancelled.data(cancelledPath).receipt, /^[0-9a-f]{64}$/);
  assert.equal(cancelled.calls.filter(call => call.url.endsWith("/image/upload")).length, 0);

  const lost = harness({ loseLeaseCreateResponse: true });
  assert.equal((await lost.upload("lost_create_response")).status, 502);
  const [lostPath] = [...lost.documents.keys()].filter(path => path.startsWith("photoUploadLeases/"));
  assert.equal(lost.data(lostPath).state, "PENDING");
  assert.equal(lost.data(lostPath).receipt, "");
  assert.equal(lost.calls.filter(call => call.url.endsWith("/image/upload")).length, 0);
});

test("malformed successful query rows cannot masquerade as an empty inventory", async () => {
  for (const malformedQueryRows of [[{ error: { message: "not an inventory" } }], [{}], [{ document: {} }]]) {
    const h = harness({ malformedQueryRows });
    await h.step();
    const reply = await h.step();
    assert.equal(reply.status, 502);
    assert.equal((await reply.json()).error.code, "DELETION_RESPONSE");
    assert.equal(h.data(`accountDeletionJobs/${UID}`), undefined);
  }
});

test("a deletion marker prevents any new Cloudinary provider POST", async () => {
  const h = harness();
  await h.step();
  const reply = await h.upload("too_late");
  assert.equal(reply.status, 409);
  assert.equal((await reply.json()).error.code, "ACCOUNT_DELETING");
  assert.equal(h.calls.filter(call => call.url.endsWith("/image/upload")).length, 0);
});

test("freeze after lease acquisition cancels with signed proof before provider POST", async () => {
  const h = harness({ freezeAfterLease: true });
  const reply = await h.upload("cancelled_before_provider");
  assert.equal(reply.status, 409);
  assert.equal(h.calls.filter(call => call.url.endsWith("/image/upload")).length, 0);
  const [path] = [...h.documents.keys()].filter(path => path.startsWith("photoUploadLeases/"));
  assert.equal(h.data(path).state, "RESOLVED");
  await h.finish();
});

test("freeze during provider operation resolves lease and reconciles registry-create orphan", async () => {
  const h = harness({ freezeDuringUpload: true });
  const reply = await h.upload("upload_raced_freeze");
  assert.equal(reply.status, 403, "Normal registry creation must remain forbidden after freeze.");
  assert.equal(h.cloud.size, 1);
  const [path] = [...h.documents.keys()].filter(key => key.startsWith("photoUploadLeases/"));
  assert.equal(h.data(path).state, "RESOLVED", "Confirmed provider outcome must drain even when registry failed.");
  assert.equal([...h.documents.keys()].filter(key => key.startsWith("photoAssets/")).length, 0);
  await h.finish();
  assert.equal(h.cloud.size, 0);
});

test("signed lease scan progresses beyond one page and forged progress cannot skip it", async () => {
  const h = harness();
  for (let i = 0; i < 23; i++) assert.ok([200, 201].includes((await h.upload("reused_listing")).status));
  await h.step();
  h.put(`accountDeletionJobs/${UID}`, { payload: JSON.stringify({ project: PROJECT, uid: UID,
    startedAt: new Date(NOW).toISOString(), phase: "VERIFY" }), receipt: "a".repeat(64) });
  const scanning = await (await h.step()).json();
  assert.equal(scanning.phase, "WAITING_UPLOADS");
  assert.equal(scanning.counts.checkedUploads, 20);
  assert.equal(JSON.parse(h.data(`accountDeletionJobs/${UID}`).payload).phase, "LEASES");
  await h.finish();
  const leaseQueries = h.calls.filter(call => call.url.endsWith(":runQuery") && call.init.body.includes("photoUploadLeases"));
  assert.ok(leaseQueries.some(call => JSON.parse(call.init.body).structuredQuery.startAt));
});

test("cascade removes own messages, preserves counterpart content, and redacts seller room safely", async () => {
  const h = harness();
  const roomPath = `chatRooms/listing_chat_${OTHER}`;
  h.put(roomPath, { buyerUid: OTHER, buyerName: "Khách mua", sellerUid: UID, sellerName: "Người xóa",
    participants: [OTHER, UID], listingId: "listing_chat", listingTitle: "Đồ riêng", listingPrice: "100.000 đ",
    listingPhotoUrl: "https://old.example/photo.jpg", postType: "DO_CU", lastMessage: "Nội dung riêng",
    lastSenderUid: UID, createdAt: new Date(NOW), updatedAt: new Date(NOW) });
  for (let i = 0; i < 24; i++) h.put(`${roomPath}/messages/own_${i}`, { senderUid: UID, senderName: "Người xóa", text: `Riêng ${i}`, sentAt: new Date(NOW) });
  h.put(`${roomPath}/messages/theirs`, { senderUid: OTHER, senderName: "Khách mua", text: "Còn hàng không?", sentAt: new Date(NOW) });
  h.put(`userProfiles/${UID}`, { displayName: "Người xóa", email: "owned@example.test" });
  const results = await h.finish();
  assert.equal(results.filter(item => item.counts.messages).length, 2);
  const room = h.data(roomPath);
  assert.deepEqual(room.participants, [OTHER]);
  assert.equal(room.sellerUid, UID);
  assert.equal(room.buyerUid, OTHER);
  assert.equal(room.sellerName, "Tài khoản đã xóa");
  assert.equal(room.sellerDeleted, true);
  assert.equal(room.listingTitle, "Tin đăng đã xóa");
  assert.equal(room.listingPrice, "");
  assert.equal(room.listingPhotoUrl, "");
  assert.equal(room.lastMessage, "");
  assert.equal(room.lastMessageId, "");
  assert.equal(h.data(`${roomPath}/messages/theirs`).text, "Còn hàng không?");
  assert.equal([...h.documents.keys()].filter(path => path.includes("/messages/own_")).length, 0);
  assert.equal(h.data(`userProfiles/${UID}`), undefined);
});

test("deleting buyer redacts only buyer identity and keeps seller snapshot", async () => {
  const h = harness();
  const path = `chatRooms/listing_${UID}`;
  h.put(path, { buyerUid: UID, buyerName: "Người mua", sellerUid: OTHER, sellerName: "Người bán",
    participants: [UID, OTHER], listingId: "listing", listingTitle: "Máy ảnh", listingPrice: "500 đ",
    listingPhotoUrl: "https://seller.example/photo.jpg", lastMessage: "Chào", lastSenderUid: OTHER,
    createdAt: new Date(NOW), updatedAt: new Date(NOW) });
  await h.finish();
  assert.equal(h.data(path).buyerDeleted, true);
  assert.equal(h.data(path).buyerName, "Tài khoản đã xóa");
  assert.equal(h.data(path).sellerName, "Người bán");
  assert.equal(h.data(path).listingTitle, "Máy ảnh");
});

test("fresh PENDING, ACTIVE and untrusted DELETED rows plus unregistered namespace orphans are purged", async () => {
  const h = harness();
  for (const state of ["PENDING", "ACTIVE", "RETIRED", "DELETED"]) {
    const listingId = `listing_${state}`;
    const photo = h.media(listingId);
    h.put(`photoAssets/${UID}~${listingId}~${HASH}~${photo.version}`, { ownerUid: UID, listingId,
      hash: HASH, publicId: photo.public_id, version: photo.version, assetId: photo.asset_id, state, createdAt: new Date(NOW) });
    if (state === "ACTIVE") h.put(`listings/${listingId}`, { sellerUid: UID, photos: [], status: "ACTIVE" });
  }
  h.media("unregistered_orphan");
  const foreign = h.media("foreign", { public_id: `loopi/${PROJECT}/listing-images/${OTHER}/listing/${HASH}`, asset_id: "foreign_asset" });
  await h.finish();
  assert.deepEqual([...h.cloud.keys()], [foreign.asset_id]);
  assert.equal(h.destroyed.length, 5);
  assert.equal([...h.documents.keys()].filter(path => path.startsWith("listings/") || path.startsWith("photoAssets/")).length, 0);
});

test("legacy Storage paths are validated and deleted before losing their listing reference", async () => {
  const h = harness();
  const path = `listing-images/${UID}/legacy_listing/${HASH}.jpg`;
  h.put("listings/legacy_listing", { sellerUid: UID, photos: [{ provider: "firebase", path }] });
  await h.finish();
  assert.deepEqual(h.storageDeletes, [path]);
  const storageIndex = h.calls.findIndex(call => call.url.startsWith("https://firebasestorage.googleapis.com/"));
  const listingDelete = h.calls.findIndex(call => call.url.endsWith(":commit") && call.init.body.includes('"delete"') && call.init.body.includes("listings/legacy_listing"));
  assert.ok(storageIndex < listingDelete);
});

test("unknown legacy paths and Storage permission errors retain listing and block readiness", async () => {
  for (const [path, storageStatus] of [[`listing-images/${OTHER}/legacy/${HASH}.jpg`, 204],
    [`listing-images/${UID}/legacy/${HASH}.jpg`, 403]]) {
    const h = harness({ storageStatus });
    h.put("listings/legacy", { sellerUid: UID, photos: [{ provider: "firebase", path }] });
    let failure;
    for (let i = 0; i < 8; i++) {
      const reply = await h.step();
      if (reply.status !== 200) { failure = reply; break; }
    }
    assert.ok(failure);
    assert.ok([403, 409].includes(failure.status));
    assert.ok(h.data("listings/legacy"));
  }
});

test("malformed, oversized or mixed invalid legacy references cause zero external deletes", async () => {
  const validPath = `listing-images/${UID}/legacy/${HASH}.jpg`;
  const anotherPath = index => `listing-images/${UID}/legacy/${index.toString(16).padStart(64, "0")}.jpg`;
  const fixtures = [
    { photos: "not-an-array" },
    { imagePaths: "not-an-array" },
    { photos: Array.from({ length: 6 }, () => ({ provider: "firebase", path: validPath })) },
    { imagePaths: Array(6).fill(validPath) },
    { photos: [{ provider: "firebase", path: validPath }], imagePaths: ["invalid-later-path"] },
    { photos: Array.from({ length: 3 }, (_, index) => ({ provider: "firebase", path: anotherPath(index) })),
      imagePaths: Array.from({ length: 3 }, (_, index) => anotherPath(index + 3)) },
  ];
  for (const data of fixtures) {
    const h = harness();
    h.put("listings/legacy", { sellerUid: UID, ...data });
    let failure;
    for (let i = 0; i < 8; i++) {
      const reply = await h.step();
      if (reply.status !== 200) { failure = reply; break; }
    }
    assert.ok(failure);
    assert.equal(failure.status, 409);
    assert.equal((await failure.json()).error.code, "LEGACY_MEDIA_UNRESOLVED");
    assert.ok(h.data("listings/legacy"));
    assert.equal(h.storageDeletes.length, 0);
    assert.equal(h.destroyed.length, 0);
  }
  const h = harness();
  const document = h.put("listings/legacy", { sellerUid: UID });
  document.fields.imagePaths = { arrayValue: { values: "malformed-wire-array" } };
  let failure;
  for (let i = 0; i < 8; i++) {
    const reply = await h.step();
    if (reply.status !== 200) { failure = reply; break; }
  }
  assert.equal(failure.status, 409);
  assert.equal(h.storageDeletes.length, 0);
  assert.ok(h.documents.has("listings/legacy"));
});

test("a forged DELETED registry row cannot spend deletion credentials on foreign metadata", async () => {
  const h = harness();
  const photo = h.media("foreign_metadata", { context: { custom: { loopi_project: "other-project", loopi_sha256: HASH } } });
  h.put(`photoAssets/${UID}~foreign_metadata~${HASH}~${photo.version}`, { ownerUid: UID, listingId: "foreign_metadata",
    hash: HASH, publicId: photo.public_id, version: photo.version, assetId: photo.asset_id, state: "DELETED", createdAt: new Date(NOW) });
  let failure;
  for (let i = 0; i < 8; i++) {
    const reply = await h.step();
    if (reply.status !== 200) { failure = reply; break; }
  }
  assert.equal(failure.status, 502);
  assert.equal(h.destroyed.length, 0);
  assert.equal(h.cloud.size, 1);
});
