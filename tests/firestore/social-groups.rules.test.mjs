import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { after, before, beforeEach, describe, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import {
  Timestamp,
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  serverTimestamp,
  setDoc,
  setLogLevel,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';

const PROJECT_ID = 'demo-loopi-rules';
const emulatorAddress = process.env.FIRESTORE_EMULATOR_HOST ?? '';
const emulatorMatch = /^(127\.0\.0\.1|localhost|\[::1\]):([0-9]+)$/.exec(emulatorAddress);
if (!emulatorMatch || Number(emulatorMatch[2]) < 1 || Number(emulatorMatch[2]) > 65535) {
  throw new Error('FIRESTORE_EMULATOR_HOST must name an explicit loopback host:port.');
}
const emulatorHost = emulatorMatch[1] === '[::1]' ? '::1' : emulatorMatch[1];
const emulatorPort = Number(emulatorMatch[2]);
const listingRulesFile = process.env.LOOPI_LISTING_RULES_FILE ?? 'firestore.rules';
assert.ok(['firestore.rules', 'firestore.production.rules'].includes(listingRulesFile));
const rules = await readFile(new URL('../../' + listingRulesFile, import.meta.url), 'utf8');
const seededAt = Timestamp.fromMillis(Date.UTC(2026, 0, 1));

let environment;
let userA;
let userB;
let adminDb;
let anonDb;

describe(`Social Groups, Likes, Comments & TRAO_DOI Rules (${listingRulesFile})`, () => {
  before(async () => {
    setLogLevel('error');
    environment = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: { host: emulatorHost, port: emulatorPort, rules },
    });
    userA = environment.authenticatedContext('user-a').firestore();
    userB = environment.authenticatedContext('user-b').firestore();
    adminDb = environment.authenticatedContext('admin-1', { admin: true }).firestore();
    anonDb = environment.unauthenticatedContext().firestore();
  });

  after(async () => {
    await environment?.cleanup();
  });

  beforeEach(async () => {
    await environment.clearFirestore();
  });

  test('signed-in user creates group atomically with OWNER membership; join/leave maintains memberCount', async () => {
    const createBatch = writeBatch(userA);
    createBatch.set(doc(userA, 'groups', 'grp-family'), {
      name: 'Chợ Đồ Cũ Gia Đình & Nội Thất',
      description: 'Cộng đồng thanh lý và trao đổi đồ dùng gia đình trên toàn quốc.',
      topicTag: 'Đồ gia đình',
      locationScope: 'Toàn quốc',
      creatorUid: 'user-a',
      creatorName: 'Anh Tuấn',
      memberCount: 1,
      status: 'ACTIVE',
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    createBatch.set(doc(userA, 'groups', 'grp-family', 'members', 'user-a'), {
      uid: 'user-a',
      displayName: 'Anh Tuấn',
      role: 'OWNER',
      joinedAt: serverTimestamp(),
    });
    await assertSucceeds(createBatch.commit());

    // Cannot forge memberCount without creating membership doc
    await assertFails(updateDoc(doc(userB, 'groups', 'grp-family'), {
      memberCount: 99,
      updatedAt: serverTimestamp(),
    }));

    // User B joins atomically (+1)
    const joinBatch = writeBatch(userB);
    joinBatch.set(doc(userB, 'groups', 'grp-family', 'members', 'user-b'), {
      uid: 'user-b',
      displayName: 'Minh Hoàng',
      role: 'MEMBER',
      joinedAt: serverTimestamp(),
    });
    joinBatch.update(doc(userB, 'groups', 'grp-family'), {
      memberCount: 2,
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(joinBatch.commit());
    assert.equal((await getDoc(doc(anonDb, 'groups', 'grp-family'))).data().memberCount, 2);

    // User B leaves atomically (-1)
    const leaveBatch = writeBatch(userB);
    leaveBatch.delete(doc(userB, 'groups', 'grp-family', 'members', 'user-b'));
    leaveBatch.update(doc(userB, 'groups', 'grp-family'), {
      memberCount: 1,
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(leaveBatch.commit());

    // Admin can remove spam group and restore it
    await assertSucceeds(updateDoc(doc(adminDb, 'groups', 'grp-family'), {
      status: 'REMOVED',
      updatedAt: serverTimestamp(),
    }));
    await assertFails(getDoc(doc(anonDb, 'groups', 'grp-family')));
    await assertSucceeds(updateDoc(doc(adminDb, 'groups', 'grp-family'), {
      status: 'ACTIVE',
      updatedAt: serverTimestamp(),
    }));
  });

  test('group & personal TRAO_DOI listings, atomic likes, and public comments enforce invariants', async () => {
    await environment.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), 'groups', 'grp-swap'), {
        name: 'Trạm Trao Đổi Đồ Cũ',
        description: 'Đổi đồ không dùng lấy món bạn cần.',
        topicTag: 'Trao đổi',
        locationScope: 'Toàn quốc',
        creatorUid: 'user-a',
        creatorName: 'Anh Tuấn',
        memberCount: 5,
        status: 'ACTIVE',
        createdAt: seededAt,
        updatedAt: seededAt,
      });
    });

    // Rejects posting into non-existent group or forging initial likes
    await assertFails(setDoc(doc(userA, 'listings', 'bad-grp'), {
      sellerUid: 'user-a',
      sellerName: 'Anh Tuấn',
      title: 'Đổi bàn gỗ lấy kệ sách',
      description: 'Bàn còn mới 95%.',
      priceAmount: 0,
      priceText: 'Nhận trao đổi',
      location: 'Hà Nội',
      status: 'ACTIVE',
      postType: 'TRAO_DOI',
      subStatus: '',
      groupId: 'missing-group',
      groupName: 'Nhóm Ảo',
      likeCount: 0,
      commentCount: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    }));

    await assertSucceeds(setDoc(doc(userA, 'listings', 'swap-1'), {
      sellerUid: 'user-a',
      sellerName: 'Anh Tuấn',
      title: 'Đổi bàn gỗ lấy kệ sách nhiều tầng',
      description: 'Bàn còn mới 95%, muốn giao lưu kệ sách hoặc ghế xoay.',
      priceAmount: 0,
      priceText: 'Nhận trao đổi',
      location: 'Cầu Giấy, Hà Nội',
      status: 'ACTIVE',
      postType: 'TRAO_DOI',
      subStatus: '',
      groupId: 'grp-swap',
      groupName: 'Trạm Trao Đổi Đồ Cũ',
      likeCount: 0,
      commentCount: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    }));

    // Owner cannot manually inflate likeCount
    await assertFails(updateDoc(doc(userA, 'listings', 'swap-1'), {
      likeCount: 50,
    }));

    // User B likes atomically (+1) and unlikes atomically (-1)
    const likeBatch = writeBatch(userB);
    likeBatch.set(doc(userB, 'listings', 'swap-1', 'likes', 'user-b'), {
      uid: 'user-b',
      createdAt: serverTimestamp(),
    });
    likeBatch.update(doc(userB, 'listings', 'swap-1'), { likeCount: 1 });
    await assertSucceeds(likeBatch.commit());
    assert.equal((await getDoc(doc(anonDb, 'listings', 'swap-1'))).data().likeCount, 1);

    const unlikeBatch = writeBatch(userB);
    unlikeBatch.delete(doc(userB, 'listings', 'swap-1', 'likes', 'user-b'));
    unlikeBatch.update(doc(userB, 'listings', 'swap-1'), { likeCount: 0 });
    await assertSucceeds(unlikeBatch.commit());

    // User B posts a public comment atomically; unrelated user-c cannot delete it, admin can
    const userC = environment.authenticatedContext('user-c').firestore();
    const commentBatch = writeBatch(userB);
    commentBatch.set(doc(userB, 'listings', 'swap-1', 'comments', 'cmt-1'), {
      authorUid: 'user-b',
      authorName: 'Minh Hoàng',
      text: 'Mình có kệ sách gỗ 4 tầng ở Xuân Thủy, đổi ngang không bạn?',
      createdAt: serverTimestamp(),
    });
    commentBatch.update(doc(userB, 'listings', 'swap-1'), { commentCount: 1 });
    await assertSucceeds(commentBatch.commit());

    const comments = await assertSucceeds(getDocs(collection(anonDb, 'listings', 'swap-1', 'comments')));
    assert.equal(comments.size, 1);

    await assertFails(deleteDoc(doc(userC, 'listings', 'swap-1', 'comments', 'cmt-1')));
    await assertSucceeds(deleteDoc(doc(adminDb, 'listings', 'swap-1', 'comments', 'cmt-1')));
  });

  test('per-group admin Level 1 & 2 rules: settings, member approval, kick, post moderation, ownership transfer', async () => {
    const createBatch = writeBatch(userA);
    createBatch.set(doc(userA, 'groups', 'grp-admin'), {
      name: 'Hội Review Đồ Bách Khoa',
      description: 'Nhóm kín có duyệt thành viên và duyệt bài.',
      topicTag: 'Đồ cũ',
      locationScope: 'Hà Nội',
      creatorUid: 'user-a',
      creatorName: 'Admin A',
      memberCount: 1,
      status: 'ACTIVE',
      requireMemberApproval: true,
      requirePostApproval: true,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
    createBatch.set(doc(userA, 'groups', 'grp-admin', 'members', 'user-a'), {
      uid: 'user-a',
      displayName: 'Admin A',
      role: 'OWNER',
      status: 'ACTIVE',
      joinedAt: serverTimestamp(),
    });
    await assertSucceeds(createBatch.commit());

    // Non-owner cannot bypass member approval by writing ACTIVE directly
    await assertFails(setDoc(doc(userB, 'groups', 'grp-admin', 'members', 'user-b'), {
      uid: 'user-b',
      displayName: 'Sinh viên B',
      role: 'MEMBER',
      status: 'ACTIVE',
      joinedAt: serverTimestamp(),
    }));

    // Non-owner submits PENDING join request
    await assertSucceeds(setDoc(doc(userB, 'groups', 'grp-admin', 'members', 'user-b'), {
      uid: 'user-b',
      displayName: 'Sinh viên B',
      role: 'MEMBER',
      status: 'PENDING',
      joinedAt: serverTimestamp(),
    }));

    // Stranger/self cannot self-approve to ACTIVE
    await assertFails(updateDoc(doc(userB, 'groups', 'grp-admin', 'members', 'user-b'), {
      status: 'ACTIVE',
    }));

    // Group Owner approves pending request + increments memberCount atomically
    const approveMember = writeBatch(userA);
    approveMember.update(doc(userA, 'groups', 'grp-admin', 'members', 'user-b'), { status: 'ACTIVE' });
    approveMember.update(doc(userA, 'groups', 'grp-admin'), {
      memberCount: 2,
      updatedAt: serverTimestamp(),
    });
    await assertSucceeds(approveMember.commit());

    // Non-owner cannot edit group settings
    await assertFails(updateDoc(doc(userB, 'groups', 'grp-admin'), {
      name: 'Tên Bị Chiếm',
      description: 'Mô tả giả',
      topicTag: 'Khác',
      locationScope: 'Toàn quốc',
      requireMemberApproval: false,
      requirePostApproval: false,
      updatedAt: serverTimestamp(),
    }));

    // Owner updates group settings
    await assertSucceeds(updateDoc(doc(userA, 'groups', 'grp-admin'), {
      name: 'Hội Review Đồ Bách Khoa v2',
      description: 'Cập nhật nội quy mới.',
      topicTag: 'Công nghệ',
      locationScope: 'Hai Bà Trưng, Hà Nội',
      requireMemberApproval: true,
      requirePostApproval: true,
      updatedAt: serverTimestamp(),
    }));

    // Member posts a PENDING group listing; author cannot self-approve
    await assertSucceeds(setDoc(doc(userB, 'listings', 'grp-post-pending'), {
      sellerUid: 'user-b',
      sellerName: 'Sinh viên B',
      title: 'Máy tính Casio fx-580VN X',
      description: 'Còn dùng rất tốt.',
      priceAmount: 350000,
      priceText: '350.000 đ',
      location: 'Hai Bà Trưng, Hà Nội',
      status: 'ACTIVE',
      postType: 'DO_CU',
      subStatus: '',
      groupId: 'grp-admin',
      groupName: 'Hội Review Đồ Bách Khoa v2',
      groupApprovalStatus: 'PENDING',
      likeCount: 0,
      commentCount: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    }));

    await assertFails(updateDoc(doc(userB, 'listings', 'grp-post-pending'), {
      groupApprovalStatus: 'APPROVED',
      updatedAt: serverTimestamp(),
    }));

    // Group Admin approves then later removes post from group
    await assertSucceeds(updateDoc(doc(userA, 'listings', 'grp-post-pending'), {
      groupApprovalStatus: 'APPROVED',
      updatedAt: serverTimestamp(),
    }));
    await assertSucceeds(updateDoc(doc(userA, 'listings', 'grp-post-pending'), {
      groupApprovalStatus: 'REJECTED',
      updatedAt: serverTimestamp(),
    }));

    // Owner transfers ownership to active member user-b
    const transferBatch = writeBatch(userA);
    transferBatch.update(doc(userA, 'groups', 'grp-admin'), {
      creatorUid: 'user-b',
      creatorName: 'Sinh viên B',
      updatedAt: serverTimestamp(),
    });
    transferBatch.update(doc(userA, 'groups', 'grp-admin', 'members', 'user-a'), { role: 'MEMBER' });
    transferBatch.update(doc(userA, 'groups', 'grp-admin', 'members', 'user-b'), { role: 'OWNER' });
    await assertSucceeds(transferBatch.commit());

    // Old owner can no longer close the group; new owner user-b can close it
    await assertFails(updateDoc(doc(userA, 'groups', 'grp-admin'), {
      status: 'REMOVED',
      updatedAt: serverTimestamp(),
    }));
    await assertSucceeds(updateDoc(doc(userB, 'groups', 'grp-admin'), {
      status: 'REMOVED',
      updatedAt: serverTimestamp(),
    }));
  });

  test('comment moderation: post owner and group admin can delete spam comments and lock/unlock comments', async () => {
    const userC = environment.authenticatedContext('user-c').firestore();
    await environment.withSecurityRulesDisabled(async (ctx) => {
      await setDoc(doc(ctx.firestore(), 'groups', 'grp-mod'), {
        name: 'Chợ Sinh Viên Khu A',
        description: 'Nhóm mua bán có kiểm duyệt bình luận.',
        topicTag: 'Đồ cũ',
        locationScope: 'Hà Nội',
        creatorUid: 'user-a',
        creatorName: 'Admin Nhóm',
        memberCount: 2,
        status: 'ACTIVE',
        createdAt: seededAt,
        updatedAt: seededAt,
      });
    });

    // user-b publishes a listing inside user-a's group
    await assertSucceeds(setDoc(doc(userB, 'listings', 'post-b'), {
      sellerUid: 'user-b',
      sellerName: 'Người bán B',
      title: 'Bàn học gỗ kèm ghế xoay',
      description: 'Còn mới, có thể xem buổi tối.',
      priceAmount: 450000,
      priceText: '450.000 đ',
      location: 'Cầu Giấy, Hà Nội',
      status: 'ACTIVE',
      postType: 'DO_CU',
      subStatus: '',
      groupId: 'grp-mod',
      groupName: 'Chợ Sinh Viên Khu A',
      likeCount: 0,
      commentCount: 0,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    }));

    // user-c adds two comments
    for (const cmtId of ['cmt-c1', 'cmt-c2']) {
      const b = writeBatch(userC);
      b.set(doc(userC, 'listings', 'post-b', 'comments', cmtId), {
        authorUid: 'user-c',
        authorName: 'Khách C',
        text: 'Bình luận thử nghiệm ' + cmtId,
        createdAt: serverTimestamp(),
      });
      b.update(doc(userC, 'listings', 'post-b'), {
        commentCount: cmtId === 'cmt-c1' ? 1 : 2,
      });
      await assertSucceeds(b.commit());
    }

    // Post Owner (user-b) can delete user-c's comment
    const ownerDel = writeBatch(userB);
    ownerDel.delete(doc(userB, 'listings', 'post-b', 'comments', 'cmt-c1'));
    ownerDel.update(doc(userB, 'listings', 'post-b'), { commentCount: 1 });
    await assertSucceeds(ownerDel.commit());

    // Group Admin (user-a) can also delete user-c's comment on user-b's group post
    const groupAdminDel = writeBatch(userA);
    groupAdminDel.delete(doc(userA, 'listings', 'post-b', 'comments', 'cmt-c2'));
    groupAdminDel.update(doc(userA, 'listings', 'post-b'), { commentCount: 0 });
    await assertSucceeds(groupAdminDel.commit());

    // Unrelated user-c cannot lock comments on post-b
    await assertFails(updateDoc(doc(userC, 'listings', 'post-b'), {
      commentsLocked: true,
      updatedAt: serverTimestamp(),
    }));

    // Group Admin or Post Owner can lock comments; locked listing rejects new comments
    await assertSucceeds(updateDoc(doc(userA, 'listings', 'post-b'), {
      commentsLocked: true,
      updatedAt: serverTimestamp(),
    }));
    await assertFails(setDoc(doc(userC, 'listings', 'post-b', 'comments', 'cmt-blocked'), {
      authorUid: 'user-c',
      authorName: 'Khách C',
      text: 'Không thể gửi khi đã khóa',
      createdAt: serverTimestamp(),
    }));

    // Post Owner unlocks comments; user-c can comment again
    await assertSucceeds(updateDoc(doc(userB, 'listings', 'post-b'), {
      commentsLocked: false,
      updatedAt: serverTimestamp(),
    }));
    const allowedAfterUnlock = writeBatch(userC);
    allowedAfterUnlock.set(doc(userC, 'listings', 'post-b', 'comments', 'cmt-after'), {
      authorUid: 'user-c',
      authorName: 'Khách C',
      text: 'Đã mở lại bình luận!',
      createdAt: serverTimestamp(),
    });
    allowedAfterUnlock.update(doc(userC, 'listings', 'post-b'), { commentCount: 1 });
    await assertSucceeds(allowedAfterUnlock.commit());
  });
});
