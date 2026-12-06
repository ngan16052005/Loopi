import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { createGateway, cloudinarySignature, jpegDimensions } from "../src/gateway.mjs";

const PROJECT = process.env.LOOPI_GATEWAY_TEST_PROJECT ?? "loopi-staging";
assert.ok(["loopi-staging", "campusshare-bfa0b"].includes(PROJECT),
  "Only the reviewed staging or production project fixture may be tested.");
const OTHER_PROJECT = PROJECT === "loopi-staging" ? "campusshare-bfa0b" : "loopi-staging";
const UID = "seller_A";
const LISTING = "listing_123";
const NOW = Date.UTC(2026, 10, 17, 9);
const SECRET = "test_secret_not_a_real_credential";

// Header fixture for the dimension parser. Cloudinary performs full JPEG decoding in production.
function jpeg(width = 400, height = 300) {
  return new Uint8Array([0xff, 0xd8, 0xff, 0xc0, 0, 17, 8,
    height >> 8, height & 255, width >> 8, width & 255, 3,
    1, 0x11, 0, 2, 0x11, 0, 3, 0x11, 0, 0xff, 0xda, 0, 2, 0xff, 0xd9]);
}

const IMAGE = jpeg();
const HASH = createHash("sha256").update(IMAGE).digest("hex");
const PUBLIC_ID = `loopi/${PROJECT}/listing-images/${UID}/${LISTING}/${HASH}`;
const ASSET_ID = "ab".repeat(16);
const VERSION = 1777777777;
const ASSET_KEY = `${UID}~${LISTING}~${HASH}~${VERSION}`;
const ASSET_NAME = `projects/${PROJECT}/databases/(default)/documents/photoAssets/${ASSET_KEY}`;

function token(claims = {}) {
  const payload = { aud: PROJECT, iss: `https://securetoken.google.com/${PROJECT}`,
    sub: UID, exp: Math.floor(NOW / 1000) + 3600, iat: Math.floor(NOW / 1000), ...claims };
  return `${Buffer.from('{"alg":"RS256"}').toString("base64url")}.${Buffer.from(JSON.stringify(payload)).toString("base64url")}.testsignature`;
}

function env(overrides = {}) {
  return { FIREBASE_PROJECT_ID: PROJECT, CLOUDINARY_CLOUD_NAME: "py4nfxxx",
    FIREBASE_WEB_API_KEY: "not_a_real_firebase_web_api_key", CLOUDINARY_API_KEY: "123456789012345",
    CLOUDINARY_API_SECRET: SECRET, ENABLE_UPLOADS: "true",
    IP_RATE_LIMITER: { limit: async () => ({ success: true }) },
    USER_RATE_LIMITER: { limit: async () => ({ success: true }) }, ...overrides };
}

function asset(overrides = {}) {
  return { public_id: PUBLIC_ID, asset_id: ASSET_ID, resource_type: "image", type: "upload", format: "jpg", version: VERSION,
    bytes: IMAGE.length, width: 400, height: 300,
    context: { custom: { loopi_sha256: HASH, loopi_project: PROJECT } }, ...overrides };
}

function response(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: { "Content-Type": "application/json" } });
}

function request({ method = "GET", path = `/v1/listing-photos/${LISTING}/${HASH}`,
  auth = token(), body = IMAGE, headers = {} } = {}) {
  return new Request(`https://photos.example.test${path}`, { method,
    headers: { "CF-Connecting-IP": "192.0.2.1", ...(auth ? { Authorization: `Bearer ${auth}` } : {}),
      ...(method === "POST" ? { "Content-Type": "image/jpeg" } : {}), ...headers },
    ...(method === "POST" ? { body, ...(body instanceof ReadableStream ? { duplex: "half" } : {}) } : {}) });
}

