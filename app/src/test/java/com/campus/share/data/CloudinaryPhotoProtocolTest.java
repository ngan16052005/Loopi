package com.campus.share.data;

import com.campus.share.model.ListingPhotoRef;
import org.junit.Test;
import static org.junit.Assert.*;

/** Reject references that could publish another account's image. */
public class CloudinaryPhotoProtocolTest {
    private static final String UID = "seller-A";
    private static final String LISTING = "listing-one";
    private static final String PROJECT = "loopi-staging";
    private static final String HASH = "a".repeat(64);
    private static final String PUBLIC_ID = "loopi/" + PROJECT + "/listing-images/" + UID + "/" + LISTING + "/" + HASH;

    @Test public void endpointMustBeHttpsOriginWithoutCredentialsOrRedirectInputs() {
        assertEquals("https://loopi-images.example.com", new CloudinaryPhotoConfig("py4nfxxx", "https://loopi-images.example.com/").getGatewayUrl());
        assertFalse(new CloudinaryPhotoConfig("py4nfxxx", "").isReady());
        for (String value : new String[]{"http://localhost", "https://user:password@example.com", "https://example.com:8443", "https://example.com/path", "https://example.com?next=elsewhere", "https://example.com#key", " https://example.com", "https://example.com/../", "https://example.com\\@evil.com", "file:///tmp/picture"}) {
            assertThrows(value, IllegalArgumentException.class, () -> new CloudinaryPhotoConfig("py4nfxxx", value));
        }
        assertThrows(IllegalArgumentException.class, () -> new CloudinaryPhotoConfig("other-cloud", "https://example.com"));
    }

    @Test public void confirmedResponseMustMatchEveryPartOfRequestedImage() {
        ListingPhotoRef photo = parse(json(PUBLIC_ID, "42"));
        assertEquals(42L, photo.getVersion());
        assertTrue(photo.isValidFor(UID, LISTING, PROJECT));
        assertThrows(IllegalArgumentException.class, () -> parse(json(PUBLIC_ID.replace(UID, "someone-else"), "42")));
        assertThrows(IllegalArgumentException.class, () -> parse(json(PUBLIC_ID.replace(PROJECT, "another-project"), "42")));
        assertThrows(IllegalArgumentException.class, () -> parse(json(PUBLIC_ID.replace(HASH, "b".repeat(64)), "42")));
        assertThrows(IllegalArgumentException.class, () -> parse(json(PUBLIC_ID, "42").replace("py4nfxxx", "other-cloud")));
    }

    @Test public void appConfigurationPinsTheMatchingFirebaseProject() {
        CloudinaryPhotoConfig production = new CloudinaryPhotoConfig("py4nfxxx", "https://loopi-photos.example.com", "campusshare-bfa0b");
        assertTrue(production.matchesFirebaseProject("campusshare-bfa0b"));
        assertFalse(production.matchesFirebaseProject(PROJECT));
        assertFalse(production.matchesFirebaseProject(null));
        CloudinaryPhotoConfig staging = new CloudinaryPhotoConfig("py4nfxxx", "https://loopi-photos-staging.example.com", PROJECT);
        assertTrue(staging.matchesFirebaseProject(PROJECT));
        assertFalse(staging.matchesFirebaseProject("campusshare-bfa0b"));
        // Explicitly supplied test configurations continue supporting the local demo project.
        assertTrue(new CloudinaryPhotoConfig("py4nfxxx", "https://images.example.invalid")
                .matchesFirebaseProject("demo-loopi-rules"));
        assertThrows(IllegalArgumentException.class, () -> new CloudinaryPhotoConfig("py4nfxxx", "https://example.com", "../wrong"));
    }

    @Test public void productionReferencesCannotCrossIntoTheStagingNamespace() {
        String project = "campusshare-bfa0b";
        String productionId = PUBLIC_ID.replace(PROJECT, project);
        String payload = json(productionId, "42");
        ListingPhotoRef photo = CloudinaryPhotoRepository.parseResponse(payload, "py4nfxxx", UID, LISTING, project, HASH);
        assertTrue(photo.isValidFor(UID, LISTING, project));
        assertFalse(photo.isValidFor(UID, LISTING, PROJECT));
        assertNotNull(CloudinaryPhotoRepository.retainedCloudinary(photo.cloudinaryUrl(), UID, LISTING, project));
        assertNull(CloudinaryPhotoRepository.retainedCloudinary(photo.cloudinaryUrl(), UID, LISTING, PROJECT));
        assertThrows(IllegalArgumentException.class, () -> parse(payload));
        assertThrows(IllegalArgumentException.class, () -> CloudinaryPhotoRepository.parseResponse(
                json(PUBLIC_ID, "42"), "py4nfxxx", UID, LISTING, project, HASH));
    }

    @Test public void rejectsInvalidVersionsAndExtraFields() {
        for (String version : new String[]{"1.5", "\"42\"", "0", "-1", "9007199254740992", "1e100", "null", "true"}) {
            assertThrows(version, IllegalArgumentException.class, () -> parse(json(PUBLIC_ID, version)));
        }
        assertThrows(IllegalArgumentException.class, () -> parse(json(PUBLIC_ID, "42").replace("}", ",\"url\":\"https://evil.com/photo.jpg\"}")));
        assertThrows(IllegalArgumentException.class, () -> parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> parse("not-json"));
    }

    @Test public void retainsOnlyCanonicalOwnVersionedUrls() {
        String url = ListingPhotoRef.cloudinary("py4nfxxx", PUBLIC_ID, 42).cloudinaryUrl();
        assertNotNull(CloudinaryPhotoRepository.retainedCloudinary(url, UID, LISTING, PROJECT));
        for (String invalid : new String[]{url + "?download=1", url + "#fragment", url.replace("v42", "v042"), url.replace("https://", "http://"), url.replace("/image/upload/", "/image/upload/w_200/"), url.replace(UID, "someone-else"), url.replace(PROJECT, "another-project"), url.replace(HASH, "../" + HASH), url.replace(".jpg", ".png")}) {
            assertNull(invalid, CloudinaryPhotoRepository.retainedCloudinary(invalid, UID, LISTING, PROJECT));
        }
    }

    private static ListingPhotoRef parse(String payload) {
        return CloudinaryPhotoRepository.parseResponse(payload, "py4nfxxx", UID, LISTING, PROJECT, HASH);
    }
    private static String json(String publicId, String version) {
        return "{\"provider\":\"cloudinary\",\"cloudName\":\"py4nfxxx\",\"publicId\":\"" + publicId + "\",\"version\":" + version + "}";
    }
}
