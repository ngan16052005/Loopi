# Loopi Cloudinary gateway — production and staging

This directory contains a dependency-free Cloudflare Worker and local tests.
Production and staging use separate Worker configurations, Firebase projects,
photo namespaces and rate bindings. No Cloudinary secret is included in Android.

## Resumable account deletion — source contract

The account-deletion source changes must be deployed together with the matching
Firestore Rules and Android client. The production deployment/status recorded in
the next section predates these changes; local test success alone is not a live
production deletion result.

`POST /v1/account-deletion/step` accepts exactly `{}` as JSON and a Firebase ID
token. The Worker verifies the actual token with `accounts:lookup`, pins project
and UID, and requires `auth_time` within five minutes. No caller-selected UID,
project, provider namespace, job or cursor is accepted. Each bounded step returns:

```json
{
  "projectId": "campusshare-bfa0b",
  "uid": "TOKEN_SUBJECT",
  "status": "RUNNING",
  "phase": "CHATS",
  "retryAfterMs": 750,
  "counts": { "messages": 20 }
}
```

The client reauthenticates before starting/resuming, pins the response identity,
and retries bounded steps. `RUNNING` phases include `FREEZE`, `WAITING_UPLOADS`,
`CHATS`, `LISTINGS`, `PHOTOS`, `NAMESPACE`, `PROFILE` and `VERIFY`.
Only `status: READY_FOR_AUTH_DELETE`, with phase `VERIFY` and retryAfterMs zero,
allows the client to delete Firebase Authentication. The Worker never deletes
Auth first. Any network/provider/permission error remains retryable or requires
explicit intervention; no failed inventory is interpreted as empty.

Deletion first creates permanent `accountDeletions/{uid}` with exactly
`{status:'DELETING',startedAt:serverTime,schemaVersion:1}`. Rules freeze normal
profile/listing writes and chat activity involving either deleting participant.
There is no rollback after this marker. The Worker uses only that end-user token
for Firestore and legacy Storage, preserving Rules. Owner-writable
`accountDeletionJobs/{uid}` stores `{payload,receipt}`; a domain-separated HMAC
binds its progress to project, UID and immutable marker timestamp. Unsigned or
altered progress restarts the conservative scan. Fresh final inventories, rather
than progress text, determine readiness.

Uploads now acquire an immutable, at most 90-second
`photoUploadLeases/{uid}~{randomAttemptId}` before any Cloudinary POST. Exact lease
fields are `ownerUid`, `listingId`, `hash`, `publicId`, `createdAt`, `expiresAt`,
`attemptId`, `state`, `receipt`. Rules reject lease creation after the marker.
The Worker rechecks the marker and remaining deadline immediately before the
provider operation. A known cancellation, validated provider success or parsed
definitive provider rejection receives a signed `RESOLVED` receipt. If deletion
races a successful upload, its receipt can resolve while normal registry
creation remains forbidden; the namespace purge catches that orphan.

An expired lease is **not** proof that an upstream upload was cancelled. Network
timeouts, malformed provider responses, 5xx outcomes and crashes before signed
resolution leave the lease unresolved. An unexpired PENDING lease returns
`WAITING_UPLOADS`. An expired unresolved lease or an invalid resolution signature
returns **409 `UPLOAD_OUTCOME_UNCERTAIN`**, stopping automatic polling and blocking
Auth deletion. Client-forged `RESOLVED` flags cannot bypass HMAC validation.
The service deliberately has no automatic time-based bypass for an uncertain
provider outcome: support/manual reconciliation must establish a proven outcome
before progress can resume. Repeated retries alone cannot resolve this condition.
Known pre-provider failures attempt signed cancellation only after reading and
validating the actual committed lease; a lost create response cannot fabricate
that proof.