function harness(queue) {
  const calls = [];
  const leaseCalls = [];
  const leases = new Map();
  const gateway = createGateway({ now: () => NOW, fetch: async (url, init) => {
    assert.equal(init.redirect, "manual", "Workers must receive manual mode so credentials never follow redirects.");
    // Existing photo protocol assertions below remain exact. The independently
    // tested upload barrier now wraps each POST, without consuming that protocol's
    // fixture queue or disguising any provider/registry network calls.
    if (url.includes("/documents/accountDeletions/")) {
      leaseCalls.push({ url, init });
      return missingRegistry();
    }
    if (url.includes("/documents/photoUploadLeases/")) {
      leaseCalls.push({ url, init });
      return response(leases.get(decodeURIComponent(url.split("/documents/")[1])));
    }
    if (url.endsWith("/documents:commit")) {
      const writes = JSON.parse(init.body).writes;
      if (writes.length === 1 && writes[0].update?.name.includes("/photoUploadLeases/")) {
        leaseCalls.push({ url, init });
        const write = writes[0];
        const path = write.update.name.split("/documents/")[1];
        if (write.currentDocument?.exists === false) {
          assert.deepEqual(write.updateTransforms, [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }]);
          leases.set(path, { name: write.update.name, updateTime: new Date(NOW).toISOString(),
            fields: { ...write.update.fields, createdAt: { timestampValue: new Date(NOW).toISOString() } } });
        } else {
          assert.ok(leases.has(path), "Resolution must follow a committed upload lease.");
          assert.match(write.update.fields.receipt.stringValue, /^[0-9a-f]{64}$/);
          leases.get(path).fields = { ...leases.get(path).fields, ...write.update.fields };
        }
        return response({});
      }
    }
    calls.push({ url, init });
    const next = queue.shift();
    assert.ok(next, `Unexpected network call to ${url}`);
    return typeof next === "function" ? next(url, init) : next;
  } });
  return { gateway, calls, leaseCalls, leases, pending: queue };
}

const authOK = () => response({ users: [{ localId: UID, emailVerified: false }] });
const missingListing = () => response({ error: { status: "NOT_FOUND" } }, 404);
const ownedListing = () => response({ fields: { sellerUid: { stringValue: UID }, status: { stringValue: "ACTIVE" } } });
const missingPhoto = () => response({ error: { message: "not found" } }, 404);
const missingRegistry = () => response({ error: { status: "NOT_FOUND" } }, 404);
function registry({ state = "PENDING", createdAt = new Date(NOW).toISOString(), fields = {}, ...overrides } = {}) {
  return { name: ASSET_NAME, updateTime: new Date(NOW).toISOString(), fields: {
    ownerUid: { stringValue: UID }, listingId: { stringValue: LISTING }, hash: { stringValue: HASH },
    publicId: { stringValue: PUBLIC_ID }, version: { integerValue: String(VERSION) }, assetId: { stringValue: ASSET_ID },
    state: { stringValue: state }, createdAt: { timestampValue: createdAt }, ...fields,
  }, ...overrides };
}

const cleanupRequest = () => request({ method: "POST", path: "/v1/photo-assets/cleanup", body: null });
const deleteRequest = () => request({ method: "DELETE", path: `/v1/photo-assets/${ASSET_KEY}` });
const olderThanGrace = () => new Date(NOW - 8 * 24 * 60 * 60 * 1000).toISOString();

test("registry creation persists immutable identity with a server timestamp and returns no private asset ID", async () => {
  const { gateway, pending } = harness([authOK(), missingListing(), response(asset()), missingRegistry(), (url, init) => {
    assert.ok(url.endsWith("/documents:commit"));
    const { writes } = JSON.parse(init.body);
    assert.equal(writes.length, 1);
    assert.equal(writes[0].update.name, ASSET_NAME);
    assert.equal(writes[0].update.fields.assetId.stringValue, ASSET_ID);
    assert.equal(writes[0].update.fields.state.stringValue, "PENDING");
    assert.equal(writes[0].update.fields.createdAt, undefined);
    assert.deepEqual(writes[0].updateTransforms, [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }]);
    assert.deepEqual(writes[0].currentDocument, { exists: false });
    return response({});
  }, response(registry())]);
  const result = await gateway.fetch(request({ method: "POST" }), env());
  assert.equal(result.status, 201);
  assert.deepEqual(Object.keys(await result.json()).sort(), ["cloudName", "provider", "publicId", "version"]);
  assert.equal(pending.length, 0);
});

test("concurrent registration retries reuse the confirmed existing registry", async () => {
  for (const conflict of [409, 412]) {
    const { gateway, calls, pending } = harness([authOK(), ownedListing(), response(asset({ existing: true })),
      missingRegistry(), response({ error: { status: "ALREADY_EXISTS" } }, conflict), response(registry({ state: "ACTIVE" }))]);
    const result = await gateway.fetch(request({ method: "POST" }), env());
    assert.equal(result.status, 200);
    assert.equal(calls.filter(call => call.url.endsWith("/documents:commit")).length, 1);
    assert.equal(pending.length, 0);
  }
});

test("retired and deleted generations can neither be recovered nor registered again", async () => {
  for (const state of ["RETIRED", "DELETED"]) {
    for (const method of ["GET", "POST"]) {
      const { gateway, calls } = harness([authOK(), ownedListing(), response(asset()), response(registry({ state }))]);
      const result = await gateway.fetch(request({ method }), env());
      assert.equal(result.status, method === "GET" ? 404 : 409);
      assert.equal(calls.length, 4);
    }
  }
});

