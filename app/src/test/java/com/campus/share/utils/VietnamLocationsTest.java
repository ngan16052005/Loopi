package com.campus.share.utils;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VietnamLocationsTest {

    @Test
    public void catalogCoversMajorVietnamProvincesAndCities() {
        assertTrue(VietnamLocations.PROVINCES_AND_CITIES.size() >= 30);
        assertTrue(VietnamLocations.QUICK_POST_AREAS.size() >= 18);
        assertTrue(VietnamLocations.PROVINCES_AND_CITIES.contains("Toàn Quốc"));
        assertTrue(VietnamLocations.PROVINCES_AND_CITIES.contains("Thừa Thiên Huế"));
        assertTrue(VietnamLocations.PROVINCES_AND_CITIES.contains("Khánh Hòa"));
    }

    @Test
    public void matchesCityHandlesAllNationDiacriticsAndAliases() {
        assertTrue(VietnamLocations.matchesCity("Hải Châu, Đà Nẵng", "Toàn Quốc"));
        assertTrue(VietnamLocations.matchesCity("Thủ Đức (Làng ĐH), TP.HCM", "TP.HCM"));
        assertTrue(VietnamLocations.matchesCity("Quận 10, Hồ Chí Minh", "TP.HCM"));
        assertTrue(VietnamLocations.matchesCity("TP. Huế", "Thừa Thiên Huế"));
        assertTrue(VietnamLocations.matchesCity("Nha Trang, Khánh Hòa", "Khánh Hòa"));
        assertFalse(VietnamLocations.matchesCity("Cầu Giấy, Hà Nội", "Đà Nẵng"));
    }
}