Once uploads drain, the service deletes only messages authored by that UID,
then redacts their room identity and removes their participant membership.
Counterpart messages and technical buyer/seller UIDs remain for conversation
integrity; deleting a seller also clears the listing snapshot. It deletes owned
listings, retires/destroys all owned registry states including fresh PENDING and
unreferenced ACTIVE, verifies even DELETED rows against the provider, and drains
the exact configured Cloudinary UID prefix to catch unregistered assets. The
owned profile is deleted last, followed by fresh empty inventories. Registry
state alone never authorizes deletion credentials against foreign provider
metadata.

Known legacy Firebase photo references are validated against canonical
`listing-images/{uid}/{listingId}/{sha256}.jpg` paths and the environment-pinned
`FIREBASE_STORAGE_BUCKET`, then deleted with the end-user token **before** their
listing is dropped. Both legacy arrays must actually be arrays with at most five
entries each and at most five distinct Storage paths in total. All shapes and
paths are validated before the first external deletion; a malformed later path
cannot erase an earlier valid one. A permission failure or unknown path blocks progress.
The token-only service cannot list unknown legacy Storage orphans under current
Storage Rules, cannot purge quarantined legacy Firestore collections, and does
not claim to erase those inaccessible historical stores. It cannot force a
modified client to run this cascade before directly deleting its own Auth user.
There is no background administrator or unattended completion once the app
closes or its session expires; the same account resumes after reauthentication.

Technical retention is intentional: the permanent deletion marker, signed job
checkpoint and upload leases remain after Auth deletion. They contain the UID,
owned paths/hashes and integrity receipts, and retained rooms keep pseudonymous
buyer/seller UIDs and counterpart-authored messages. This is not a promise to
remove every technical identifier from all historical data or provider backups.

Receipt HMACs are domain separated from Cloudinary signatures but use the
existing `CLOUDINARY_API_SECRET` binding. **Secret rotation needs a receipt-key
history/migration or a safe drain/migration of all affected receipts before the
old verification secret is removed.** Blindly replacing that secret makes old
upload proofs unverifiable and blocks deletion; an invalid signature must never
be treated as completed cleanup. No additional administrator secret is used.

Local checks (no live deployment):

```powershell
node --test backend/cloudinary/test/gateway.test.mjs backend/cloudinary/test/account-deletion.test.mjs
$env:LOOPI_GATEWAY_TEST_PROJECT = 'campusshare-bfa0b'
node --test backend/cloudinary/test/gateway.test.mjs backend/cloudinary/test/account-deletion.test.mjs
```

The original 42 photo-protocol tests retain their provider/registry assertions;
their harness models the separately tested lease wrapper. Seventeen deletion
tests additionally cover identity/recent auth, signed checkpoint pagination,
both freeze/upload races, uncertain/forged receipts and explicit expiry errors,
known preflight cancellation versus ambiguous create, malformed query response
denial, shared-chat preservation,
all asset states and orphan reconciliation, legacy-path denial and provider
metadata forgery. These are isolated local fixtures, not real user data.

## Current production status, 19 November 2026

The dedicated production Worker `loopi-photos` is deployed at
`https://loopi-photos.loopi-firestore-tests.workers.dev`, version
`3b71ee16-6244-418b-bfe9-8d8401bec2cf`. It uses Firebase project
`campusshare-bfa0b`, Cloudinary cloud `py4nfxxx` and namespace
`loopi/campusshare-bfa0b/listing-images/...`. All three required secrets are set;
`/health` returns 200 configured and unauthenticated cleanup returns 401. Production
`listings`/`photoAssets` Rules were deployed while preserving the original profile
and legacy permission blocks. All three production composite indexes are READY.

Validation passed without skips: **95/95 production Rules tests**, **42/42 gateway
tests for each Firebase environment**, **58/58 Android unit tests**, **23/23 local
Android regression tests**, and **1/1 live production Android test** in 37.521s on
QA `emulator-5556`. The live test covered two real uploads, 1600px compression,
hash/HTTPS/Bitmap verification, retry/retention, publication and buyer read,
foreign-owner denial, one-photo retirement/deletion, retained ACTIVE photo,
stale-gallery denial and CDN404. Final cleanup deleted the QA listing and both
Auth identities, left two DELETED registry rows, and independently confirmed both
CDN URLs return 404 in `.freebuff/production-photo-live-cdn-cleanup.json`.