test("direct deletion cannot delete ACTIVE or PENDING registry assets", async () => {
  for (const state of ["ACTIVE", "PENDING"]) {
    const { gateway, calls } = harness([authOK(), response(registry({ state }))]);
    const result = await gateway.fetch(deleteRequest(), env());
    assert.equal(result.status, 409);
    assert.equal((await result.json()).error.code, "ASSET_STILL_ACTIVE");
    assert.equal(calls.length, 2);
  }
});

test("retired asset deletion verifies immutable identity, invalidates CDN, and writes a conditional tombstone", async () => {
  const retired = registry({ state: "RETIRED" });
  const { gateway, pending } = harness([authOK(), response(retired), (url, init) => {
    assert.equal(url, `https://api.cloudinary.com/v1_1/py4nfxxx/resources/${ASSET_ID}?context=true`);
    assert.ok(init.headers.Authorization.startsWith("Basic "));
    return response(asset());
  }, async (url, init) => {
    assert.equal(url, "https://api.cloudinary.com/v1_1/py4nfxxx/asset/destroy");
    assert.equal(init.method, "POST");
    const form = init.body;
    assert.equal(form.get("asset_id"), ASSET_ID);
    assert.equal(form.get("public_id"), null);
    assert.equal(form.get("invalidate"), "true");
    const signed = Object.fromEntries([...form.entries()].filter(([key]) => !["api_key", "signature"].includes(key)));
    assert.equal(form.get("signature"), await cloudinarySignature(signed, SECRET));
    return response({ result: "ok" });
  }, (url, init) => {
    assert.ok(url.endsWith("/documents:commit"));
    const { writes } = JSON.parse(init.body);
    assert.deepEqual(writes, [{ update: { name: ASSET_NAME, fields: { state: { stringValue: "DELETED" } } },
      updateMask: { fieldPaths: ["state"] }, currentDocument: { updateTime: retired.updateTime } }]);
    return response({});
  }]);
  const result = await gateway.fetch(deleteRequest(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { processed: 1 });
  assert.equal(pending.length, 0);
});

test("a retry after provider deletion can finish its tombstone without destroying a replacement asset", async () => {
  const { gateway, calls, pending } = harness([authOK(), response(registry({ state: "RETIRED" })),
    missingPhoto(), response({})]);
  assert.equal((await gateway.fetch(deleteRequest(), env())).status, 200);
  assert.ok(calls[2].url.includes(`/resources/${ASSET_ID}?`));
  assert.ok(calls[3].url.endsWith("/documents:commit"));
  assert.equal(calls.filter(call => call.url.endsWith("/destroy")).length, 0);
  assert.equal(pending.length, 0);
});

test("forged or changed provider metadata never reaches destroy or marks a registry deleted", async () => {
  for (const metadata of [asset({ asset_id: "cd".repeat(16) }), asset({ version: VERSION + 1 }),
    asset({ public_id: PUBLIC_ID.replace(UID, "another_seller") }),
    asset({ context: { custom: { loopi_sha256: HASH, loopi_project: "foreign-project" } } })]) {
    const { gateway, calls } = harness([authOK(), response(registry({ state: "RETIRED" })), response(metadata)]);
    assert.equal((await gateway.fetch(deleteRequest(), env())).status, 502);
    assert.equal(calls.length, 3);
  }
});

test("a terminal tombstone is idempotent and a different owner cannot delete its asset", async () => {
  const terminal = harness([authOK(), response(registry({ state: "DELETED" }))]);
  assert.equal((await terminal.gateway.fetch(deleteRequest(), env())).status, 200);
  assert.equal(terminal.calls.length, 2);
  const foreign = harness([authOK(), response(registry({ state: "RETIRED", fields: { ownerUid: { stringValue: "another_seller" } } }))]);
  assert.equal((await foreign.gateway.fetch(deleteRequest(), env())).status, 403);
  assert.equal(foreign.calls.length, 2);
});

test("safe opaque provider asset IDs are accepted while unsafe path IDs are rejected", async () => {
  const opaqueId = "opaque-Asset_7";
  const valid = harness([authOK(), response(registry({ state: "RETIRED", fields: { assetId: { stringValue: opaqueId } } })),
    (url) => {
      assert.ok(url.endsWith(`/resources/${opaqueId}?context=true`));
      return response(asset({ asset_id: opaqueId }));
    }, (url, init) => {
      assert.ok(url.endsWith("/asset/destroy"));
      assert.equal(init.body.get("asset_id"), opaqueId);
      return response({ result: "ok" });
    }, response({})]);
  assert.equal((await valid.gateway.fetch(deleteRequest(), env())).status, 200);
  assert.equal(valid.pending.length, 0);
  const unsafe = harness([authOK(), response(registry({ state: "RETIRED", fields: { assetId: { stringValue: "../danger" } } }))]);
  assert.equal((await unsafe.gateway.fetch(deleteRequest(), env())).status, 403);
  assert.equal(unsafe.calls.length, 2);
});

test("an exact pre-registry photo already on the owner's listing can still be viewed without writing a registry", async () => {
  const listing = response({ fields: { sellerUid: { stringValue: UID }, status: { stringValue: "ACTIVE" },
    photos: { arrayValue: { values: [{ mapValue: { fields: {
      provider: { stringValue: "cloudinary" }, cloudName: { stringValue: "py4nfxxx" },
      publicId: { stringValue: PUBLIC_ID }, version: { integerValue: String(VERSION) },
    } } }] } },
  } });
  const { gateway, calls, pending } = harness([authOK(), listing, response(asset()), missingRegistry()]);
  const result = await gateway.fetch(request(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { provider: "cloudinary", cloudName: "py4nfxxx", publicId: PUBLIC_ID, version: VERSION });
  assert.equal(calls.length, 4);
  assert.ok(calls.every(call => call.init.method !== "POST" || call.url.includes("accounts:lookup")));
  assert.equal(pending.length, 0);
});

test("pre-registry recovery rejects drafts, unreferenced photos, wrong versions, and existing retired rows", async () => {
  const listingFor = version => response({ fields: { sellerUid: { stringValue: UID }, status: { stringValue: "ACTIVE" },
    photos: { arrayValue: { values: [{ mapValue: { fields: {
      provider: { stringValue: "cloudinary" }, cloudName: { stringValue: "py4nfxxx" },
      publicId: { stringValue: PUBLIC_ID }, version: { integerValue: String(version) },
    } } }] } },
  } });
  for (const [listing, row] of [[missingListing(), missingRegistry()], [ownedListing(), missingRegistry()],
    [listingFor(VERSION + 1), missingRegistry()], [listingFor(VERSION), response(registry({ state: "RETIRED" }))]]) {
    const { gateway, calls, pending } = harness([authOK(), listing, response(asset()), row]);
    const result = await gateway.fetch(request(), env());
    assert.equal(result.status, 404);
    assert.equal(calls.length, 4);
    assert.equal(pending.length, 0);
  }
});

test("cleanup queries only the current owner's bounded retired and oldest pending assets", async () => {
  const queries = [];
  const check = (url, init) => {
    assert.ok(url.endsWith("/documents:runQuery"));
    assert.equal(init.headers.Authorization, `Bearer ${token()}`);
    const query = JSON.parse(init.body).structuredQuery;
    assert.deepEqual(query.from, [{ collectionId: "photoAssets" }]);
    assert.equal(query.limit, 5);
    assert.deepEqual(query.where.compositeFilter.filters[0], { fieldFilter: {
      field: { fieldPath: "ownerUid" }, op: "EQUAL", value: { stringValue: UID },
    } });
    queries.push(query);
    return response([]);
  };
  const { gateway, calls } = harness([authOK(), check, check]);
  const result = await gateway.fetch(cleanupRequest(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { processed: 0, deleted: 0, retired: 0, skipped: 0, scanned: 0 });
  assert.deepEqual(queries.map(query => query.where.compositeFilter.filters[1].fieldFilter.value.stringValue), ["RETIRED", "PENDING"]);
  assert.deepEqual(queries[1].orderBy, [{ field: { fieldPath: "createdAt" }, direction: "ASCENDING" }]);
  assert.equal(calls.length, 3);
});

test("fresh pending uploads are preserved during the seven day grace period", async () => {
  const { gateway, calls } = harness([authOK(), response([]), response([{ document: registry({
    createdAt: new Date(NOW - 7 * 24 * 60 * 60 * 1000 + 1).toISOString(),
  }) }])]);
  const result = await gateway.fetch(cleanupRequest(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { processed: 0, deleted: 0, retired: 0, skipped: 1, scanned: 1 });
  assert.equal(calls.length, 3);
});

test("expired pending cleanup atomically retires only an unreferenced generation before deletion", async () => {
  const old = registry({ createdAt: olderThanGrace() });
  const retired = registry({ createdAt: olderThanGrace(), state: "RETIRED", updateTime: new Date(NOW + 1).toISOString() });
  const { gateway, calls, pending } = harness([authOK(), response([]), response([{ document: old }]),
    response({ transaction: "qa_transaction" }), (url) => {
      assert.ok(url.includes(`/photoAssets/${ASSET_KEY}?transaction=qa_transaction`));
      return response(old);
    }, (url) => {
      assert.ok(url.includes(`/listings/${LISTING}?transaction=qa_transaction`));
      return missingListing();
    }, (url, init) => {
      const commit = JSON.parse(init.body);
      assert.equal(commit.transaction, "qa_transaction");
      assert.deepEqual(commit.writes[0].update.fields, { state: { stringValue: "RETIRED" } });
      assert.deepEqual(commit.writes[0].currentDocument, { updateTime: old.updateTime });
      return response({});
    }, response(retired), response(asset()), response({ result: "ok" }), (url, init) => {
      const write = JSON.parse(init.body).writes[0];
      assert.equal(write.update.fields.state.stringValue, "DELETED");
      assert.equal(write.currentDocument.updateTime, retired.updateTime);
      return response({});
    }]);
  const result = await gateway.fetch(cleanupRequest(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { processed: 1, deleted: 1, retired: 1, skipped: 0, scanned: 1 });
  assert.equal(calls.length, 11);
  assert.equal(pending.length, 0);
});

test("a concurrent activation or still-referenced pending upload is rolled back and never deleted", async () => {
  const old = registry({ createdAt: olderThanGrace() });
  const referenced = { fields: { photos: { arrayValue: { values: [{ mapValue: { fields: {
    provider: { stringValue: "cloudinary" }, publicId: { stringValue: PUBLIC_ID }, version: { integerValue: String(VERSION) },
  } } }] } } } };
  for (const [current, listing] of [[registry({ state: "ACTIVE", createdAt: olderThanGrace() }), missingListing()], [old, response(referenced)]]) {
    const { gateway, calls, pending } = harness([authOK(), response([]), response([{ document: old }]),
      response({ transaction: "qa_transaction" }), response(current), listing, (url, init) => {
        assert.ok(url.endsWith("/documents:rollback"));
        assert.deepEqual(JSON.parse(init.body), { transaction: "qa_transaction" });
        return response({});
      }]);
    const result = await gateway.fetch(cleanupRequest(), env());
    assert.equal(result.status, 200);
    assert.equal((await result.json()).processed, 0);
    assert.equal(calls.length, 7);
    assert.equal(pending.length, 0);
  }
});

test("cleanup never exceeds five deletions even if a query returns excess rows", async () => {
  const rows = Array.from({ length: 8 }, () => ({ document: registry({ state: "RETIRED" }) }));
  const queue = [authOK(), response(rows), response(rows)];
  for (let i = 0; i < 5; i++) queue.push(missingPhoto(), response({}));
  const { gateway, calls, pending } = harness(queue);
  const result = await gateway.fetch(cleanupRequest(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { processed: 5, deleted: 5, retired: 0, skipped: 0, scanned: 5 });
  assert.equal(calls.length, 13);
  assert.equal(pending.length, 0);
});

test("health is generic, disabled by default, and does not expose credentials", async () => {
  const { gateway, calls } = harness([]);
  const disabled = await gateway.fetch(request({ path: "/health" }), env({ ENABLE_UPLOADS: "false" }));
  assert.equal(disabled.status, 503);
  assert.ok(!(await disabled.text()).includes(SECRET));
  const ready = await gateway.fetch(request({ path: "/health" }), env());
  assert.deepEqual(await ready.json(), { status: "configured" });
  assert.equal(calls.length, 0);
});

test("unknown routes, query parameters, traversal, uppercase hashes and deletion are denied", async () => {
  const { gateway, calls } = harness([]);
  for (const path of ["/v1/listing-photos/../other", `/v1/listing-photos/${LISTING}/${HASH}?secret=x`,
    `/v1/listing-photos/${LISTING}/${HASH.toUpperCase()}`]) {
    assert.equal((await gateway.fetch(request({ path }), env())).status, 404);
  }
  const deletion = await gateway.fetch(request({ method: "DELETE" }), env());
  assert.equal(deletion.status, 405);
  assert.equal(deletion.headers.get("Allow"), "GET, POST");
  assert.equal(calls.length, 0);
});

test("missing backend secrets or rate limiter bindings fail closed", async () => {
  const { gateway, calls } = harness([]);
  for (const missing of ["FIREBASE_WEB_API_KEY", "CLOUDINARY_API_SECRET", "IP_RATE_LIMITER", "USER_RATE_LIMITER"]) {
    assert.equal((await gateway.fetch(request(), env({ [missing]: undefined }))).status, 503);
  }
  assert.equal(calls.length, 0);
});

test("requires Cloudflare proxy identity and applies IP limiter before network requests", async () => {
  const { gateway, calls } = harness([]);
  assert.equal((await gateway.fetch(request({ headers: { "CF-Connecting-IP": "" } }), env())).status, 503);
  const limited = await gateway.fetch(request(), env({ IP_RATE_LIMITER: { limit: async () => ({ success: false }) } }));
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get("Retry-After"), "60");
  assert.equal(calls.length, 0);
});

test("missing, expired, malformed and cross-project tokens fail before account lookup", async () => {
  const { gateway, calls } = harness([]);
  for (const auth of [null, "malformed_token_0123456789", token({ exp: Math.floor(NOW / 1000) - 1 }),
    token({ aud: OTHER_PROJECT }), token({ iss: "https://evil.example" }), token({ sub: "../another" })]) {
    assert.equal((await gateway.fetch(request({ auth }), env())).status, 401);
  }
  assert.equal(calls.length, 0);
});

test("untrusted JWT claims never substitute for authoritative Firebase validation", async () => {
  for (const authResponse of [response({ error: { message: "INVALID_ID_TOKEN" } }, 400),
    response({ users: [{ localId: "different" }] }), response({ users: [{ localId: UID, disabled: true }] }),
    response({ users: "malformed" }), response({ users: [{ localId: UID }, { localId: "extra" }] }),
    response({ users: [{ localId: "another_project_uid" }] })]) {
    const { gateway, calls } = harness([authResponse]);
    assert.equal((await gateway.fetch(request(), env())).status, 401);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].init.method, "POST");
    assert.equal(JSON.parse(calls[0].init.body).idToken, token());
  }
});

test("Cloudinary signature matches the documented sorted parameters plus secret digest", async () => {
  const params = { timestamp: "1315060510", public_id: "sample", overwrite: "false" };
  const canonical = "overwrite=false&public_id=sample&timestamp=1315060510abcd";
  const expected = createHash("sha256").update(canonical).digest("hex");
  assert.equal(await cloudinarySignature(params, "abcd"), expected);
  assert.notEqual(await cloudinarySignature({ ...params, timestamp: "1315060511" }, "abcd"), expected);
});

test("user limiter applies after identity lookup and before Firestore or Cloudinary", async () => {
  const { gateway, calls } = harness([authOK()]);
  let key;
  const result = await gateway.fetch(request(), env({ USER_RATE_LIMITER: { limit: async input => {
    key = input.key; return { success: false };
  } } }));
  assert.equal(result.status, 429);
  assert.equal(key, `user:${PROJECT}:${UID}`);
  assert.equal(calls.length, 1);
});

test("other seller's ACTIVE listing is rejected even though public read succeeds", async () => {
  const { gateway, calls } = harness([authOK(), response({ fields: {
    sellerUid: { stringValue: "other_seller" }, status: { stringValue: "ACTIVE" },
  } })]);
  assert.equal((await gateway.fetch(request(), env())).status, 403);
  assert.equal(calls.length, 2);
  assert.equal(calls[1].init.headers.Authorization, `Bearer ${token()}`);
});

test("Firestore denied or ambiguous missing response never grants draft ownership", async () => {
  for (const firestore of [response({ error: { status: "PERMISSION_DENIED" } }, 403), response({}, 404)]) {
    const { gateway, calls } = harness([authOK(), firestore]);
    const result = await gateway.fetch(request(), env());
    assert.ok(result.status === 403 || result.status === 502);
    assert.equal(calls.length, 2);
  }
});

test("GET returns only canonical immutable reference for own confirmed photo", async () => {
  const { gateway, calls } = harness([authOK(), ownedListing(), response(asset()), response(registry())]);
  const result = await gateway.fetch(request(), env());
  assert.equal(result.status, 200);
  assert.deepEqual(await result.json(), { provider: "cloudinary", cloudName: "py4nfxxx", publicId: PUBLIC_ID, version: 1777777777 });
  assert.ok(calls[2].url.endsWith(`/resources/image/upload/${PUBLIC_ID}?context=true`));
  assert.ok(calls[2].init.headers.Authorization.startsWith("Basic "));
  assert.equal(result.headers.get("Cache-Control"), "no-store");
});

test("GET a draft's missing photo returns 404 without uploading anything", async () => {
  const { gateway, calls } = harness([authOK(), missingListing(), missingPhoto()]);
  const result = await gateway.fetch(request(), env());
  assert.equal(result.status, 404);
  assert.equal((await result.json()).error.code, "PHOTO_NOT_FOUND");
  assert.equal(calls.length, 3);
});

test("POST validates bytes and proxies signed immutable JPEG; no client can select raw/video/public ID", async () => {
  const { gateway, calls, pending } = harness([authOK(), missingListing(), async (url, init) => {
    assert.equal(url, "https://api.cloudinary.com/v1_1/py4nfxxx/image/upload");
    const form = init.body;
    assert.ok(form instanceof FormData);
    assert.equal(form.get("public_id"), PUBLIC_ID);
    assert.equal(form.get("overwrite"), "false");
    assert.equal(form.get("backup"), "false");
    assert.equal(form.get("type"), "upload");
    assert.equal(form.get("file").type, "image/jpeg");
    assert.deepEqual(new Uint8Array(await form.get("file").arrayBuffer()), IMAGE);
    const signed = Object.fromEntries([...form.entries()].filter(([key]) => !["file", "api_key", "signature"].includes(key)));
    assert.equal(form.get("signature"), await cloudinarySignature(signed, SECRET));
    return response(asset());
  }, missingRegistry(), response({}), response(registry())]);
  const result = await gateway.fetch(request({ method: "POST" }), env());
  assert.equal(result.status, 201);
  assert.equal((await result.json()).publicId, PUBLIC_ID);
  assert.equal(calls.length, 6);
  assert.equal(pending.length, 0);
});

test("POST retry reuses matching server asset and never overwrites", async () => {
  const { gateway, calls } = harness([authOK(), ownedListing(), response({ ...asset(), existing: true }), response(registry())]);
  const result = await gateway.fetch(request({ method: "POST" }), env());
  assert.equal(result.status, 200);
  assert.equal(calls.length, 4);
  assert.equal(calls[2].url, "https://api.cloudinary.com/v1_1/py4nfxxx/image/upload");
  assert.equal(calls[2].init.body.get("overwrite"), "false");
});

test("POST rejects forged hash and invalid JPEG before Cloudinary", async () => {
  for (const options of [{ body: new Uint8Array([1, 2, 3]) }, { path: `/v1/listing-photos/${LISTING}/${"a".repeat(64)}` }]) {
    const { gateway, calls } = harness([authOK(), missingListing()]);
    const result = await gateway.fetch(request({ method: "POST", ...options }), env());
    assert.ok(result.status === 400 || result.status === 415);
    assert.equal(calls.length, 2);
  }
});

test("POST enforces declared and actual byte limits including missing Content-Length", async () => {
  for (const options of [{ headers: { "Content-Length": String(2 * 1024 * 1024 + 1) } },
    { body: new Uint8Array(2 * 1024 * 1024 + 1) }]) {
    const { gateway, calls } = harness([authOK(), missingListing()]);
    assert.equal((await gateway.fetch(request({ method: "POST", ...options }), env())).status, 413);
    assert.equal(calls.length, 2);
  }
});

test("POST rejects wrong media type, encoded payload and mismatched Content-Length", async () => {
  for (const headers of [{ "Content-Type": "video/mp4" }, { "Content-Encoding": "gzip" },
    { "Content-Length": "10" }, { "Content-Length": "abc" }]) {
    const { gateway, calls } = harness([authOK(), missingListing()]);
    const result = await gateway.fetch(request({ method: "POST", headers }), env());
    assert.ok(result.status === 400 || result.status === 415);
    assert.equal(calls.length, 2);
  }
});

test("dimension parser accepts baseline/progressive headers and rejects oversized/truncated images", () => {
  assert.deepEqual(jpegDimensions(IMAGE), { width: 400, height: 300 });
  const progressive = jpeg(); progressive[3] = 0xc2;
  assert.deepEqual(jpegDimensions(progressive), { width: 400, height: 300 });
  for (const invalid of [jpeg(1601, 300), jpeg(0, 300), IMAGE.slice(0, -1), new Uint8Array([0xff, 0xd8, 0xff, 0xd9])]) {
    assert.throws(() => jpegDimensions(invalid));
  }
});

test("malformed, foreign, non-JPEG and hashless Cloudinary assets cannot be published", async () => {
  for (const overrides of [{ public_id: "other/photo" }, { type: "private" }, { resource_type: "video" },
    { format: "png" }, { version: "123" }, { version: -1 }, { bytes: 0 }, { width: 2000 }, { context: {} }]) {
    const { gateway } = harness([authOK(), ownedListing(), response(asset(overrides))]);
    assert.equal((await gateway.fetch(request(), env())).status, 502);
  }
});

test("upstream failures are sanitized and oversized JSON is bounded", async () => {
  for (const upstream of [new Response(SECRET, { status: 500 }), response({ debug: SECRET, padding: "x".repeat(140 * 1024) })]) {
    const { gateway } = harness([upstream]);
    const result = await gateway.fetch(request(), env());
    assert.equal(result.status, 502);
    assert.ok(!(await result.text()).includes(SECRET));
  }
});

test("upstream redirects are rejected without reading or following their bodies", async () => {
  for (const status of [300, 301, 302, 303, 307, 308]) {
    let reads = 0;
    let cancellations = 0;
    const body = new ReadableStream({
      pull() { reads++; return new Promise(() => {}); },
      cancel() { cancellations++; return new Promise(() => {}); },
    }, { highWaterMark: 0 });
    const redirected = new Response(body, { status,
      headers: { Location: "https://untrusted.example.test/collect" } });
    const { gateway, calls } = harness([redirected]);
    const result = await gateway.fetch(request(), env());
    assert.equal(result.status, 502);
    assert.equal((await result.json()).error.code, "UPSTREAM_UNAVAILABLE");
    assert.equal(reads, 0);
    assert.equal(cancellations, 1);
    assert.equal(calls.length, 1, "Firebase token must never be sent to a redirect target.");
    assert.equal(calls[0].init.redirect, "manual");
  }
});

test("Cloudinary redirect cannot forward Admin credentials or signed upload data", async () => {
  for (const method of ["GET", "POST"]) {
    const redirected = response({ debug: SECRET }, 307);
    redirected.headers.set("Location", "https://untrusted.example.test/collect");
    const { gateway, calls } = harness([authOK(), ownedListing(), redirected]);
    const result = await gateway.fetch(request({ method }), env());
    assert.equal(result.status, 502);
    assert.ok(!(await result.text()).includes(SECRET));
    assert.equal(calls.length, 3, "Cloudinary credentials must never be sent to a redirect target.");
    assert.equal(calls[2].init.redirect, "manual");
  }
});

test("stalled upstream body times out and releases the reader without waiting for cancellation", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let startRead;
  const reading = new Promise(resolve => { startRead = resolve; });
  let cancellations = 0;
  const body = new ReadableStream({
    pull() { startRead(); return new Promise(() => {}); },
    cancel() { cancellations++; return new Promise(() => {}); },
  }, { highWaterMark: 0 });
  const { gateway, calls } = harness([new Response(body)]);
  const pending = gateway.fetch(request(), env());
  await reading;
  t.mock.timers.tick(9_999);
  assert.equal(cancellations, 0);
  t.mock.timers.tick(1);
  const result = await pending;
  assert.equal(result.status, 504);
  assert.equal((await result.json()).error.code, "TIMEOUT");
  assert.equal(cancellations, 1);
  assert.equal(body.locked, false);
  assert.equal(calls.length, 1);
});

test("stalled image body times out before Cloudinary and releases the reader", async t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let startRead;
  const reading = new Promise(resolve => { startRead = resolve; });
  let cancellations = 0;
  const body = new ReadableStream({
    pull() { startRead(); return new Promise(() => {}); },
    cancel() { cancellations++; return new Promise(() => {}); },
  }, { highWaterMark: 0 });
  const { gateway, calls } = harness([authOK(), missingListing()]);
  const pending = gateway.fetch(request({ method: "POST", body }), env());
  await reading;
  t.mock.timers.tick(24_999);
  assert.equal(cancellations, 0);
  t.mock.timers.tick(1);
  const result = await pending;
  assert.equal(result.status, 504);
  assert.equal((await result.json()).error.code, "TIMEOUT");
  assert.equal(cancellations, 1);
  assert.equal(body.locked, false);
  assert.equal(calls.length, 2);
});

test("Cloudinary Admin API exhaustion is returned as retryable 429", async () => {
  const { gateway } = harness([authOK(), ownedListing(), response({ error: { message: "Rate limit" } }, 420)]);
  const result = await gateway.fetch(request(), env());
  assert.equal(result.status, 429);
  assert.equal((await result.json()).error.code, "PROVIDER_RATE_LIMITED");
});

test("network exceptions and limiter errors fail closed without exposing details", async () => {
  const { gateway } = harness([() => { throw new Error(`unsafe ${SECRET}`); }]);
  const network = await gateway.fetch(request(), env());
  assert.equal(network.status, 502);
  assert.ok(!(await network.text()).includes(SECRET));
  const limited = await gateway.fetch(request(), env({ IP_RATE_LIMITER: { limit: async () => { throw new Error(SECRET); } } }));
  assert.equal(limited.status, 503);
  assert.ok(!(await limited.text()).includes(SECRET));
});
