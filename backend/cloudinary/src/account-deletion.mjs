/** Resumable, end-user-token-only account purge. No Firebase administrator bypass. */
const SEGMENT = /^[A-Za-z0-9_-]{1,128}$/;
const HASH = /^[0-9a-f]{64}$/;
const ATTEMPT = /^[0-9a-f]{32}$/;
const LEASE_MS = 90_000;
const PAGE = 20;
const MEDIA_PAGE = 2;

const string = value => ({ stringValue: value });
const integer = value => ({ integerValue: String(value) });
const timestamp = value => ({ timestampValue: new Date(value).toISOString() });
const value = (fields, key) => fields?.[key]?.stringValue;
const missing = result => result.status === 404 && result.value?.error?.status === "NOT_FOUND";

async function mac(secret, domain, payload) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const bytes = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(`${domain}\n${payload}`));
  return Array.from(new Uint8Array(bytes), part => part.toString(16).padStart(2, "0")).join("");
}

function equalMac(a, b) {
  if (!HASH.test(a ?? "") || !HASH.test(b ?? "")) return false;
  let difference = 0;
  for (let i = 0; i < a.length; i++) difference |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return difference === 0;
}

export function createAccountDeletion({ upstream, readDocument, fail, now, destroyCloudinary,
  validateMetadata, registryValues }) {
  const base = config => `https://firestore.googleapis.com/v1/projects/${config.project}/databases/(default)/documents`;
  const name = (config, path) => `projects/${config.project}/databases/(default)/documents/${path}`;

  function requireSuccess(result, code = "DELETION_UNAVAILABLE") {
    if (result.status === 401) fail(401, "UNAUTHENTICATED", "Hãy đăng nhập lại để tiếp tục xóa tài khoản.");
    if (result.status === 403) fail(403, "DELETION_FORBIDDEN", "Chưa thể xóa dữ liệu. Hãy xác thực lại và thử tiếp.");
    if (result.status === 429) fail(429, "RATE_LIMITED", "Dịch vụ đang bận. Hãy thử tiếp sau một phút.");
    if (result.status !== 200) fail(502, code, "Chưa thể hoàn tất xóa dữ liệu. Bạn có thể thử tiếp an toàn.");
    return result.value;
  }

  async function commit(token, config, writes) {
    return requireSuccess(await upstream(`${base(config)}:commit`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ writes }),
    }));
  }

  async function query(token, config, collection, field, op, target, limit = PAGE, cursor) {
    const slash = collection.lastIndexOf("/");
    const parent = slash < 0 ? "" : `/${collection.slice(0, slash)}`;
    const collectionId = collection.slice(slash + 1);
    const structuredQuery = { from: [{ collectionId }],
      where: { fieldFilter: { field: { fieldPath: field }, op, value: string(target) } },
      ...(cursor ? { orderBy: [{ field: { fieldPath: "__name__" }, direction: "ASCENDING" }],
        startAt: { values: [{ referenceValue: cursor }], before: false } } : {}), limit };
    const result = requireSuccess(await upstream(`${base(config)}${parent}:runQuery`, {
      method: "POST", headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ structuredQuery }),
    }));
    if (!Array.isArray(result) || result.length > limit + 1) fail(502, "DELETION_RESPONSE", "Dữ liệu xóa không hợp lệ.");
    const documents = [];
    const seen = new Set();
    const expectedPrefix = name(config, `${collection}/`);
    for (const row of result) {
      if (!row || typeof row !== "object" || Array.isArray(row)
          || Object.keys(row).some(key => !["document", "readTime", "transaction", "skippedResults", "explainMetrics"].includes(key))) {
        fail(502, "DELETION_RESPONSE", "Dữ liệu xóa không hợp lệ.");
      }
      if (row.document == null) {
        // Firestore may emit an empty-query readTime row. An arbitrary empty
        // object or an embedded error is never evidence of an empty inventory.
        if (typeof row.readTime !== "string" || !Number.isFinite(Date.parse(row.readTime))) {
          fail(502, "DELETION_RESPONSE", "Dữ liệu xóa không hợp lệ.");
        }
        continue;
      }
      const document = row.document;
      if (typeof document.name !== "string" || !document.name.startsWith(expectedPrefix)
          || !document.name.slice(expectedPrefix.length) || document.name.slice(expectedPrefix.length).includes("/")
          || typeof document.fields !== "object" || document.fields == null || Array.isArray(document.fields)
          || !Number.isFinite(Date.parse(document.updateTime)) || seen.has(document.name)) {
        fail(502, "DELETION_RESPONSE", "Dữ liệu xóa không hợp lệ.");
      }
      seen.add(document.name);
      documents.push(document);
    }
    if (documents.length > limit) fail(502, "DELETION_RESPONSE", "Dữ liệu xóa không hợp lệ.");
    return documents;
  }

  async function marker(token, uid, config) {
    const result = await readDocument(`accountDeletions/${uid}`, token, config);
    if (missing(result)) return null;
    const document = requireSuccess(result);
    if (Object.keys(document?.fields ?? {}).length !== 3
        || value(document.fields, "status") !== "DELETING"
        || Number(document.fields?.schemaVersion?.integerValue) !== 1
        || !Number.isFinite(Date.parse(document.fields?.startedAt?.timestampValue))) {
      fail(502, "DELETION_MARKER_INVALID", "Không thể xác nhận yêu cầu xóa tài khoản.");
    }
    return document;
  }

  async function assertNotDeleting(token, uid, config) {
    if (await marker(token, uid, config)) fail(409, "ACCOUNT_DELETING", "Tài khoản đang được xóa; không thể tải thêm ảnh.");
  }

  function leaseValue(document, uid, config) {
    const fields = document?.fields;
    const lease = { ownerUid: value(fields, "ownerUid"), listingId: value(fields, "listingId"),
      hash: value(fields, "hash"), publicId: value(fields, "publicId"), attemptId: value(fields, "attemptId"),
      state: value(fields, "state"), receipt: value(fields, "receipt"),
      createdAt: Date.parse(fields?.createdAt?.timestampValue), expiresAt: Date.parse(fields?.expiresAt?.timestampValue),
      name: document?.name, updateTime: document?.updateTime };
    if (Object.keys(fields ?? {}).length !== 9 || lease.ownerUid !== uid || !SEGMENT.test(lease.listingId ?? "")
        || !HASH.test(lease.hash ?? "") || !ATTEMPT.test(lease.attemptId ?? "")
        || lease.publicId !== `loopi/${config.project}/listing-images/${uid}/${lease.listingId}/${lease.hash}`
        || lease.name !== name(config, `photoUploadLeases/${uid}~${lease.attemptId}`)
        || !Number.isFinite(lease.createdAt) || !Number.isFinite(lease.expiresAt)
        || lease.expiresAt <= lease.createdAt || lease.expiresAt - lease.createdAt > LEASE_MS
        || !["PENDING", "RESOLVED"].includes(lease.state)
        || !(lease.receipt === "" || HASH.test(lease.receipt ?? ""))) {
      fail(502, "UPLOAD_LEASE_INVALID", "Chưa thể xác nhận lượt tải ảnh đang thực hiện.");
    }
    return lease;
  }

  function leasePayload(lease, config) {
    return JSON.stringify([config.project, lease.ownerUid, lease.attemptId, lease.listingId,
      lease.hash, lease.publicId, lease.createdAt, lease.expiresAt]);
  }

  async function beginUpload(token, uid, listingId, hash, config) {
    await assertNotDeleting(token, uid, config);
    const attemptId = crypto.randomUUID().replaceAll("-", "");
    const path = `photoUploadLeases/${uid}~${attemptId}`;
    // Server time is authoritative; the deadline is bounded by Rules too. A slow
    // commit fails safely rather than starting a provider operation without a lease.
    await commit(token, config, [{ update: { name: name(config, path), fields: {
      ownerUid: string(uid), listingId: string(listingId), hash: string(hash),
      publicId: string(`loopi/${config.project}/listing-images/${uid}/${listingId}/${hash}`),
      attemptId: string(attemptId), expiresAt: timestamp(now() + LEASE_MS - 5_000),
      state: string("PENDING"), receipt: string(""),
    } }, updateTransforms: [{ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" }],
    currentDocument: { exists: false } }]);
    const lease = leaseValue(requireSuccess(await readDocument(path, token, config)), uid, config);
    try {
      if (lease.expiresAt - now() < 30_000) fail(503, "UPLOAD_LEASE_EXPIRED", "Máy chủ phản hồi chậm. Hãy tải lại ảnh.");
      // A marker may have committed after lease acquisition. This code still
      // knows no provider call occurred, even if its marker check fails.
      if (await marker(token, uid, config)) {
        fail(409, "ACCOUNT_DELETING", "Tài khoản đang được xóa; không thể tải thêm ảnh.");
      }
      if (lease.expiresAt - now() < 30_000) fail(503, "UPLOAD_LEASE_EXPIRED", "Máy chủ phản hồi chậm. Hãy tải lại ảnh.");
      return lease;
    } catch (error) {
      // Only a fully read/validated committed lease can receive this proof. A
      // lost create response or failed lease read must not fabricate a receipt.
      await resolveUpload(token, lease, config).catch(() => {});
      throw error;
    }
  }

  async function resolveUpload(token, lease, config) {
    const receipt = await mac(config.secret, "LOOPI_UPLOAD_RESOLVED_V1", leasePayload(lease, config));
    await commit(token, config, [{ update: { name: lease.name,
      fields: { state: string("RESOLVED"), receipt: string(receipt) } },
    updateMask: { fieldPaths: ["state", "receipt"] } }]);
  }

  async function checkpoint(token, uid, config, startedAt) {
    const result = await readDocument(`accountDeletionJobs/${uid}`, token, config);
    if (missing(result)) return { phase: "LEASES", cursor: null };
    const document = requireSuccess(result);
    const payload = value(document?.fields, "payload");
    const receipt = value(document?.fields, "receipt");
    // Checkpoints are stored with user credentials; a client's phase/cursor is
    // never evidence that work was performed unless the Worker MAC validates.
    if (typeof payload !== "string" || payload.length > 12000
        || !equalMac(receipt, await mac(config.secret, "LOOPI_ACCOUNT_DELETE_V1", payload))) {
      return { phase: "LEASES", cursor: null };
    }
    let parsed;
    try { parsed = JSON.parse(payload); } catch { return { phase: "LEASES", cursor: null }; }
    if (parsed.project !== config.project || parsed.uid !== uid || parsed.startedAt !== startedAt
        || !["LEASES", "CHATS", "LISTINGS", "PHOTOS", "NAMESPACE", "PROFILE", "VERIFY"].includes(parsed.phase)
        || (parsed.cursor != null && (typeof parsed.cursor !== "string" || parsed.cursor.length > 600))) {
      return { phase: "LEASES", cursor: null };
    }
    return parsed;
  }

  async function save(token, uid, config, startedAt, progress) {
    const payload = JSON.stringify({ project: config.project, uid, startedAt, ...progress });
    const receipt = await mac(config.secret, "LOOPI_ACCOUNT_DELETE_V1", payload);
    await commit(token, config, [{ update: { name: name(config, `accountDeletionJobs/${uid}`),
      fields: { payload: string(payload), receipt: string(receipt) } } }]);
  }

  function result(config, uid, phase, counts = {}, ready = false) {
    return { projectId: config.project, uid, status: ready ? "READY_FOR_AUTH_DELETE" : "RUNNING",
      phase, retryAfterMs: ready ? 0 : phase === "WAITING_UPLOADS" ? 5000 : 750, counts };
  }

  async function removeDocuments(token, config, documents) {
    if (documents.length) await commit(token, config, documents.map(document => ({ delete: document.name,
      currentDocument: { updateTime: document.updateTime } })));
  }

  async function deleteLegacyReferences(token, uid, listing, config) {
    const listingId = listing.name?.split("/").at(-1);
    if (!SEGMENT.test(listingId ?? "")) fail(502, "LISTING_INVALID", "Tin đăng không hợp lệ.");
    const fields = listing.fields ?? {};
    const paths = new Set();
    const reject = () => fail(409, "LEGACY_MEDIA_UNRESOLVED", "Cần kiểm tra ảnh cũ trước khi tiếp tục xóa tài khoản.");
    const array = key => {
      if (!Object.hasOwn(fields, key)) return [];
      const typed = fields[key];
      const data = typed?.arrayValue;
      if (!typed || typeof typed !== "object" || Array.isArray(typed) || Object.keys(typed).length !== 1
          || !data || typeof data !== "object" || Array.isArray(data)
          || Object.keys(data).some(field => field !== "values")
          || (Object.hasOwn(data, "values") && !Array.isArray(data.values))) reject();
      const items = data.values ?? [];
      if (items.length > 5) reject();
      return items;
    };
    for (const photo of array("photos")) {
      const data = photo?.mapValue?.fields;
      const provider = value(data, "provider");
      if (!data || typeof data !== "object" || Array.isArray(data)) reject();
      if (provider === "firebase") {
        if (Object.keys(data).length !== 2) reject();
        paths.add(value(data, "path"));
      } else if (provider === "cloudinary") {
        const publicId = value(data, "publicId");
        const version = Number(data.version?.integerValue);
        if (Object.keys(data).length !== 4 || value(data, "cloudName") !== config.cloud
            || typeof publicId !== "string"
            || !new RegExp(`^loopi/${config.project}/listing-images/${uid}/${listingId}/[0-9a-f]{64}$`).test(publicId)
            || !Number.isSafeInteger(version) || version < 1) reject();
      } else reject();
    }
    // Old listings may retain paths separately from provider-aware photos.
    for (const item of array("imagePaths")) paths.add(item?.stringValue);
    if (paths.size > 5) reject();
    // Validate the entire batch before the first external mutation: a malformed
    // later reference must preserve every image and its source listing.
    for (const path of paths) {
      const pattern = new RegExp(`^listing-images/${uid}/${listingId}/[0-9a-f]{64}\\.jpg$`);
      if (typeof path !== "string" || !pattern.test(path)
          || typeof config.storageBucket !== "string" || !/^[a-z0-9.-]+$/.test(config.storageBucket)) {
        fail(409, "LEGACY_MEDIA_UNRESOLVED", "Chưa cấu hình đường dẫn ảnh cũ an toàn; dữ liệu chưa bị bỏ qua.");
      }
    }
    for (const path of paths) {
      const response = await upstream(`https://firebasestorage.googleapis.com/v0/b/${encodeURIComponent(config.storageBucket)}/o/${encodeURIComponent(path)}`,
        { method: "DELETE", headers: { Authorization: `Firebase ${token}` } });
      if (![200, 204, 404].includes(response.status)) requireSuccess(response, "LEGACY_MEDIA_UNAVAILABLE");
    }
  }

  async function namespace(token, uid, config, destroy) {
    const prefix = `loopi/${config.project}/listing-images/${uid}/`;
    const response = requireSuccess(await upstream(`https://api.cloudinary.com/v1_1/${config.cloud}/resources/image/upload?prefix=${encodeURIComponent(prefix)}&max_results=${MEDIA_PAGE}&context=true`,
      { headers: { Authorization: `Basic ${btoa(`${config.apiKey}:${config.secret}`)}` } }), "MEDIA_ENUMERATION_UNAVAILABLE");
    if (!Array.isArray(response?.resources) || response.resources.length > MEDIA_PAGE
        || (response.resources.length === 0 && response.next_cursor)) fail(502, "MEDIA_ENUMERATION_INVALID", "Chưa thể xác nhận kho ảnh trống.");
    if (destroy) for (const resource of response.resources) {
      const pieces = resource?.public_id?.split("/");
      if (pieces?.length !== 6 || !resource.public_id.startsWith(prefix)
          || !SEGMENT.test(pieces[4] ?? "") || !HASH.test(pieces[5] ?? "")) {
        fail(502, "MEDIA_NAMESPACE_INVALID", "Kho ảnh trả về tài nguyên không thuộc tài khoản.");
      }
      const photo = validateMetadata(resource, resource.public_id, pieces[5], config);
      await destroyCloudinary({ ...photo, hash: pieces[5] }, config);
    }
    return response.resources.length;
  }

  async function step(token, uid, config) {
    let jobMarker = await marker(token, uid, config);
    if (!jobMarker) {
      await commit(token, config, [{ update: { name: name(config, `accountDeletions/${uid}`),
        fields: { status: string("DELETING"), schemaVersion: integer(1) } },
      updateTransforms: [{ fieldPath: "startedAt", setToServerValue: "REQUEST_TIME" }], currentDocument: { exists: false } }]);
      return result(config, uid, "FREEZE");
    }
    const startedAt = jobMarker.fields.startedAt.timestampValue;
    const progress = await checkpoint(token, uid, config, startedAt);
    const advance = async phase => { await save(token, uid, config, startedAt, { phase, cursor: null }); return result(config, uid, phase); };

    if (progress.phase === "LEASES") {
      const leases = await query(token, config, "photoUploadLeases", "ownerUid", "EQUAL", uid, PAGE, progress.cursor);
      for (const document of leases) {
        const lease = leaseValue(document, uid, config);
        if (lease.createdAt > Date.parse(startedAt)) fail(502, "UPLOAD_BARRIER_INVALID", "Cần kiểm tra lượt tải ảnh trước khi xóa.");
        const expected = await mac(config.secret, "LOOPI_UPLOAD_RESOLVED_V1", leasePayload(lease, config));
        if (lease.state !== "RESOLVED" || !equalMac(lease.receipt, expected)) {
          if (lease.expiresAt <= now() || lease.state === "RESOLVED" || lease.receipt !== "") {
            fail(409, "UPLOAD_OUTCOME_UNCERTAIN", "Chưa xác định được kết quả một lượt tải ảnh. Cần hỗ trợ kiểm tra trước khi tiếp tục xóa tài khoản.");
          }
          return result(config, uid, "WAITING_UPLOADS", { unresolvedUploads: 1 });
        }
      }
      if (leases.length === PAGE) {
        await save(token, uid, config, startedAt, { phase: "LEASES", cursor: leases.at(-1).name });
        return result(config, uid, "WAITING_UPLOADS", { checkedUploads: leases.length });
      }
      return advance("CHATS");
    }

    if (progress.phase === "CHATS") {
      const rooms = await query(token, config, "chatRooms", "participants", "ARRAY_CONTAINS", uid, 1);
      if (!rooms.length) return advance("LISTINGS");
      const room = rooms[0];
      const fields = room.fields ?? {};
      const buyer = value(fields, "buyerUid") === uid;
      const seller = value(fields, "sellerUid") === uid;
      if (buyer === seller || !room.updateTime) fail(502, "CHAT_IDENTITY_INVALID", "Chưa xác nhận được dữ liệu hội thoại.");
      const path = room.name.slice(name(config, "").length);
      if (!/^chatRooms\/[A-Za-z0-9_-]{1,257}$/.test(path)) fail(502, "CHAT_IDENTITY_INVALID", "Đường dẫn hội thoại không hợp lệ.");
      const messages = await query(token, config, `${path}/messages`, "senderUid", "EQUAL", uid, PAGE);
      if (messages.some(message => value(message.fields, "senderUid") !== uid
          || !message.name.startsWith(`${room.name}/messages/`))) fail(502, "CHAT_IDENTITY_INVALID", "Tin nhắn không thuộc tài khoản.");
      if (messages.length) {
        await removeDocuments(token, config, messages);
        return result(config, uid, "CHATS", { messages: messages.length });
      }
      const changes = { [buyer ? "buyerDeleted" : "sellerDeleted"]: { booleanValue: true },
        [buyer ? "buyerName" : "sellerName"]: string("Tài khoản đã xóa"),
        participants: { arrayValue: { values: (fields.participants?.arrayValue?.values ?? [])
          .filter(participant => participant.stringValue !== uid) } },
        lastMessage: string(""), lastSenderUid: string(""), lastMessageId: string(""),
        ...(seller ? { listingTitle: string("Tin đăng đã xóa"), listingPrice: string(""), listingPhotoUrl: string("") } : {}) };
      await commit(token, config, [{ update: { name: room.name, fields: changes },
        updateMask: { fieldPaths: Object.keys(changes) },
        updateTransforms: [{ fieldPath: "updatedAt", setToServerValue: "REQUEST_TIME" }],
        currentDocument: { updateTime: room.updateTime } }]);
      return result(config, uid, "CHATS", { rooms: 1 });
    }

    if (progress.phase === "LISTINGS") {
      const listings = await query(token, config, "listings", "sellerUid", "EQUAL", uid, 1);
      if (!listings.length) return advance("PHOTOS");
      if (value(listings[0].fields, "sellerUid") !== uid) fail(502, "LISTING_INVALID", "Tin đăng không thuộc tài khoản.");
      await deleteLegacyReferences(token, uid, listings[0], config);
      await removeDocuments(token, config, listings);
      return result(config, uid, "LISTINGS", { listings: listings.length });
    }

    if (progress.phase === "PHOTOS") {
      const assets = await query(token, config, "photoAssets", "ownerUid", "EQUAL", uid, MEDIA_PAGE);
      if (!assets.length) return advance("NAMESPACE");
      for (const document of assets) {
        const entry = registryValues(document);
        const expectedId = `${uid}~${entry.listingId}~${entry.hash}~${entry.version}`;
        if (Object.keys(document.fields ?? {}).length !== 8 || entry.ownerUid !== uid
            || !SEGMENT.test(entry.listingId ?? "") || !HASH.test(entry.hash ?? "")
            || document.name !== name(config, `photoAssets/${expectedId}`)
            || entry.publicId !== `loopi/${config.project}/listing-images/${uid}/${entry.listingId}/${entry.hash}`
            || !Number.isSafeInteger(entry.version) || entry.version < 1 || !SEGMENT.test(entry.assetId ?? "")
            || !["PENDING", "ACTIVE", "RETIRED", "DELETED"].includes(entry.state)) {
          fail(502, "ASSET_REGISTRY_INVALID", "Chưa xác nhận được ảnh của tài khoản.");
        }
        const updateState = async state => commit(token, config, [{ update: { name: document.name, fields: { state: string(state) } },
          updateMask: { fieldPaths: ["state"] } }]);
        if (["PENDING", "ACTIVE"].includes(entry.state)) await updateState("RETIRED");
        // DELETED is client writable and therefore never proof provider bytes are gone.
        await destroyCloudinary(entry, config);
        if (entry.state !== "DELETED") await updateState("DELETED");
        await commit(token, config, [{ delete: document.name }]);
      }
      return result(config, uid, "PHOTOS", { photos: assets.length });
    }

    if (progress.phase === "NAMESPACE") {
      const count = await namespace(token, uid, config, true);
      if (count) return result(config, uid, "PHOTOS", { orphanPhotos: count });
      return advance("PROFILE");
    }

    if (progress.phase === "PROFILE") {
      const profile = await readDocument(`userProfiles/${uid}`, token, config);
      if (!missing(profile)) {
        const document = requireSuccess(profile);
        await removeDocuments(token, config, [document]);
      }
      return advance("VERIFY");
    }

    // Final inventories are fresh reads; checkpoint text alone never means READY.
    const inventories = [
      ["listings", "sellerUid", "EQUAL", "LISTINGS"],
      ["chatRooms", "participants", "ARRAY_CONTAINS", "CHATS"],
      ["photoAssets", "ownerUid", "EQUAL", "PHOTOS"],
    ];
    for (const [collection, field, op, phase] of inventories) {
      if ((await query(token, config, collection, field, op, uid, 1)).length) return advance(phase);
    }
    const profile = await readDocument(`userProfiles/${uid}`, token, config);
    if (!missing(profile)) { requireSuccess(profile); return advance("PROFILE"); }
    if (await namespace(token, uid, config, false)) return advance("NAMESPACE");
    return result(config, uid, "VERIFY", {}, true);
  }

  return { beginUpload, resolveUpload, assertNotDeleting, step };
}