Android main now uses the production URL and the IDE build passed. Main APK:
`app/build/outputs/apk/debug/app-debug.apk` (`com.campus.share`), 39,125,305 bytes,
built 19 November 2026 at 10:53:40 local time. The user's emulator 5554 was
untouched; an existing main installation must be updated to this APK. The optional
REST script was syntax-checked but did not execute because approval review timed
out before process start. It created no QA accounts and does not block the
successful Android production result.

Staging remains separate at
`https://loopi-photos-staging.loopi-firestore-tests.workers.dev`. Its historical
17 November Worker version is `7017c708-a2db-487d-9ce8-a9dba501a890`; the new
registry lifecycle has **not** been live-tested on staging. Its Rules were
restored to the captured baseline after the earlier deployment attempt, and the
new `photoAssets` index was deployed. Earlier staging local results were 102 Rules,
56 JVM and 23 Android emulator tests; those are historical environment results.

`photoAssets/{uid}~{listingId}~{sha256}~{version}` stores immutable owner/listing,
hash, publicId, version, assetId and createdAt, plus the lifecycle state
`PENDING -> ACTIVE -> RETIRED -> DELETED`. The Android repository activates or
retires assets in the same Firestore transaction as publishing, editing or
deleting a listing. Retained pre-registry photos and Firebase photos remain
compatible; a new unregistered Cloudinary reference cannot be attached.

Rules prevent attachment of a registered photo unless ACTIVE and prevent an
asset from retiring while its exact reference remains on the listing. Retirement
and DELETED are terminal for that generation. To stay within Firestore's 1000
expression limit when replacing all five photos and all scalar fields together,
Rules do not independently require a listing unlink to retire its old asset.
The Android client still does so atomically. A noncompliant client can leave an
unreferenced ACTIVE row; the Worker deliberately does not delete such rows.

Authenticated lifecycle routes deployed on the production Worker:

- `POST /v1/photo-assets/cleanup` takes an empty body, queries only that UID,
  retries RETIRED deletions and transactionally retires unreferenced PENDING
  uploads after seven days. Each call deletes at most five assets.
- `DELETE /v1/photo-assets/{assetKey}` accepts only an owned RETIRED generation;
  a DELETED tombstone is an idempotent success. ACTIVE/PENDING are protected.

Deletion verifies Cloudinary metadata by immutable assetId, checks namespace,
hash and version against the registry, calls `/asset/destroy` with
`invalidate=true`, then conditionally records DELETED. A missing provider asset
allows a retry to finish its tombstone. Cleanup is opportunistic when the owner
opens Account or finishes a post operation; it is not a scheduled global sweep.

Remaining limits: validate this lifecycle on live staging; reconcile
uploads that reach Cloudinary but fail before the registry is created; reconcile
ACTIVE orphans from noncompliant clients; handle provider version/key collisions
on very rapid recreate (currently fails closed); and complete quota/load controls.
The three historical QA assets predate this registry and still need Console cleanup.

For a future staging lifecycle rollout, explicitly target staging and deploy
tested Rules together, followed by staging live validation:

```powershell
npx --offline wrangler@4 deploy --config backend/cloudinary/wrangler.jsonc
node node_modules/firebase-tools/lib/bin/firebase.js deploy --project loopi-staging --only firestore:rules --non-interactive
```

Firebase Authentication and Firestore stay in use. This gateway does not use
Firebase Functions, Firebase Admin service accounts, Firebase Storage, R2, D1,
Durable Objects, paid add-ons or a custom domain.

## API contract

`GET /v1/listing-photos/{listingId}/{sha256}` confirms a retained photo.

