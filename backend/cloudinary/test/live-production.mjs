// Explicit opt-in is required before importing the shared live QA workflow.
import assert from 'node:assert/strict';
assert.equal(process.env.LOOPI_LIVE_PRODUCTION, 'campusshare-bfa0b', 'Explicit production opt-in required.');
assert.ok(!process.env.LOOPI_LIVE_STAGING, 'Do not mix production and staging opt-ins.');
await import('./live-staging.mjs');
