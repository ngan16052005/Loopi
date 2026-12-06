package com.campus.share.data;

import com.campus.share.R;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.GroupMember;
import com.campus.share.model.PostItem;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CommunityGroupAdminUnitTest {

    @Test
    public void communityGroup_ownershipSettingsAndTransferBehaveAsExpected() {
        CommunityGroup group = new CommunityGroup(
                "grp-1", "Hội Đổi Đồ", "Mô tả ban đầu", "Trao đổi", "Hà Nội",
                "owner-uid", "Nguyễn An", 12, CommunityGroup.STATUS_ACTIVE,
                true, true, true, false);

        assertTrue(group.isOwnedBy("owner-uid"));
        assertTrue(group.isOwnedBy(" owner-uid "));
        assertFalse(group.isOwnedBy("other-uid"));
        assertFalse(group.isOwnedBy(""));
        assertFalse(group.isOwnedBy(null));
        assertTrue(group.isRequireMemberApproval());
        assertTrue(group.isRequirePostApproval());

        group.updateSettings("Hội Đổi Đồ Mới", "Mô tả mới", "Công nghệ", "TP.HCM", false, false);
        assertEquals("Hội Đổi Đồ Mới", group.getName());
        assertEquals("Mô tả mới", group.getDescription());
        assertEquals("Công nghệ", group.getTopicTag());
        assertEquals("TP.HCM", group.getLocationScope());
        assertFalse(group.isRequireMemberApproval());
        assertFalse(group.isRequirePostApproval());

        group.updateCreator("new-owner-uid", "Trần Bình");
        assertFalse(group.isOwnedBy("owner-uid"));
        assertTrue(group.isOwnedBy("new-owner-uid"));
        assertEquals("Trần Bình", group.getCreatorName());
    }

    @Test
    public void groupMember_distinguishesOwnerActiveAndPendingRequests() {
        GroupMember owner = new GroupMember("u1", "Admin", GroupMember.ROLE_OWNER, GroupMember.STATUS_ACTIVE);
        GroupMember pending = new GroupMember("u2", "Sinh viên A", GroupMember.ROLE_MEMBER, GroupMember.STATUS_PENDING);
        GroupMember active = new GroupMember("u3", "Sinh viên B", GroupMember.ROLE_MEMBER, GroupMember.STATUS_ACTIVE);

        assertTrue(owner.isOwner());
        assertFalse(owner.isPending());

        assertFalse(pending.isOwner());
        assertTrue(pending.isPending());

        assertFalse(active.isOwner());
        assertFalse(active.isPending());
    }

    @Test
    public void postItem_groupApprovalHelpersAndPublicFeedFilter() {
        PostItem personal = makePost("p-personal", "", "", PostItem.GROUP_APPROVAL_APPROVED);
        PostItem groupApproved = makePost("p-approved", "grp-1", "Hội Đổi Đồ", PostItem.GROUP_APPROVAL_APPROVED);
        PostItem groupPending = makePost("p-pending", "grp-1", "Hội Đổi Đồ", PostItem.GROUP_APPROVAL_PENDING);
        PostItem groupRejected = makePost("p-rejected", "grp-1", "Hội Đổi Đồ", PostItem.GROUP_APPROVAL_REJECTED);

        assertTrue(personal.isGroupApprovedForPublicFeed());
        assertTrue(groupApproved.isGroupApprovedForPublicFeed());
        assertFalse(groupPending.isGroupApprovedForPublicFeed());
        assertTrue(groupPending.isGroupPendingApproval());
        assertFalse(groupRejected.isGroupApprovedForPublicFeed());
        assertTrue(groupRejected.isGroupRejectedFromGroup());

        List<PostItem> filtered = MarketplaceListingRepository.filterApprovedForPublicFeed(
                Arrays.asList(personal, groupApproved, groupPending, groupRejected, null));
        assertEquals(2, filtered.size());
        assertEquals("p-personal", filtered.get(0).getId());
        assertEquals("p-approved", filtered.get(1).getId());

        // Legacy or unapproved strings normalize to APPROVED
        groupPending.setGroupApprovalStatus("UNKNOWN");
        assertEquals(PostItem.GROUP_APPROVAL_APPROVED, groupPending.getGroupApprovalStatus());
    }

    @Test
    public void publicDocument_omitsGroupApprovalWhenApprovedAndIncludesWhenPending() {
        PostItem approved = makePost("p-1", "grp-1", "Hội Đổi Đồ", PostItem.GROUP_APPROVAL_APPROVED);
        Map<String, Object> approvedDoc = MarketplaceListingRepository.publicDocument(approved, "u1");
        assertFalse(approvedDoc.containsKey("groupApprovalStatus"));

        PostItem pending = makePost("p-2", "grp-1", "Hội Đổi Đồ", PostItem.GROUP_APPROVAL_PENDING);
        Map<String, Object> pendingDoc = MarketplaceListingRepository.publicDocument(pending, "u1");
        assertEquals(PostItem.GROUP_APPROVAL_PENDING, pendingDoc.get("groupApprovalStatus"));
        assertFalse(pendingDoc.containsKey("commentsLocked"));

        pending.setCommentsLocked(true);
        assertTrue(pending.isCommentsLocked());
        Map<String, Object> lockedDoc = MarketplaceListingRepository.publicDocument(pending, "u1");
        assertEquals(Boolean.TRUE, lockedDoc.get("commentsLocked"));
    }

    @Test
    public void paginationMergeHelpers_preserveOrderAndDeduplicateById() {
        PostItem p1 = makePost("id-1", "", "", PostItem.GROUP_APPROVAL_APPROVED);
        PostItem p2 = makePost("id-2", "", "", PostItem.GROUP_APPROVAL_APPROVED);
        PostItem p2Updated = makePost("id-2", "", "", PostItem.GROUP_APPROVAL_APPROVED);
        p2Updated.setLikeCount(9);
        PostItem p3 = makePost("id-3", "", "", PostItem.GROUP_APPROVAL_APPROVED);

        List<PostItem> mergedPosts = MarketplaceListingRepository.mergePagePosts(
                Arrays.asList(p1, p2),
                Arrays.asList(p2Updated, p3));
        assertEquals(3, mergedPosts.size());
        assertEquals("id-1", mergedPosts.get(0).getId());
        assertEquals("id-2", mergedPosts.get(1).getId());
        assertEquals(9, mergedPosts.get(1).getLikeCount());
        assertEquals("id-3", mergedPosts.get(2).getId());

        CommunityGroup g1 = new CommunityGroup("g1", "Nhóm 1", "Mô tả", "Đồ cũ", "Hà Nội",
                "u1", "A", 5, CommunityGroup.STATUS_ACTIVE, true);
        CommunityGroup g2 = new CommunityGroup("g2", "Nhóm 2", "Mô tả", "Phòng trọ", "Hà Nội",
                "u2", "B", 3, CommunityGroup.STATUS_ACTIVE, false);
        CommunityGroup g2Updated = new CommunityGroup("g2", "Nhóm 2", "Mô tả", "Phòng trọ", "Hà Nội",
                "u2", "B", 4, CommunityGroup.STATUS_ACTIVE, true);

        List<CommunityGroup> mergedGroups = SocialCommunityRepository.mergeGroupPage(
                Collections.singletonList(g1),
                Arrays.asList(g1, g2, g2Updated));
        assertEquals(2, mergedGroups.size());
        assertEquals("g1", mergedGroups.get(0).getId());
        assertEquals("g2", mergedGroups.get(1).getId());
        assertTrue(mergedGroups.get(1).isJoinedByMe());
        assertEquals(4, mergedGroups.get(1).getMemberCount());
    }

    private static PostItem makePost(String id, String groupId, String groupName, String approvalStatus) {
        PostItem post = new PostItem(
                id, "Đèn học", "Còn mới", "0 đ", "",
                "Hà Nội", "Vừa xong", "Đang tặng", 0xFF2E7D32,
                R.drawable.ic_cat_secondhand, PostItem.PostType.TANG_DO,
                "0900000000", "Sinh viên", true,
                Collections.emptyList(), 1.0f);
        if (!groupId.isEmpty()) {
            post.setGroupContext(groupId, groupName);
        }
        post.setGroupApprovalStatus(approvalStatus);
        return post;
    }
}