`POST /v1/listing-photos/{listingId}/{sha256}` accepts the actual JPEG bytes as the
body, `Content-Type: image/jpeg`, with at most 2 MiB and dimensions at most 1600 px
on either edge. `sha256` is the lowercase 64-character SHA-256 of those bytes.
`listingId` accepts `[A-Za-z0-9_-]{1,128}`. Neither route accepts query parameters.
Both require `Authorization: Bearer <Firebase ID token>`.

The gateway validates the token through Firebase `accounts:lookup`, checks its
project/issuer/expiry and matches the returned UID to its subject. User-supplied
UIDs, Cloudinary public IDs, URLs, resource types and signing parameters are never
accepted. It reads the listing through Firestore REST with the same user token,
preserving Security Rules. Only that seller may use an existing ACTIVE/SOLD
listing. A confirmed missing listing may be a new draft. Verified email is not
newly required here because existing listing Rules do not require it.

Successful response (GET 200; POST 201 for creation or 200 for an existing asset):

```json
{
  "provider": "cloudinary",
  "cloudName": "py4nfxxx",
  "publicId": "loopi/loopi-staging/listing-images/SELLER_UID/LISTING_ID/64_LOWERCASE_HEX",
  "version": 1777777777
}
```

Error response: `{"error":{"code":"PHOTO_NOT_FOUND","message":"…"}}`.
Statuses include 400 for invalid input/hash/dimensions, 401 for authentication,
403 for ownership, 404 for a missing photo/route, 405 for unsupported methods,
413 for size, 415 for media type/invalid JPEG, 429 for rate limits, and
502/503/504 for unavailable/misconfigured services. `Retry-After: 60` accompanies
429. Messages never include upstream responses, tokens or secrets.

`GET /health` only checks local configuration and required bindings. A 200 means
**configured**, not that Cloudinary, Firebase, credentials, quotas or image
delivery have passed live tests. It performs no external requests.

Uploads use a fixed Cloudinary `image/upload` endpoint, `type=upload`,
`overwrite=false`, `backup=false` and server-signed parameters. JPEG headers and
dimensions are checked locally; Cloudinary performs the actual image decoding.
SHA-256/project context and returned metadata are checked before returning the
reference. Idempotent uploads use Cloudinary's own `overwrite=false` result, avoiding
an extra Admin API check per new photo and preventing retries from overwriting a
published photograph. The separate GET retained-photo endpoint uses the Admin API.

## Configuration, without putting secrets in Android

| Worker binding | Value / source |
|---|---|
| `FIREBASE_PROJECT_ID` | `campusshare-bfa0b` in `wrangler.production.jsonc`; `loopi-staging` in `wrangler.jsonc` |
| `CLOUDINARY_CLOUD_NAME` | `py4nfxxx` |
| `FIREBASE_WEB_API_KEY` | An API key for that Worker's Firebase project, allowed to call Identity Toolkit from this backend |
| `CLOUDINARY_API_KEY` | Cloudinary Console → Settings → API Keys |
| `CLOUDINARY_API_SECRET` | Same page; set privately in a Worker secret, never send in chat |
| `ENABLE_UPLOADS` | `false` until all prerequisites are ready; `true` enables routes |
| `IP_RATE_LIMITER` | Required rate binding, 60 requests / 60 seconds per IP per location |
| `USER_RATE_LIMITER` | Required rate binding, 30 requests / 60 seconds per verified UID per location |

Do not weaken restrictions on an existing Android Firebase API key. If its
application restrictions prevent backend usage, configure a separate key for the
same Firebase project with the appropriate API restrictions. Firebase token
validation remains mandatory. Never reuse a staging key/project for production.

Rate binding namespace IDs in each config must not collide with another
application's IDs in the same Cloudflare account. Missing/broken bindings fail
closed. Cloudflare itself must supply `CF-Connecting-IP`; this Worker should not
be hosted behind an arbitrary proxy that lets callers forge that header.

## Configuration reference

1. Create a Cloudflare account and use **Workers Free**. Do not select Workers
   Paid, R2, a domain purchase, or a flow requiring billing/card details.
