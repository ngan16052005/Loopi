package com.campus.share.model;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ListingPhotoRefTest {
    private static final String UID = "seller-a";
    private static final String LISTING = "listing-1";
    private static final String PROJECT = "loopi-staging";
    private static final String ID = "loopi/" + PROJECT + "/listing-images/" + UID + "/" + LISTING + "/" + "a".repeat(64);

    @Test public void validatesOwnerListingProjectAndCloudBeforeConstructingDeliveryUrl() {
        ListingPhotoRef photo = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, ID, 1731800000L);
        assertTrue(photo.isValidFor(UID, LISTING, PROJECT));
        assertFalse(photo.isValidFor("seller-b", LISTING, PROJECT));
        assertFalse(photo.isValidFor(UID, "listing-2", PROJECT));
        assertFalse(photo.isValidFor(UID, LISTING, "campusshare-bfa0b"));
        assertFalse(photo.isValidFor(UID, LISTING, null));
        assertEquals("https://res.cloudinary.com/py4nfxxx/image/upload/v1731800000/" + ID + ".jpg",
                photo.cloudinaryUrl());
        assertFalse(ListingPhotoRef.cloudinary("other-cloud", ID, 1L).isValidFor(UID, LISTING, PROJECT));
        assertThrows(IllegalArgumentException.class,
                () -> ListingPhotoRef.cloudinary("other-cloud", ID, 1L).cloudinaryUrl());
    }

    @Test public void keepsFirebasePathsInTheirExistingNamespace() {
        ListingPhotoRef photo = ListingPhotoRef.firebase("listing-images/" + UID + "/" + LISTING + "/" + "a".repeat(64) + ".jpg");
        assertTrue(photo.isValidFor(UID, LISTING, null));
        assertFalse(photo.isValidFor("seller-b", LISTING, PROJECT));
        assertEquals(photo, ListingPhotoRef.fromMap(photo.toMap()));
        assertEquals(2, photo.toMap().size());
        assertThrows(IllegalArgumentException.class, photo::cloudinaryUrl);
    }

    @Test public void rejectsLocalUrisTraversalEncodedCharactersAndMalformedObjectNames() {
        for (String publicId : new String[]{"file:///private/1.jpg", "https://example.com/photo.jpg",
                ID + ".jpg", ID + "?download=1", ID.replace("seller-a", "seller-a/.."),
                ID.replace("listing-1", "listing%2F1"), ID.replace("a".repeat(64), "A".repeat(64)),
                ID + "/", null}) {
            ListingPhotoRef photo = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, publicId, 1L);
            assertFalse(photo.isValidFor(UID, LISTING, PROJECT));
            assertThrows(IllegalArgumentException.class, photo::cloudinaryUrl);
        }
    }

    @Test public void acceptsOnlyExactProviderMapShapesAndIntegerVersions() {
        ListingPhotoRef valid = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, ID, 1L);
        assertEquals(valid, ListingPhotoRef.fromMap(valid.toMap()));
        Map<String, Object> extra = valid.toMap();
        extra.put("url", "https://example.com/untrusted.jpg");
        assertNull(ListingPhotoRef.fromMap(extra));
        Map<String, Object> missing = valid.toMap();
        missing.remove("publicId");
        assertNull(ListingPhotoRef.fromMap(missing));
        for (Object version : new Object[]{1.5, 1.0, "1", null, 0L, -1L, Long.MAX_VALUE, Double.NaN}) {
            Map<String, Object> data = valid.toMap();
            data.put("version", version);
            assertNull(ListingPhotoRef.fromMap(data));
        }
        assertNull(ListingPhotoRef.fromMap(new HashMap<>()));
        assertNull(ListingPhotoRef.fromMap("https://example.com/image.jpg"));
        assertNull(ListingPhotoRef.fromMap(null));
    }

    @Test public void identityIncludesTheImmutableVersion() {
        ListingPhotoRef first = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, ID, 1L);
        ListingPhotoRef second = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, ID, 2L);
        assertNotEquals(first, second);
        assertNotEquals(first.identityKey(), second.identityKey());
        assertEquals(first, ListingPhotoRef.fromMap(first.toMap()));
        assertEquals(first.hashCode(), ListingPhotoRef.fromMap(first.toMap()).hashCode());
    }

    @Test public void assetRegistryKeyScopesVersionToTheListingAndOwner() {
        ListingPhotoRef photo = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, ID, 123L);
        assertEquals(UID + "~" + LISTING + "~" + "a".repeat(64) + "~123", photo.assetKey());
        assertNotEquals(photo.assetKey(), ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME,
                ID.replace(LISTING, "listing-2"), 123L).assetKey());
        assertNotEquals(photo.assetKey(), ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME,
                ID, 124L).assetKey());
        assertThrows(IllegalStateException.class,
                () -> ListingPhotoRef.firebase("listing-images/a/b/" + "a".repeat(64) + ".jpg").assetKey());
    }
}
