/** Environment-pinned image gateway. Secrets belong in Worker bindings, never in the APK. */
import { createAccountDeletion } from "./account-deletion.mjs";
const MAX_BYTES = 2 * 1024 * 1024;
const MAX_EDGE = 1600;
const MAX_JSON = 128 * 1024;
const ORPHAN_GRACE_MS = 7 * 24 * 60 * 60 * 1000;
const MAX_CLEANUP_ASSETS = 5;
const SEGMENT = /^[A-Za-z0-9_-]{1,128}$/;
const PROJECT = /^[a-z][a-z0-9-]{4,28}[a-z0-9]$/;
const CLOUD = /^[a-zA-Z][a-zA-Z0-9-]{1,127}$/;
const ASSET_ID = /^[A-Za-z0-9_-]{1,128}$/;
const ASSET_KEY = /^[A-Za-z0-9_-]{1,128}~[A-Za-z0-9_-]{1,128}~[0-9a-f]{64}~[1-9][0-9]{0,15}$/;

class GatewayError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

function fail(status, code, message) {
  throw new GatewayError(status, code, message);
}

function json(value, status = 200, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff", ...headers },
  });
}

function configuration(env) {
  if (!PROJECT.test(env.FIREBASE_PROJECT_ID ?? "") || !CLOUD.test(env.CLOUDINARY_CLOUD_NAME ?? "")
      || !/^[A-Za-z0-9_-]{20,200}$/.test(env.FIREBASE_WEB_API_KEY ?? "")
      || !/^[0-9]{5,40}$/.test(env.CLOUDINARY_API_KEY ?? "")
      || !/^[A-Za-z0-9_-]{8,256}$/.test(env.CLOUDINARY_API_SECRET ?? "")
      || typeof env.IP_RATE_LIMITER?.limit !== "function"
      || typeof env.USER_RATE_LIMITER?.limit !== "function"
      || env.ENABLE_UPLOADS !== "true") {
    fail(503, "NOT_CONFIGURED", "Dịch vụ ảnh chưa được cấu hình hoặc đang tạm dừng.");
  }
  return { project: env.FIREBASE_PROJECT_ID, cloud: env.CLOUDINARY_CLOUD_NAME,
    firebaseKey: env.FIREBASE_WEB_API_KEY, apiKey: env.CLOUDINARY_API_KEY,
    secret: env.CLOUDINARY_API_SECRET, storageBucket: env.FIREBASE_STORAGE_BUCKET };
}

async function rateLimit(binding, key) {
  let result;
  try { result = await binding.limit({ key }); }
  catch { fail(503, "RATE_LIMIT_UNAVAILABLE", "Dịch vụ ảnh đang tạm bận. Hãy thử lại sau."); }
  if (result?.success !== true) fail(429, "RATE_LIMITED", "Bạn thao tác quá nhanh. Hãy thử lại sau một phút.");
}

/** Bounded streaming read; neither a missing nor a forged Content-Length bypasses the limit. */
async function readBounded(body, max, overflowStatus = 502, timeoutMs = 10_000) {
  if (!body) return new Uint8Array();
  const reader = body.getReader();
  // Preallocate a bounded buffer; millions of tiny stream chunks must not create
  // an unbounded array of chunk objects even when their combined bytes are small.
  const bytes = new Uint8Array(max);
  let size = 0;
  let timedOut = false;
  // Cancel the reader to settle its pending read. Racing every chunk against a
  // shared timeout promise retains one promise handler per chunk until it ends.
  const timer = setTimeout(() => {
    timedOut = true;
    void reader.cancel().catch(() => {});
  }, timeoutMs);
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (timedOut) fail(504, "TIMEOUT", "Dịch vụ ảnh phản hồi chậm. Hãy thử lại.");
      if (done) break;
      if (size + value.byteLength > max) {
        void reader.cancel().catch(() => {});
        fail(overflowStatus, overflowStatus === 413 ? "IMAGE_TOO_LARGE" : "UPSTREAM_RESPONSE",
          overflowStatus === 413 ? "Ảnh phải nhỏ hơn hoặc bằng 2 MiB." : "Dịch vụ ảnh trả về dữ liệu không hợp lệ.");
      }
      bytes.set(value, size);
      size += value.byteLength;
    }
    return bytes.slice(0, size);
  } catch (error) {
    if (timedOut) fail(504, "TIMEOUT", "Dịch vụ ảnh phản hồi chậm. Hãy thử lại.");
    throw error;
  } finally {
    clearTimeout(timer);
    reader.releaseLock();
  }
}

