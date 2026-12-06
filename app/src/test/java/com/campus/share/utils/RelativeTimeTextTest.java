package com.campus.share.utils;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class RelativeTimeTextTest {
    @Test
    public void formatsRecentAndUpcomingTimesInVietnamese() {
        long now = TimeUnit.DAYS.toMillis(20);
        assertEquals("Vừa xong", RelativeTimeText.format(now, now));
        assertEquals("12 phút trước", RelativeTimeText.format(now - TimeUnit.MINUTES.toMillis(12), now));
        assertEquals("3 giờ trước", RelativeTimeText.format(now - TimeUnit.HOURS.toMillis(3), now));
        assertEquals("5 ngày trước", RelativeTimeText.format(now - TimeUnit.DAYS.toMillis(5), now));
        assertEquals("Sau 2 giờ", RelativeTimeText.format(now + TimeUnit.HOURS.toMillis(2), now));
    }
}