2. Review `wrangler.production.jsonc` for production or `wrangler.jsonc` for
   staging, especially project/cloud names and separate rate namespaces.
3. Use Wrangler 4.36 or later. Login, deployment and all three secrets have already
   completed for both current Workers. These commands document production setup;
   they do not need to be repeated for the current deployment:

```powershell
npx wrangler@4 login
npx wrangler@4 deploy --config backend/cloudinary/wrangler.production.jsonc
npx wrangler@4 secret put FIREBASE_WEB_API_KEY --config backend/cloudinary/wrangler.production.jsonc
npx wrangler@4 secret put CLOUDINARY_API_KEY --config backend/cloudinary/wrangler.production.jsonc
npx wrangler@4 secret put CLOUDINARY_API_SECRET --config backend/cloudinary/wrangler.production.jsonc
```

The secret commands prompt locally. Do not place secret values in shell arguments,
chat, screenshots, checked-in `.env` files or Android source. For a new environment,
start with `ENABLE_UPLOADS=false`, configure secrets, then enable and verify live
tests. Both checked-in configs now have `ENABLE_UPLOADS=true`. No secret is
needed in the APK. Workers outbound requests use `redirect:manual` and explicitly
reject all 3xx responses before reading them; Workers does not support `error` mode.

4. Confirm `/health` and then a real upload, retain/retry and HTTPS image delivery
   with controlled QA accounts. Verify cross-account denial and staging vs
   production isolation. Keep the user's existing signed-in app session intact.
5. Verify that the rate bindings deploy on the chosen Free account without a paid
   upgrade. The official binding documentation does not give a separate plan-price
   table; do not bypass missing bindings or approve billing to make setup succeed.

## Free-plan and release limitations

- Workers Free currently includes 100,000 requests/day across Workers and 10 ms CPU
  per request. The deployed Worker successfully processed an exact 2 MiB JPEG,
  including hashing/parsing/multipart construction and retry. This is a functional
  smoke check, not a CPU benchmark or a load/plan entitlement guarantee. No billing
  changes or paid resources were requested during setup.
- Rate binding limits are approximate and per Cloudflare location. They are not
  strict global/day/storage limits and do not prevent quota exhaustion by many
  accounts or locations. Restrict staging testers; stronger release quotas need
  additional design and validation. The 5-photo listing limit is enforced by the
  listing schema/client, not an absolute cap on uncommitted uploads to this gateway.
- The Cloudinary Admin API Free plan currently allows 500 requests/hour, shared by
  the product environment. GET confirmation of retained photos consumes that quota;
  uploads themselves use the non-rate-limited Upload API. Throttling returns 429.
- Production supports owner-scoped retirement, deletion and bounded opportunistic
  cleanup through the registry described above. App listing operations retire
  photos atomically; deleting a raw Firestore document does not trigger a server
  deletion. There is no global orphan collector or scheduler. Known unregistered
  historical QA assets still require separate Console cleanup.
- The gateway creates no scheduler. It does not
  claim commercial readiness, exhaustive moderation or automatic credit recovery.
- Keep staging and production configs/namespaces separate; do not repurpose
  `loopi-staging` for production. Health status and passing QA are not proof of
  commercial readiness, global quotas or load capacity.

## Local verification

From the repository root:

```powershell
node --test backend/cloudinary/test/gateway.test.mjs
$env:LOOPI_GATEWAY_TEST_PROJECT = 'campusshare-bfa0b'
node --test backend/cloudinary/test/gateway.test.mjs
Remove-Item Env:LOOPI_GATEWAY_TEST_PROJECT
```

Tests use only fake tokens, mocked fetch, synthetic JPEG header fixtures and local
WebCrypto. They never call Firebase or Cloudinary, sign in/out real users, send
emails, deploy code or upload an actual file. The suite has 42 passing cases per
project. The variable accepts only `loopi-staging` or `campusshare-bfa0b`; an unset
variable selects staging. Both variants passed.

## Explicit production smoke checks