function jwtClaims(token, project, now) {
  const parts = token.split(".");
  if (parts.length !== 3 || !parts.every(part => /^[A-Za-z0-9_-]+$/.test(part))) {
    fail(401, "UNAUTHENTICATED", "Hãy đăng nhập lại để tải ảnh.");
  }
  let claims;
  try {
    claims = JSON.parse(atob(parts[1].replace(/-/g, "+").replace(/_/g, "/")));
  } catch { fail(401, "UNAUTHENTICATED", "Hãy đăng nhập lại để tải ảnh."); }
  // Claims are prefilters only. accounts:lookup below must validate the actual token.
  const seconds = Math.floor(now / 1000);
  if (claims.aud !== project || claims.iss !== `https://securetoken.google.com/${project}`
      || !SEGMENT.test(claims.sub ?? "") || !Number.isSafeInteger(claims.exp) || claims.exp <= seconds
      || !Number.isSafeInteger(claims.iat) || claims.iat > seconds + 60) {
    fail(401, "UNAUTHENTICATED", "Phiên đăng nhập không hợp lệ cho môi trường này.");
  }
  return claims;
}

/** Parse dimensions before upload. Cloudinary then performs the actual JPEG decoder validation. */
export function jpegDimensions(bytes) {
  if (bytes.length < 12 || bytes[0] !== 0xff || bytes[1] !== 0xd8
      || bytes.at(-2) !== 0xff || bytes.at(-1) !== 0xd9) {
    fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
  }
  let position = 2;
  let dimensions;
  while (position < bytes.length - 2) {
    if (bytes[position++] !== 0xff) fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
    while (bytes[position] === 0xff) position++;
    const marker = bytes[position++];
    if (marker === 0xda) {
      if (!dimensions) fail(415, "INVALID_IMAGE", "Ảnh JPEG thiếu thông tin kích thước.");
      return dimensions;
    }
    if (marker === 0x00 || marker === 0xd8 || marker === 0xd9 || (marker >= 0xd0 && marker <= 0xd7)) {
      fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
    }
    if (position + 2 > bytes.length) fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
    const length = bytes[position] * 256 + bytes[position + 1];
    if (length < 2 || position + length > bytes.length - 2) fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
    if (marker === 0xc0 || marker === 0xc2) {
      if (length < 8 || dimensions || bytes[position + 2] !== 8) fail(415, "INVALID_IMAGE", "Ảnh JPEG không được hỗ trợ.");
      const height = bytes[position + 3] * 256 + bytes[position + 4];
      const width = bytes[position + 5] * 256 + bytes[position + 6];
      if (width < 1 || height < 1 || width > MAX_EDGE || height > MAX_EDGE) {
        fail(400, "IMAGE_DIMENSIONS", "Cạnh dài nhất của ảnh phải nhỏ hơn hoặc bằng 1600 px.");
      }
      dimensions = { width, height };
    }
    position += length;
  }
  fail(415, "INVALID_IMAGE", "Hãy chọn ảnh JPEG hợp lệ.");
}

async function digest(textOrBytes) {
  const bytes = typeof textOrBytes === "string" ? new TextEncoder().encode(textOrBytes) : textOrBytes;
  return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", bytes)),
    part => part.toString(16).padStart(2, "0")).join("");
}

/** Cloudinary's authentication is a sorted parameter digest with an appended secret, not HMAC. */
export async function cloudinarySignature(parameters, secret) {
  return digest(Object.keys(parameters).sort().map(key => `${key}=${parameters[key]}`).join("&") + secret);
}

function validateMetadata(asset, publicId, hash, config, expected) {
  if (!asset || asset.public_id !== publicId || asset.resource_type !== "image" || asset.type !== "upload"
      || asset.format !== "jpg" || !Number.isSafeInteger(asset.version) || asset.version <= 0
      || typeof asset.asset_id !== "string" || !ASSET_ID.test(asset.asset_id)
      || !Number.isSafeInteger(asset.bytes) || asset.bytes <= 0 || asset.bytes > MAX_BYTES
      || !Number.isSafeInteger(asset.width) || !Number.isSafeInteger(asset.height)
      || asset.width < 1 || asset.width > MAX_EDGE || asset.height < 1 || asset.height > MAX_EDGE
      || asset.context?.custom?.loopi_sha256 !== hash
      || asset.context?.custom?.loopi_project !== config.project
      || (expected && (asset.bytes !== expected.bytes || asset.width !== expected.width || asset.height !== expected.height))) {
    fail(502, "INVALID_PHOTO_RESPONSE", "Không thể xác nhận ảnh trên máy chủ. Hãy thử lại.");
  }
  return { provider: "cloudinary", cloudName: config.cloud, publicId, version: asset.version, assetId: asset.asset_id };
}

function photoResponse(photo) {
  return { provider: photo.provider, cloudName: photo.cloudName, publicId: photo.publicId, version: photo.version };
}

function firestoreValue(value) {
  if (typeof value === "string") return value;
  return null;
}

function assetKey(uid, listingId, hash, version) {
  return `${uid}~${listingId}~${hash}~${version}`;
}

