package com.campus.share.data;

import com.campus.share.model.ModerationReport;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdminModerationModelTest {

    @Test
    public void reportStatusLabelsAndOpenFilteringMatchModerationLifecycle() {
        ModerationReport openListing = new ModerationReport(
                "LISTING_seed_1_buyer1",
                ModerationReport.TARGET_LISTING,
                "seed_1",
                "seed_1",
                "Máy ảnh Nikon D7200",
                "seller1",
                "Anh Tuấn",
                "buyer1",
                "Yêu cầu chuyển khoản đặt cọc đáng ngờ",
                ModerationReport.STATUS_OPEN,
                "",
                "Vừa gửi",
                1000L
        );
        ModerationReport resolvedSameListing = new ModerationReport(
                "LISTING_seed_1_buyer2",
                ModerationReport.TARGET_LISTING,
                "seed_1",
                "seed_1",
                "Máy ảnh Nikon D7200",
                "seller1",
                "Anh Tuấn",
                "buyer2",
                "Thông tin không đúng sự thật",
                ModerationReport.STATUS_RESOLVED,
                "REMOVED_LISTING",
                "5 phút trước",
                900L
        );
        ModerationReport dismissedOther = new ModerationReport(
                "LISTING_seed_2_buyer1",
                ModerationReport.TARGET_LISTING,
                "seed_2",
                "seed_2",
                "Bàn gỗ sồi",
                "seller2",
                "Phương Thảo",
                "buyer1",
                "Tin đăng trùng lặp",
                ModerationReport.STATUS_DISMISSED,
                "DISMISSED",
                "10 phút trước",
                800L
        );

        assertTrue(openListing.isOpen());
        assertFalse(resolvedSameListing.isOpen());
        assertFalse(dismissedOther.isOpen());
        assertEquals("Chờ kiểm duyệt", openListing.statusLabel());
        assertEquals("Đã gỡ bài vi phạm", resolvedSameListing.statusLabel());
        assertEquals("Đã bỏ qua báo cáo", dismissedOther.statusLabel());

        List<ModerationReport> relatedOpen = AdminModerationRepository.filterOpenForListing(
                Arrays.asList(openListing, resolvedSameListing, dismissedOther), "seed_1");
        assertEquals(1, relatedOpen.size());
        assertEquals("LISTING_seed_1_buyer1", relatedOpen.get(0).getId());
    }
}
