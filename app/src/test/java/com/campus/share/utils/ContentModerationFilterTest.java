package com.campus.share.utils;

import com.campus.share.data.UgcModerationStore;
import com.campus.share.model.PostItem;
import com.campus.share.R;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ContentModerationFilterTest {

    @Test
    public void cleanListingsAndCommentsAreAllowed() {
        ContentModerationFilter.FilterVerdict listing = ContentModerationFilter.evaluateListing(
                "Bàn học gỗ sồi kèm đèn bàn còn mới",
                "Mình chuyển phòng nên pass lại bàn học sinh viên khu vực Cầu Giấy.",
                "Cầu Giấy, Hà Nội");
        assertEquals(ContentModerationFilter.Action.ALLOW, listing.action);

        ContentModerationFilter.FilterVerdict comment = ContentModerationFilter.evaluateComment(
                "Bạn ơi bàn còn không ạ, tối mình qua xem trực tiếp nhé?");
        assertEquals(ContentModerationFilter.Action.ALLOW, comment.action);
    }

    @Test
    public void suspiciousLinksProhibitedItemsAndSpamAreBlocked() {
        assertTrue(ContentModerationFilter.evaluateListing(
                "Thanh lý nhanh đồ cũ", "Nhắn qua link bit.ly/abc123 để nhận quà", "Hà Nội").isBlocked());
        assertTrue(ContentModerationFilter.evaluateListing(
                "Cần bán súng hơi thể thao", "Liên hệ trực tiếp", "TP.HCM").isBlocked());
        assertTrue(ContentModerationFilter.evaluateListing(
                "Khuyến mãi cực sốc", "aaaaaaaaaaaaaaaaaaaaa giá rẻ", "Đà Nẵng").isBlocked());
        assertTrue(ContentModerationFilter.evaluateComment("Vào ngay tinyurl.com/scam99 nhận thưởng").isBlocked());
    }

    @Test
    public void depositScamAndCommercialSignalsHoldForAdminReview() {
        ContentModerationFilter.FilterVerdict v1 = ContentModerationFilter.evaluateListing(
                "Cho thuê phòng trọ giá siêu rẻ",
                "Ai thuê vui lòng chuyển khoản trước để giữ phòng nhé.",
                "Bình Thạnh, TP.HCM");
        assertTrue(v1.needsAdminReview());

        ContentModerationFilter.FilterVerdict v2 = ContentModerationFilter.evaluateListing(
                "Thanh lý sim số đẹp 0999",
                "Giao dịch trực tiếp tại Hà Nội.",
                "Hà Nội");
        assertTrue(v2.needsAdminReview());
    }

    @Test
    public void userBlockedKeywordHidesMatchingPosts() {
        PostItem post = new PostItem("id1", "Bán acc game liên quân giá rẻ", "Full tướng",
                "100.000 đ", "", "Hà Nội", "Vừa xong", "Còn hàng", 0, R.drawable.ic_cat_secondhand,
                PostItem.PostType.DO_CU, "0901234567", "Minh", false);
        Set<String> keywords = new HashSet<>(Collections.singletonList("ban acc"));
        assertTrue(UgcModerationStore.shouldHidePost(post, Collections.emptySet(), Collections.emptySet(), keywords));

        PostItem normal = new PostItem("id2", "Tặng sách giải tích 1", "Cho bạn sinh viên cần",
                "Miễn phí 0đ", "", "Hà Nội", "Vừa xong", "Miễn phí 0đ", 0, R.drawable.ic_cat_secondhand,
                PostItem.PostType.TANG_DO, "0901234567", "An", false);
        assertFalse(UgcModerationStore.shouldHidePost(normal, Collections.emptySet(), Collections.emptySet(), keywords));
    }
}