export function createGateway({ fetch: fetcher = globalThis.fetch, now = () => Date.now() } = {}) {
  async function upstream(url, init = {}) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 25_000);
    try {
      // Workers supports manual/follow, not redirect:error. Never follow an
      // upstream redirect: these requests contain Firebase or Cloudinary secrets.
      const response = await fetcher(url, { ...init, redirect: "manual", signal: controller.signal });
      if (response.status >= 300 && response.status < 400) {
        if (response.body) void response.body.cancel().catch(() => {});
        fail(502, "UPSTREAM_UNAVAILABLE", "Không thể kết nối dịch vụ ảnh. Hãy thử lại.");
      }
      const bytes = await readBounded(response.body, MAX_JSON);
      let value;
      try { value = bytes.length ? JSON.parse(new TextDecoder().decode(bytes)) : null; }
      catch { fail(502, "UPSTREAM_RESPONSE", "Dịch vụ ảnh trả về dữ liệu không hợp lệ."); }
      return { status: response.status, value };
    } catch (error) {
      if (error instanceof GatewayError) throw error;
      fail(controller.signal.aborted ? 504 : 502, "UPSTREAM_UNAVAILABLE", "Không thể kết nối dịch vụ ảnh. Hãy thử lại.");
    } finally { clearTimeout(timer); }
  }

  async function identity(token, config) {
    const claims = jwtClaims(token, config.project, now());
    const result = await upstream(`https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${config.firebaseKey}`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ idToken: token }),
    });
    if (result.status === 400 || result.status === 401 || result.status === 403) {
      fail(401, "UNAUTHENTICATED", "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.");
    }
    if (result.status !== 200) fail(502, "AUTH_UNAVAILABLE", "Chưa xác nhận được tài khoản. Hãy thử lại.");
    const user = result.value?.users?.length === 1 ? result.value.users[0] : null;
    if (!user || user.localId !== claims.sub || user.disabled === true || !SEGMENT.test(user.localId)) {
      fail(401, "UNAUTHENTICATED", "Tài khoản không được phép tải ảnh.");
    }
    return user.localId;
  }

  async function owner(token, uid, listingId, config) {
    const result = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents/listings/${listingId}`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    if (result.status === 404 && result.value?.error?.status === "NOT_FOUND") return null;
    if (result.status === 401) fail(401, "UNAUTHENTICATED", "Hãy đăng nhập lại để tải ảnh.");
    if (result.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền sửa ảnh của tin này.");
    if (result.status !== 200) fail(502, "LISTING_UNAVAILABLE", "Chưa xác nhận được tin đăng. Hãy thử lại.");
    if (result.value?.fields?.sellerUid?.stringValue !== uid
        || !["ACTIVE", "SOLD"].includes(result.value?.fields?.status?.stringValue)) {
      fail(403, "FORBIDDEN", "Bạn không có quyền sửa ảnh của tin này.");
    }
    return result.value.fields;
  }

  async function readDocument(path, token, config, transaction) {
    const suffix = transaction ? `?transaction=${encodeURIComponent(transaction)}` : "";
    return upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents/${path}${suffix}`,
      { headers: { Authorization: `Bearer ${token}` } });
  }

  function registryValues(document) {
    const fields = document?.fields ?? {};
    return {
      ownerUid: firestoreValue(fields.ownerUid?.stringValue),
      listingId: firestoreValue(fields.listingId?.stringValue),
      hash: firestoreValue(fields.hash?.stringValue),
      publicId: firestoreValue(fields.publicId?.stringValue),
      assetId: firestoreValue(fields.assetId?.stringValue),
      version: Number(fields.version?.integerValue),
      state: firestoreValue(fields.state?.stringValue),
      createdAt: fields.createdAt?.timestampValue,
      updateTime: document?.updateTime,
    };
  }

  function validateRegistry(document, expected, { allowRetired = false } = {}) {
    const value = registryValues(document);
    const expectedPublicId = `loopi/${expected.project}/listing-images/${expected.uid}/${expected.listingId}/${expected.hash}`;
    if (!document || Object.keys(document.fields ?? {}).length !== 8
        || value.ownerUid !== expected.uid || value.listingId !== expected.listingId
        || value.hash !== expected.hash || value.publicId !== expectedPublicId
        || !ASSET_ID.test(value.assetId ?? "")
        || (expected.assetId != null && value.assetId !== expected.assetId)
        || !Number.isSafeInteger(value.version) || value.version <= 0 || value.version !== expected.version
        || !Number.isFinite(Date.parse(value.createdAt))
        || !["PENDING", "ACTIVE", ...(allowRetired ? ["RETIRED", "DELETED"] : [])].includes(value.state)) {
      fail(502, "ASSET_REGISTRY_INVALID", "Chưa thể xác nhận quyền sở hữu ảnh. Hãy thử lại.");
    }
    return value;
  }

  async function registerPendingAsset(token, uid, listingId, photo, config) {
    const hash = photo.publicId.slice(photo.publicId.lastIndexOf("/") + 1);
    const key = assetKey(uid, listingId, hash, photo.version);
    const docPath = `photoAssets/${encodeURIComponent(key)}`;
    const expected = { project: config.project, uid, listingId, hash, version: photo.version, assetId: photo.assetId };
    const current = await readDocument(docPath, token, config);
    if (current.status === 200) {
      const entry = validateRegistry(current.value, expected, { allowRetired: true });
      if (["RETIRED", "DELETED"].includes(entry.state)) fail(409, "PHOTO_RETIRED", "Ảnh này đã được xóa. Hãy chọn lại ảnh để tải lên.");
      if (entry.state === "PENDING" && Date.parse(entry.createdAt) <= now() - ORPHAN_GRACE_MS) {
        const retired = await retirePendingIfOrphaned(token, current.value, uid, config);
        if (retired) await deleteRegistryAsset(token, retired, config);
        fail(409, "PHOTO_EXPIRED", "Ảnh tải lên đã hết hạn. Hãy thử tải lại ảnh.");
      }
      return entry;
    }
    if (current.status !== 404 || current.value?.error?.status !== "NOT_FOUND") {
      if (current.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền lưu ảnh này.");
      fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể đăng ký ảnh. Hãy thử lại.");
    }

    const fields = {
      ownerUid: { stringValue: uid }, listingId: { stringValue: listingId },
      hash: { stringValue: hash }, publicId: { stringValue: photo.publicId },
      version: { integerValue: String(photo.version) }, assetId: { stringValue: photo.assetId },
      state: { stringValue: "PENDING" },
    };
    const create = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:commit`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ writes: [{ update: {
        name: `projects/${config.project}/databases/(default)/documents/photoAssets/${key}`, fields,
      }, updateTransforms: [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }],
      currentDocument: { exists: false } }] }),
    });
    if (create.status === 200) {
      const confirmed = await readDocument(docPath, token, config);
      if (confirmed.status === 200) return validateRegistry(confirmed.value, expected);
      fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể xác nhận đăng ký ảnh. Hãy thử lại.");
    }
    if (create.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền lưu ảnh này.");
    if (create.status === 409 || create.status === 412) {
      const raced = await readDocument(docPath, token, config);
      if (raced.status === 200) {
        const entry = validateRegistry(raced.value, expected, { allowRetired: true });
        if (!["RETIRED", "DELETED"].includes(entry.state)) return entry;
        fail(409, "PHOTO_RETIRED", "Ảnh này đã được xóa. Hãy chọn lại ảnh để tải lên.");
      }
    }
    fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể đăng ký ảnh. Hãy thử lại.");
  }

  async function destroyCloudinary(entry, config) {
    // Registry rows are written with client credentials. Verify their immutable
    // asset ID and namespace against Cloudinary before using our deletion secret.
    const lookup = await upstream(`https://api.cloudinary.com/v1_1/${config.cloud}/resources/${entry.assetId}?context=true`, {
      headers: { Authorization: `Basic ${btoa(`${config.apiKey}:${config.secret}`)}` },
    });
    if (lookup.status === 404) return;
    if (lookup.status === 420 || lookup.status === 429) {
      fail(429, "PROVIDER_RATE_LIMITED", "Dịch vụ ảnh đã đạt giới hạn tạm thời. Hãy thử lại sau.");
    }
    if (lookup.status !== 200) fail(502, "DELETE_FAILED", "Chưa thể xác nhận ảnh cần dọn. Hãy thử lại sau.");
    const confirmed = validateMetadata(lookup.value, entry.publicId, entry.hash, config);
    if (confirmed.assetId !== entry.assetId || confirmed.version !== entry.version) {
      fail(502, "ASSET_REGISTRY_INVALID", "Chưa thể xác nhận quyền sở hữu ảnh. Hãy thử lại.");
    }
    const parameters = { asset_id: entry.assetId, invalidate: "true", timestamp: String(Math.floor(now() / 1000)) };
    const form = new FormData();
    for (const [key, value] of Object.entries(parameters)) form.set(key, value);
    form.set("api_key", config.apiKey);
    form.set("signature", await cloudinarySignature(parameters, config.secret));
    const response = await upstream(`https://api.cloudinary.com/v1_1/${config.cloud}/asset/destroy`, {
      method: "POST", body: form,
    });
    if (response.status === 420 || response.status === 429) {
      fail(429, "PROVIDER_RATE_LIMITED", "Dịch vụ ảnh đã đạt giới hạn tạm thời. Hãy thử lại sau.");
    }
    if (response.status !== 200 || !["ok", "not found"].includes(response.value?.result)) {
      fail(502, "DELETE_FAILED", "Chưa thể dọn ảnh. Hãy thử lại sau.");
    }
  }

  function listingReferences(fields, publicId, version) {
    const photos = fields?.photos?.arrayValue?.values;
    if (!Array.isArray(photos)) return false;
    return photos.some(photo => {
      const values = photo?.mapValue?.fields;
      return values?.provider?.stringValue === "cloudinary"
        && values.publicId?.stringValue === publicId
        && Number(values.version?.integerValue) === version;
    });
  }

  async function retirePendingIfOrphaned(token, document, uid, config) {
    const before = registryValues(document);
    if (before.ownerUid !== uid || before.state !== "PENDING"
        || !Number.isFinite(Date.parse(before.createdAt))
        || Date.parse(before.createdAt) > now() - ORPHAN_GRACE_MS || !before.updateTime) return null;
    const begin = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:beginTransaction`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ options: { readWrite: {} } }),
    });
    const transaction = begin.value?.transaction;
    if (begin.status !== 200 || typeof transaction !== "string") fail(502, "CLEANUP_UNAVAILABLE", "Chưa thể kiểm tra ảnh mồ côi.");
    const key = assetKey(uid, before.listingId, before.hash, before.version);
    let committed = false;
    try {
      const [assetRead, listingRead] = await Promise.all([
        readDocument(`photoAssets/${encodeURIComponent(key)}`, token, config, transaction),
        readDocument(`listings/${encodeURIComponent(before.listingId)}`, token, config, transaction),
      ]);
      if (assetRead.status !== 200) return null;
      const current = validateRegistry(assetRead.value, { project: config.project, uid,
        listingId: before.listingId, hash: before.hash, version: before.version, assetId: before.assetId }, { allowRetired: true });
      if (current.state !== "PENDING" || !current.updateTime
          || Date.parse(current.createdAt) > now() - ORPHAN_GRACE_MS) return null;
      if (listingRead.status === 200 && listingReferences(listingRead.value.fields, current.publicId, current.version)) return null;
      if (listingRead.status !== 200 && !(listingRead.status === 404 && listingRead.value?.error?.status === "NOT_FOUND")) {
        return null;
      }
      const commit = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:commit`, {
        method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
        body: JSON.stringify({ transaction, writes: [{
          update: { name: assetRead.value.name, fields: { state: { stringValue: "RETIRED" } } },
          updateMask: { fieldPaths: ["state"] }, currentDocument: { updateTime: current.updateTime },
        }] }),
      });
      if (commit.status === 409 || commit.status === 412) return null;
      if (commit.status !== 200) fail(502, "CLEANUP_UNAVAILABLE", "Chưa thể đánh dấu ảnh mồ côi.");
      committed = true;
      // Capture the post-commit updateTime before marking the destroyed asset DELETED.
      const retired = await readDocument(`photoAssets/${encodeURIComponent(key)}`, token, config);
      if (retired.status !== 200) fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể xác nhận trạng thái ảnh.");
      const value = validateRegistry(retired.value, { project: config.project, uid,
        listingId: before.listingId, hash: before.hash, version: before.version, assetId: before.assetId }, { allowRetired: true });
      return value.state === "RETIRED" ? retired.value : null;
    } finally {
      if (!committed) await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:rollback`, {
        method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
        body: JSON.stringify({ transaction }),
      }).catch(() => {});
    }
  }

  async function queryAssets(token, uid, state, config) {
    const queryResponse = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:runQuery`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ structuredQuery: {
        from: [{ collectionId: "photoAssets" }],
        where: { compositeFilter: { op: "AND", filters: [
          { fieldFilter: { field: { fieldPath: "ownerUid" }, op: "EQUAL", value: { stringValue: uid } } },
          { fieldFilter: { field: { fieldPath: "state" }, op: "EQUAL", value: { stringValue: state } } },
        ] } },
        ...(state === "PENDING" ? { orderBy: [{ field: { fieldPath: "createdAt" }, direction: "ASCENDING" }] } : {}),
        limit: MAX_CLEANUP_ASSETS,
      } }),
    });
    if (queryResponse.status !== 200 || !Array.isArray(queryResponse.value)) {
      if (queryResponse.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền dọn ảnh này.");
      fail(502, "CLEANUP_UNAVAILABLE", "Chưa thể tìm ảnh cần dọn. Hãy thử lại sau.");
    }
    return queryResponse.value.slice(0, MAX_CLEANUP_ASSETS);
  }

  async function deleteRegistryAsset(token, document, config) {
    const values = registryValues(document);
    if (values.state === "DELETED") return;
    if (values.state !== "RETIRED" || !values.updateTime) fail(409, "ASSET_STILL_ACTIVE", "Ảnh chưa được gỡ khỏi tin đăng.");
    await destroyCloudinary(values, config);
    const commit = await upstream(`https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents:commit`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ writes: [{
        update: { name: document.name, fields: { state: { stringValue: "DELETED" } } },
        updateMask: { fieldPaths: ["state"] }, currentDocument: { updateTime: values.updateTime },
      }] }),
    });
    if (commit.status !== 200) fail(502, "CLEANUP_UNAVAILABLE", "Ảnh đã dọn; trạng thái sẽ được thử cập nhật lại sau.");
  }

  async function cleanupAssets(token, uid, config) {
    const result = { processed: 0, deleted: 0, retired: 0, skipped: 0, scanned: 0 };
    // Separate bounded queries exclude ACTIVE/DELETED rows and let older pending
    // uploads make progress even while retired deletions are being retried.
    const rows = [...await queryAssets(token, uid, "RETIRED", config), ...await queryAssets(token, uid, "PENDING", config)];
    for (const row of rows) {
      if (result.processed >= MAX_CLEANUP_ASSETS) break;
      const document = row?.document;
      if (!document?.name) continue;
      result.scanned++;
      const values = registryValues(document);
      const key = assetKey(values.ownerUid, values.listingId, values.hash, values.version);
      const expectedName = `projects/${config.project}/databases/(default)/documents/photoAssets/${key}`;
      if (document.name !== expectedName || values.ownerUid !== uid || !SEGMENT.test(values.listingId ?? "")
          || !/^[0-9a-f]{64}$/.test(values.hash ?? "")
          || values.publicId !== `loopi/${config.project}/listing-images/${uid}/${values.listingId}/${values.hash}`
          || !Number.isSafeInteger(values.version) || values.version <= 0
          || Object.keys(document.fields ?? {}).length !== 8 || !ASSET_ID.test(values.assetId ?? "")
          || !Number.isFinite(Date.parse(values.createdAt)) || !values.updateTime) {
        result.skipped++;
        continue;
      }
      let retiredDocument = document;
      if (values.state === "PENDING") {
        retiredDocument = await retirePendingIfOrphaned(token, document, uid, config);
        if (!retiredDocument) { result.skipped++; continue; }
        result.retired++;
      } else if (values.state !== "RETIRED") {
        result.skipped++;
        continue;
      }
      await deleteRegistryAsset(token, retiredDocument, config);
      result.deleted++;
      result.processed++;
    }
    return result;
  }

  async function deleteRetiredAsset(token, uid, key, config) {
    if (!ASSET_KEY.test(key)) {
      fail(404, "NOT_FOUND", "Không tìm thấy ảnh này.");
    }
    const result = await readDocument(`photoAssets/${encodeURIComponent(key)}`, token, config);
    if (result.status === 404 && result.value?.error?.status === "NOT_FOUND") {
      fail(404, "ASSET_NOT_FOUND", "Không tìm thấy ảnh này.");
    }
    if (result.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền dọn ảnh này.");
    if (result.status !== 200) fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể xác nhận trạng thái ảnh.");
    const values = registryValues(result.value);
    if (values.ownerUid !== uid || !SEGMENT.test(values.listingId ?? "")
        || !/^[0-9a-f]{64}$/.test(values.hash ?? "") || !Number.isSafeInteger(values.version) || values.version <= 0
        || assetKey(values.ownerUid, values.listingId, values.hash, values.version) !== key
        || values.publicId !== `loopi/${config.project}/listing-images/${uid}/${values.listingId}/${values.hash}`
        || Object.keys(result.value.fields ?? {}).length !== 8
        || !ASSET_ID.test(values.assetId ?? "") || !Number.isFinite(Date.parse(values.createdAt))) {
      fail(403, "FORBIDDEN", "Bạn không có quyền dọn ảnh này.");
    }
    if (values.state === "DELETED") return { processed: 1 };
    await deleteRegistryAsset(token, result.value, config);
    return { processed: 1 };
  }

  async function existing(publicId, hash, config, expected) {
    const resourcePath = publicId.split("/").map(encodeURIComponent).join("/");
    const url = `https://api.cloudinary.com/v1_1/${config.cloud}/resources/image/upload/${resourcePath}?context=true`;
    const result = await upstream(url, { headers: { Authorization: `Basic ${btoa(`${config.apiKey}:${config.secret}`)}` } });
    if (result.status === 404) return null;
    if (result.status === 420 || result.status === 429) fail(429, "PROVIDER_RATE_LIMITED", "Dịch vụ ảnh đã đạt giới hạn tạm thời. Hãy thử lại sau.");
    if (result.status !== 200) fail(502, "PHOTO_UNAVAILABLE", "Chưa xác nhận được ảnh đã tải. Hãy thử lại.");
    return validateMetadata(result.value, publicId, hash, config, expected);
  }

  const deletion = createAccountDeletion({ upstream, readDocument, fail, now,
    destroyCloudinary, validateMetadata, registryValues });

  return {
    async fetch(request, env) {
      try {
        const url = new URL(request.url);
        if (url.pathname === "/health" && request.method === "GET" && !url.search) {
          configuration(env);
          return json({ status: "configured" });
        }
        const photoMatch = /^\/v1\/listing-photos\/([A-Za-z0-9_-]{1,128})\/([0-9a-f]{64})$/.exec(url.pathname);
        const deleteMatch = /^\/v1\/photo-assets\/([A-Za-z0-9_-]{1,128}~[A-Za-z0-9_-]{1,128}~[0-9a-f]{64}~[1-9][0-9]{0,15})$/.exec(url.pathname);
        const cleanup = url.pathname === "/v1/photo-assets/cleanup";
        const accountStep = url.pathname === "/v1/account-deletion/step";
        if ((!photoMatch && !deleteMatch && !cleanup && !accountStep) || url.search) fail(404, "NOT_FOUND", "Không tìm thấy chức năng này.");
        const allowed = photoMatch ? ["GET", "POST"] : deleteMatch ? ["DELETE"] : ["POST"];
        if (!allowed.includes(request.method)) {
          return json({ error: { code: "METHOD_NOT_ALLOWED", message: "Phương thức không được hỗ trợ." } }, 405, { Allow: allowed.join(", ") });
        }
        const config = configuration(env);
        const ip = request.headers.get("CF-Connecting-IP");
        if (!ip || ip.length > 64 || !/^[0-9A-Fa-f:.]+$/.test(ip)) fail(503, "TRUSTED_PROXY_REQUIRED", "Dịch vụ ảnh cần chạy sau Cloudflare.");
        await rateLimit(env.IP_RATE_LIMITER, `ip:${ip}`);
        const authorization = request.headers.get("Authorization") ?? "";
        if (!/^Bearer [A-Za-z0-9_.-]{20,8192}$/.test(authorization)) fail(401, "UNAUTHENTICATED", "Hãy đăng nhập để tải ảnh.");
        const token = authorization.slice(7);
        const uid = await identity(token, config);
        await rateLimit(env.USER_RATE_LIMITER, `user:${config.project}:${uid}`);
        if (accountStep) {
          const claims = jwtClaims(token, config.project, now());
          const seconds = Math.floor(now() / 1000);
          if (!Number.isSafeInteger(claims.auth_time) || claims.auth_time > seconds + 60
              || seconds - claims.auth_time > 300) {
            fail(401, "RECENT_LOGIN_REQUIRED", "Hãy xác thực lại mật khẩu để tiếp tục xóa tài khoản.");
          }
          if (request.headers.get("Content-Type")?.toLowerCase() !== "application/json") {
            fail(415, "INVALID_REQUEST", "Yêu cầu xóa tài khoản phải là JSON.");
          }
          const body = await readBounded(request.body, 128, 413, 1000);
          let parsed;
          try { parsed = JSON.parse(new TextDecoder().decode(body)); } catch { fail(400, "INVALID_REQUEST", "Yêu cầu xóa tài khoản không hợp lệ."); }
          if (!parsed || Array.isArray(parsed) || typeof parsed !== "object" || Object.keys(parsed).length !== 0) {
            fail(400, "INVALID_REQUEST", "Yêu cầu xóa tài khoản không được chứa dữ liệu định danh.");
          }
          return json(await deletion.step(token, uid, config));
        }
        if (cleanup) {
          if (request.body) {
            const bytes = await readBounded(request.body, 0, 413, 1_000);
            if (bytes.length) fail(400, "INVALID_REQUEST", "Yêu cầu dọn ảnh không hợp lệ.");
          }
          return json(await cleanupAssets(token, uid, config));
        }
        if (deleteMatch) return json(await deleteRetiredAsset(token, uid, deleteMatch[1], config));

        const [, listingId, hash] = photoMatch;
        const listingFields = await owner(token, uid, listingId, config);
        const publicId = `loopi/${config.project}/listing-images/${uid}/${listingId}/${hash}`;
        if (request.method === "GET") {
          const photo = await existing(publicId, hash, config);
          if (!photo) fail(404, "PHOTO_NOT_FOUND", "Ảnh chưa được tải lên.");
          const key = assetKey(uid, listingId, hash, photo.version);
          const registry = await readDocument(`photoAssets/${encodeURIComponent(key)}`, token, config);
          if (registry.status === 404 && registry.value?.error?.status === "NOT_FOUND") {
            // Preserve only an exact pre-registry reference already on this owner's listing.
            // A removed legacy image cannot be recovered through this exception.
            if (listingReferences(listingFields, publicId, photo.version)) return json(photoResponse(photo));
            fail(404, "PHOTO_NOT_FOUND", "Ảnh chưa được đăng ký. Hãy chọn lại ảnh.");
          }
          if (registry.status !== 200) {
            if (registry.status === 403) fail(403, "FORBIDDEN", "Bạn không có quyền đọc ảnh này.");
            fail(502, "ASSET_REGISTRY_UNAVAILABLE", "Chưa thể xác nhận trạng thái ảnh.");
          }
          const entry = validateRegistry(registry.value, { project: config.project, uid, listingId, hash,
            version: photo.version, assetId: photo.assetId }, { allowRetired: true });
          if (["RETIRED", "DELETED"].includes(entry.state)) fail(404, "PHOTO_NOT_FOUND", "Ảnh này đã được xóa.");
          if (entry.state === "PENDING" && Date.parse(entry.createdAt) <= now() - ORPHAN_GRACE_MS) {
            fail(409, "PHOTO_EXPIRED", "Ảnh tải lên đã hết hạn. Hãy thử tải lại ảnh.");
          }
          return json(photoResponse(photo));
        }
        if (request.headers.get("Content-Type")?.toLowerCase() !== "image/jpeg"
            || (request.headers.has("Content-Encoding") && request.headers.get("Content-Encoding") !== "identity")) {
          fail(415, "INVALID_IMAGE", "Chỉ hỗ trợ ảnh JPEG.");
        }
        const length = request.headers.get("Content-Length");
        if (length !== null && (!/^\d+$/.test(length) || !Number.isSafeInteger(Number(length)))) fail(400, "INVALID_LENGTH", "Kích thước ảnh không hợp lệ.");
        if (length !== null && Number(length) > MAX_BYTES) fail(413, "IMAGE_TOO_LARGE", "Ảnh phải nhỏ hơn hoặc bằng 2 MiB.");
        const bytes = await readBounded(request.body, MAX_BYTES, 413, 25_000);
        if (length !== null && bytes.length !== Number(length)) fail(400, "INVALID_LENGTH", "Kích thước ảnh không hợp lệ.");
        const dimensions = jpegDimensions(bytes);
        if (await digest(bytes) !== hash) fail(400, "HASH_MISMATCH", "Ảnh đã thay đổi. Hãy chọn lại rồi thử lại.");
        const expected = { bytes: bytes.length, ...dimensions };
        const parameters = { backup: "false", context: `loopi_sha256=${hash}|loopi_project=${config.project}`,
          overwrite: "false", public_id: publicId, timestamp: String(Math.floor(now() / 1000)), type: "upload" };
        const form = new FormData();
        for (const [key, value] of Object.entries(parameters)) form.set(key, value);
        form.set("api_key", config.apiKey);
        form.set("signature", await cloudinarySignature(parameters, config.secret));
        form.set("file", new Blob([bytes], { type: "image/jpeg" }), `${hash}.jpg`);
        const lease = await deletion.beginUpload(token, uid, listingId, hash, config);
        const uploaded = await upstream(`https://api.cloudinary.com/v1_1/${config.cloud}/image/upload`, { method: "POST", body: form });
        // A parsed definitive rejection never created an asset. Network errors,
        // timeouts, malformed responses and 5xx remain unresolved deliberately.
        if ([400, 401, 403, 404, 413, 415, 420, 429].includes(uploaded.status)) {
          await deletion.resolveUpload(token, lease, config);
        }
        if (uploaded.status === 420 || uploaded.status === 429) fail(429, "PROVIDER_RATE_LIMITED", "Dịch vụ ảnh đã đạt giới hạn tạm thời. Hãy thử lại sau.");
        if (uploaded.status !== 200) fail(502, "UPLOAD_FAILED", "Chưa tải được ảnh lên máy chủ. Hãy thử lại.");
        const photo = validateMetadata(uploaded.value, publicId, hash, config, expected);
        await deletion.resolveUpload(token, lease, config);
        const registry = await registerPendingAsset(token, uid, listingId, photo, config);
        if (registry.state === "PENDING" && Date.parse(registry.createdAt) <= now() - ORPHAN_GRACE_MS) {
          fail(409, "PHOTO_EXPIRED", "Ảnh tải lên đã hết hạn. Hãy thử tải lại ảnh.");
        }
        return json(photoResponse(photo), uploaded.value.existing === true ? 200 : 201);
      } catch (error) {
        const failure = error instanceof GatewayError ? error
          : new GatewayError(503, "SERVICE_UNAVAILABLE", "Dịch vụ ảnh đang tạm bận. Hãy thử lại.");
        return json({ error: { code: failure.code, message: failure.message } }, failure.status,
          failure.status === 429 ? { "Retry-After": "60" } : {});
      }
    },
  };
}

export default { fetch: (request, env) => createGateway().fetch(request, env) };
