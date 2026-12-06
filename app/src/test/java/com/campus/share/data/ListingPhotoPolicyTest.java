package com.campus.share.data;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Product photo names must stay inside one owner's immutable listing namespace. */
public class ListingPhotoPolicyTest {
    private static final String UID = "seller-A_123";
    private static final String LISTING = "user_1731800000000";

    @Test
    public void acceptsOnlyTheRequestedOwnerAndListing() {
        String path = path('a');
        assertTrue(ListingPhotoPolicy.isValidPath(path, UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path, "seller-B_456", LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path, UID, "other-listing"));
        assertFalse(ListingPhotoPolicy.isValidPath("private/" + path, UID, LISTING));
    }

    @Test
    public void rejectsTraversalEncodedSeparatorsAndUrlSources() {
        for (String hostile : Arrays.asList("../seller", "seller/a", "seller%2Fa", "seller\\a", ".", "", null)) {
            assertFalse(ListingPhotoPolicy.isValidPath(path('a'), hostile, LISTING));
            assertFalse(ListingPhotoPolicy.isValidPath(path('a'), UID, hostile));
        }
        assertFalse(ListingPhotoPolicy.isValidPath("https://example.com/" + path('a'), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath("file:///" + path('a'), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path('a').replace("/" + LISTING + "/", "/" + LISTING + "/../"), UID, LISTING));
    }

    @Test
    public void requiresExactlyAContentHashAndJpegFileName() {
        assertFalse(ListingPhotoPolicy.isValidPath(path('A'), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path('a').replace(".jpg", ".png"), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path('a') + "?download=1", UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path('a').replace("a.jpg", ".jpg"), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(path('a').replace("a.jpg", "aa.jpg"), UID, LISTING));
        assertFalse(ListingPhotoPolicy.isValidPath(null, UID, LISTING));
    }

    @Test
    public void allowsExplicitRemovalAndAtMostFiveDistinctPhotos() {
        assertTrue(ListingPhotoPolicy.areValidPaths(Collections.emptyList(), UID, LISTING));
        List<String> five = new ArrayList<>();
        for (char hash = 'a'; hash <= 'e'; hash++) five.add(path(hash));
        assertTrue(ListingPhotoPolicy.areValidPaths(five, UID, LISTING));
        five.add(path('f'));
        assertFalse(ListingPhotoPolicy.areValidPaths(five, UID, LISTING));
    }

    @Test
    public void rejectsDuplicatePhotosAndMalformedLists() {
        assertFalse(ListingPhotoPolicy.areValidPaths(Arrays.asList(path('a'), path('a')), UID, LISTING));
        assertFalse(ListingPhotoPolicy.areValidPaths(Arrays.asList(path('a'), null), UID, LISTING));
        assertFalse(ListingPhotoPolicy.areValidPaths(Collections.singletonList("content://photos/local"), UID, LISTING));
        assertFalse(ListingPhotoPolicy.areValidPaths(null, UID, LISTING));
        assertFalse(ListingPhotoPolicy.areValidPaths(Collections.emptyList(), null, LISTING));
    }

    @Test
    public void rejectsOverlongNamespaceSegments() {
        assertTrue(ListingPhotoPolicy.isValidIdentifier("a".repeat(128)));
        assertFalse(ListingPhotoPolicy.isValidIdentifier("a".repeat(129)));
    }

    private static String path(char hash) {
        return "listing-images/" + UID + "/" + LISTING + "/" + String.valueOf(hash).repeat(64) + ".jpg";
    }
}
