package com.campus.share.data;

import com.campus.share.R;
import com.campus.share.model.PostItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UgcModerationStoreTest {

    private static PostItem sample(String id, String contactName, boolean owned, String sellerUid) {
        PostItem post = new PostItem(
                id, "Tin kiểm thử " + id, "Mô tả kiểm thử", "100.000 đ", "",
                "Cầu Giấy, Hà Nội", "Vừa xong", "Còn hàng", 0xFF27AE60,
                R.drawable.figma_asset_17, PostItem.PostType.DO_CU,
                "0901112222", contactName, owned, new ArrayList<>(), 1.0f, false, 10
        );
        if (sellerUid != null && !sellerUid.isEmpty()) {
            post.markCloudBacked(sellerUid);
        }
        return post;
    }

    @Test
    public void userKeyUsesSellerUidForCloudPostsAndNormalizedNameForLocalPosts() {
        PostItem cloud = sample("c1", "Trần Anh Khoa", false, "uid_abc_123");
        PostItem local1 = sample("l1", "Trần Anh Khoa", false, null);
        PostItem local2 = sample("l2", "  tran anh khoa  ", false, null);

        assertEquals("uid:uid_abc_123", UgcModerationStore.userKey(cloud));
        assertEquals("name:tran anh khoa", UgcModerationStore.userKey(local1));
        assertEquals(UgcModerationStore.userKey(local1), UgcModerationStore.userKey(local2));
    }

    @Test
    public void reportedPostOrBlockedUserHidesListingExceptCurrentUsersOwnPost() {
        PostItem reported = sample("p_rep", "Người lạ A", false, null);
        PostItem byBlocked = sample("p_blk", "Người lạ B", false, "uid_bad_seller");
        PostItem clean = sample("p_ok", "Người tốt C", false, null);
        PostItem own = sample("p_own", "Tôi", true, null);

        Set<String> reportedIds = new HashSet<>(Collections.singletonList("p_rep"));
        Set<String> blockedUsers = new HashSet<>(Collections.singletonList("uid:uid_bad_seller"));

        assertTrue(UgcModerationStore.shouldHidePost(reported, reportedIds, blockedUsers));
        assertTrue(UgcModerationStore.shouldHidePost(byBlocked, reportedIds, blockedUsers));
        assertFalse(UgcModerationStore.shouldHidePost(clean, reportedIds, blockedUsers));

        Set<String> reportOwnAttempt = new HashSet<>(Collections.singletonList("p_own"));
        assertFalse("Current user's own listing should never be hidden from management",
                UgcModerationStore.shouldHidePost(own, reportOwnAttempt, blockedUsers));
    }

    @Test
    public void blockedUserHidesConversationWhileUnblockedStaysVisible() {
        PostItem blockedChat = sample("chat_1", "Chủ trọ ảo", false, null);
        PostItem activeChat = sample("chat_2", "Cô Hồng", false, null);
        Set<String> blocked = Collections.singleton(UgcModerationStore.userKey(blockedChat));

        assertTrue(UgcModerationStore.shouldHideConversation(blockedChat, blocked));
        assertFalse(UgcModerationStore.shouldHideConversation(activeChat, blocked));
    }
}
