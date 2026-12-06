package com.campus.share.auth;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuthPolicyTest {
    @Test
    public void trimsEmailWithoutChangingItsCaseOrInterior() {
        assertEquals("Person+loopi@example.com", AuthPolicy.normalizeEmail("  Person+loopi@example.com \n"));
        assertEquals("", AuthPolicy.normalizeEmail(null));
    }

    @Test
    public void newPasswordsRequireEightCharactersAndKeepIntentionalSpaces() {
        assertFalse(AuthPolicy.isNewPasswordValid(null));
        assertFalse(AuthPolicy.isNewPasswordValid("1234567"));
        assertTrue(AuthPolicy.isNewPasswordValid("12345678"));
        assertTrue(AuthPolicy.isNewPasswordValid(" loopi  "));
    }
}
