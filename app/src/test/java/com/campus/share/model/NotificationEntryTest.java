package com.campus.share.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NotificationEntryTest {

    @Test
    public void legacySixArgConstructor_defaultsTargetTypeAndVisibilityCorrectly() {
        NotificationEntry legacy = new NotificationEntry(
                "n1", "post-42", "Tiêu đề", "Nội dung", 1000L, false);

        assertEquals(NotificationEntry.TYPE_POST, legacy.getTargetType());
        assertEquals("post-42", legacy.getTargetId());
        assertEquals("", legacy.getTargetLabel());
        assertEquals("", legacy.getOwnerUid());
        assertTrue(legacy.visibleForUid(null));
        assertTrue(legacy.visibleForUid("user-a"));
    }

    @Test
    public void scopedCloudNotifications_restrictVisibilityToOwningAccount() {
        NotificationEntry chatNotif = new NotificationEntry(
                "chat_u1_r1", "", "Tin nhắn mới", "Alo bạn", 2000L, false,
                NotificationEntry.TYPE_CHAT, "room-1", "Đèn học", "user-a");

        assertEquals(NotificationEntry.TYPE_CHAT, chatNotif.getTargetType());
        assertEquals("room-1", chatNotif.getTargetId());
        assertEquals("Đèn học", chatNotif.getTargetLabel());
        assertFalse(chatNotif.visibleForUid(null));
        assertFalse(chatNotif.visibleForUid("user-b"));
        assertTrue(chatNotif.visibleForUid("user-a"));
    }
}
