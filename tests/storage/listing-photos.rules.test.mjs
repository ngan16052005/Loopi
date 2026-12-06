import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { ref, uploadBytes, getBytes, listAll, deleteObject, updateMetadata } from 'firebase/storage';

const projectId = 'demo-loopi-rules';
const endpoint = process.env.FIREBASE_STORAGE_EMULATOR_HOST || '';
const match = /^(127\.0\.0\.1|localhost):([0-9]+)$/.exec(endpoint);
assert.ok(match, 'Run npm run test:storage; an explicit local Storage Emulator is required.');
assert.ok(Number(match[2]) > 0 && Number(match[2]) < 65536);
const hash = 'a'.repeat(64);
let path;
let sequence = 0;
const jpeg = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0xff, 0xd9]);
const metadata = {contentType:'image/jpeg'};
let environment;
let sellerA;
let sellerB;
let guest;

describe('Loopi product photo rules (Storage Emulator only)', {concurrency:false}, () => {
  before(async () => {
    environment = await initializeTestEnvironment({projectId, storage:{host:match[1],port:Number(match[2]),
      rules:await readFile(new URL('../../storage.rules',import.meta.url),'utf8')}});
    sellerA = environment.authenticatedContext('seller-a').storage(`gs://${projectId}.appspot.com`);
    sellerB = environment.authenticatedContext('seller-b').storage(`gs://${projectId}.appspot.com`);
    guest = environment.unauthenticatedContext().storage(`gs://${projectId}.appspot.com`);
  });
  beforeEach(() => { path = `listing-images/seller-a/listing-test-${++sequence}/${hash}.jpg`; });
  after(async () => { if(environment) await environment.cleanup(); });

  test('owner can upload a product JPEG and a guest can read it', async () => {
    await assertSucceeds(uploadBytes(ref(sellerA,path),jpeg,metadata));
    assert.deepEqual(new Uint8Array(await assertSucceeds(getBytes(ref(guest,path)))),jpeg);
  });
  test('canonical public media URL loads without a download token', async () => {
    await assertSucceeds(uploadBytes(ref(sellerA,path),jpeg,metadata));
    const media = await fetch(`http://${endpoint}/v0/b/${projectId}.appspot.com/o/${encodeURIComponent(path)}?alt=media`);
    assert.equal(media.status,200);
    assert.deepEqual(new Uint8Array(await media.arrayBuffer()),jpeg);
  });
  test('guest and another account cannot upload in the seller namespace', async () => {
    await assertFails(uploadBytes(ref(guest,path),jpeg,metadata));
    await assertFails(uploadBytes(ref(sellerB,path),jpeg,metadata));
  });
  test('published photo is immutable even to its owner', async () => {
    await assertSucceeds(uploadBytes(ref(sellerA,path),jpeg,metadata));
    await assertFails(uploadBytes(ref(sellerA,path),new Uint8Array([1,2,3]),metadata));
    await assertFails(updateMetadata(ref(sellerA,path),{customMetadata:{changed:'true'}}));
    assert.deepEqual(new Uint8Array(await getBytes(ref(guest,path))),jpeg);
  });
  test('only the owner can delete a known photo', async () => {
    await uploadBytes(ref(sellerA,path),jpeg,metadata);
    await assertFails(deleteObject(ref(guest,path)));
    await assertFails(deleteObject(ref(sellerB,path)));
    await assertSucceeds(deleteObject(ref(sellerA,path)));
  });
  test('listing the bucket or seller folders is denied', async () => {
    await uploadBytes(ref(sellerA,path),jpeg,metadata);
    await assertFails(listAll(ref(guest,'listing-images')));
    await assertFails(listAll(ref(sellerA,path.slice(0,path.lastIndexOf('/')))));
  });
  test('non-JPEG, empty and oversize uploads are denied', async () => {
    await assertFails(uploadBytes(ref(sellerA,path),jpeg,{contentType:'image/png'}));
    await assertFails(uploadBytes(ref(sellerA,path),new Uint8Array(),metadata));
    await assertFails(uploadBytes(ref(sellerA,path),new Uint8Array(2*1024*1024+1),metadata));
  });
  test('invalid filenames and unrelated namespaces cannot be uploaded or read', async () => {
    for (const invalid of [`listing-images/seller-a/listing-test/photo.jpg`,
      `listing-images/seller-a/listing-test/${hash}.png`,`avatars/seller-a/${hash}.jpg`,
      `listing-images/seller-a/listing-test/nested/${hash}.jpg`]) {
      await assertFails(uploadBytes(ref(sellerA,invalid),jpeg,metadata));
      await assertFails(getBytes(ref(guest,invalid)));
    }
  });
  test('maximum allowed JPEG size is accepted', async () => {
    await assertSucceeds(uploadBytes(ref(sellerA,path),new Uint8Array(2*1024*1024),metadata));
  });
});
