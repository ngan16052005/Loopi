package com.campus.share.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class UserProfileTest {
    @Test
    public void optionalContactFieldsRemainEmptyAndFormattedPhoneNormalizes() {
        UserProfile emptyContact = new UserProfile("  Tên tiếng Việt  ", null, null, null, null, 0);
        assertNull(emptyContact.validationError());
        assertEquals("Tên tiếng Việt", emptyContact.getDisplayName());
        assertEquals("", emptyContact.getContactEmail());
        assertEquals("", emptyContact.normalizedPhone());
        UserProfile formatted = new UserProfile("Người bán", " email@example.com ",
                "090 123 45 67", " Địa chỉ ", " Hà Nội ", 1);
        assertNull(formatted.validationError());
        assertEquals("0901234567", formatted.normalizedPhone());
        assertEquals("email@example.com", formatted.getContactEmail());
    }

    @Test
    public void malformedDraftsCannotReachPersistenceValidation() {
        assertNotNull(new UserProfile(" ", "", "", "", "", 0).validationError());
        assertNotNull(new UserProfile("Tên", "khong-hop-le", "", "", "", 0).validationError());
        assertNotNull(new UserProfile("Tên", "", "chỉ có chữ", "", "", 0).validationError());
        assertNotNull(new UserProfile("Tên", "", "12345678", "", "", 0).validationError());
        assertNotNull(new UserProfile("Tên", "", "123456789012", "", "", 0).validationError());
        assertNotNull(new UserProfile("Tên", "", "", "", "", -1).validationError());
        assertNotNull(new UserProfile("Tên", "", "", "", "", Long.MAX_VALUE).validationError());
    }

    @Test
    public void vietnameseLimitsMatchPrivateDocumentBounds() {
        assertNull(new UserProfile("ắ".repeat(80), "", "", "ắ".repeat(300), "ắ".repeat(160), 1).validationError());
        assertNotNull(new UserProfile("ắ".repeat(81), "", "", "", "", 1).validationError());
        assertNotNull(new UserProfile("Tên", "", "", "ắ".repeat(301), "", 1).validationError());
        assertNotNull(new UserProfile("Tên", "", "", "", "ắ".repeat(161), 1).validationError());
    }
}