Use a fresh terminal at the repository root; do not set staging and production
opt-ins together. This creates only isolated production QA accounts/listings:

```powershell
powershell.exe -NoProfile -File backend/cloudinary/test/create-fixtures.ps1
$env:LOOPI_LIVE_PRODUCTION = 'campusshare-bfa0b'
node.exe backend/cloudinary/test/live-production.mjs
```

Optional REST production status: syntax-checked, not executed. Automatic approval
review timed out before process start, including the fallback attempt; there is
no REST run report or resulting QA account. This does not block the live Android
flow verified above. When run, the script reports fixture cleanup failure rather
than silently claiming success. Do not use the user's Android session or send
verification/reset emails.

After building/installing main and test APKs on QA5556, the production Android
test requires both opt-ins and rejects the presence of `loopiLiveStaging`:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -s emulator-5556 shell am instrument -w -r `
  -e class com.campus.share.data.CloudinaryProductionIntegrationTest `
  -e loopiLiveProduction true -e loopiLivePhotos true `
  com.campus.share.test/androidx.test.runner.AndroidJUnitRunner
```

It passed 1/1 in 37.521s on 19 November 2026 as detailed above; no skips. Named
Firebase app sessions preserve the default session. Only the disposable QA
identities, listing and images are cleaned; DELETED tombstones remain. Do not
target the user's emulator 5554.

## Historical staging checks, 17 November 2026

From the repository root on Windows:

```powershell
powershell.exe -NoProfile -File backend/cloudinary/test/create-fixtures.ps1
$env:LOOPI_LIVE_STAGING = 'loopi-staging'
node backend/cloudinary/test/live-staging.mjs
```

This is separate from local tests. It creates two disposable staging accounts,
uploads exactly two known synthetic images, publishes/reads two temporary listings,
then deletes those listings and accounts. It uses isolated REST sessions and sends
no verification/reset email. It cannot change Android's signed-in user. A report
without tokens/secrets records results and exact asset IDs in `.freebuff/qa-photo-*.json`.
The successful 17 November report is
`.freebuff/qa-photo-1794921236777-91930dd3.json`. An earlier attempt failed before POST
because `redirect:error` was incompatible with Workers; its accounts were cleaned.

The two Cloudinary files from that historical run remain QA-only assets requiring
owner cleanup in Console. The current opt-in script activates/retires its registry
rows and attempts cleanup before deleting the QA identities; it retains the
identity and records a failure if cleanup cannot complete. Do not run the updated
staging script until its new Worker and Rules have been deployed together. A separate Android opt-in test,
`CloudinaryStagingIntegrationTest`, exercises the actual encoder, photo repository,
listing repository and public Bitmap decoding with named Firebase app sessions.
Staging app/test builds and all 45 staging JVM unit tests passed with the standard
Gradle wrapper after owner authorization. Local Android emulator regression also
passed all 21 cases. The live Android test passed 1/1 in 21.165 seconds on QA
emulator5556: real encoding/upload/retry/retention, Firestore roundtrip, public
HTTPS SHA-256/Bitmap decode, foreign-owner denial, exact fixture cleanup and
unchanged default Auth session. Log: `.freebuff/cloudinary-staging-android.log`.
Its one Cloudinary QA asset requires Console cleanup, recorded by public ID in
`.freebuff/cloudinary-staging-assets.log`. Those counts describe the 17 November
run. Production lifecycle validation and the distinct staging limitation are
listed above; this historical upload test does not prove staging deletion works.

## Primary references

- [Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/)
- [Workers rate bindings](https://developers.cloudflare.com/workers/runtime-apis/bindings/rate-limit/)
- [Rate binding GA](https://developers.cloudflare.com/changelog/post/2025-09-19-ratelimit-workers-ga/)
- [Cloudinary upload signatures](https://cloudinary.com/documentation/authentication_signatures)
- [Cloudinary Upload API](https://cloudinary.com/documentation/image_upload_api_reference)
- [Cloudinary quotas](https://cloudinary.com/documentation/billing_and_plans)
