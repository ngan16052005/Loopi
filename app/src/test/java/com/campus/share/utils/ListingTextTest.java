package com.campus.share.utils;

import org.junit.Test;
import static org.junit.Assert.*;

public class ListingTextTest {
    @Test public void paidPricesEndingInZeroAreNotFree() {
        assertEquals(Long.valueOf(6500000), ListingText.priceValue("6.500.000 đ"));
        assertEquals(Long.valueOf(2600000), ListingText.priceValue("2.600.000 đ/tháng"));
    }
    @Test public void freeAndUnknownPricesAreDistinct() {
        assertEquals(Long.valueOf(0), ListingText.priceValue("Miễn phí (0đ)"));
        assertEquals(Long.valueOf(0), ListingText.priceValue("0 đ"));
        assertNull(ListingText.priceValue("Liên hệ"));
        assertNull(ListingText.priceValue(null));
    }
    @Test public void vietnameseSearchAcceptsAccentsAndCapitalization() {
        assertEquals("phong tro cau giay, ha noi", ListingText.normalize(" PHÒNG TRỌ Cầu Giấy, Hà Nội "));
        assertEquals("do cu", ListingText.normalize("Đồ cũ"));
    }
    @Test public void initialsIgnoreParentheticalNotesAndHandleVietnameseNames() {
        assertEquals("CH", ListingText.initials("Cô Hồng (Chủ nhà)"));
        assertEquals("AT", ListingText.initials("Anh Tuấn"));
        assertEquals("L", ListingText.initials("Loopi"));
        assertEquals("", ListingText.initials("   "));
        assertEquals("", ListingText.initials(null));
    }
}
