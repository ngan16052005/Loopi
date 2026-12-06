package com.campus.share.data;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Shared limits and owner/listing namespace for immutable public product photographs. */
public final class ListingPhotoPolicy {
    public static final int MAX_PHOTOS = 5;
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern FILE_NAME = Pattern.compile("[0-9a-f]{64}\\.jpg");

    private ListingPhotoPolicy() {}

    public static boolean isValidIdentifier(String value) {
        return value != null && SEGMENT.matcher(value).matches();
    }

    public static boolean isValidPath(String path, String uid, String listingId) {
        if (path == null || !isValidIdentifier(uid) || !isValidIdentifier(listingId)) return false;
        String prefix = "listing-images/" + uid + "/" + listingId + "/";
        return path.startsWith(prefix) && FILE_NAME.matcher(path.substring(prefix.length())).matches();
    }

    public static boolean areValidPaths(List<String> paths, String uid, String listingId) {
        if (paths == null || paths.size() > MAX_PHOTOS
                || !isValidIdentifier(uid) || !isValidIdentifier(listingId)) return false;
        Set<String> unique = new HashSet<>();
        for (String path : paths) {
            if (!isValidPath(path, uid, listingId) || !unique.add(path)) return false;
        }
        return true;
    }

    public static void validatePaths(List<String> paths, String uid, String listingId) {
        if (!areValidPaths(paths, uid, listingId)) {
            throw new IllegalArgumentException("Ảnh sản phẩm chưa hợp lệ. Hãy chọn tối đa 5 ảnh khác nhau.");
        }
    }
}
