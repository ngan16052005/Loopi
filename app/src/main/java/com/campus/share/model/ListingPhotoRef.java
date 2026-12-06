package com.campus.share.model;

import com.campus.share.data.ListingPhotoPolicy;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Provider-aware immutable reference; local file names and arbitrary URLs are never persisted. */
public final class ListingPhotoRef implements Serializable {
    public static final String FIREBASE = "firebase";
    public static final String CLOUDINARY = "cloudinary";
    public static final String CLOUD_NAME = "py4nfxxx";
    public static final long MAX_VERSION = 9_007_199_254_740_991L;
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

    private final String provider;
    private final String path;
    private final String cloudName;
    private final String publicId;
    private final long version;

    private ListingPhotoRef(String provider, String path, String cloudName, String publicId, long version) {
        this.provider = provider;
        this.path = path;
        this.cloudName = cloudName;
        this.publicId = publicId;
        this.version = version;
    }

    public static ListingPhotoRef firebase(String path) {
        return new ListingPhotoRef(FIREBASE, path, null, null, 0L);
    }

    public static ListingPhotoRef cloudinary(String cloudName, String publicId, long version) {
        return new ListingPhotoRef(CLOUDINARY, null, cloudName, publicId, version);
    }

    public String getProvider() { return provider; }
    public String getPath() { return path; }
    public String getCloudName() { return cloudName; }
    public String getPublicId() { return publicId; }
    public long getVersion() { return version; }

    public String assetKey() {
        if (!CLOUDINARY.equals(provider) || !validCloudinaryId(publicId)
                || version <= 0L || version > MAX_VERSION) {
            throw new IllegalStateException("This reference has no Cloudinary asset key.");
        }
        String[] parts = publicId.split("/", -1);
        return parts[3] + "~" + parts[4] + "~" + parts[5] + "~" + version;
    }

    public boolean isValidFor(String uid, String listingId, String projectId) {
        if (FIREBASE.equals(provider)) {
            return cloudName == null && publicId == null && version == 0L
                    && ListingPhotoPolicy.isValidPath(path, uid, listingId);
        }
        return CLOUDINARY.equals(provider) && path == null && CLOUD_NAME.equals(cloudName)
                && version > 0L && version <= MAX_VERSION
                && ListingPhotoPolicy.isValidIdentifier(projectId)
                && ListingPhotoPolicy.isValidIdentifier(uid)
                && ListingPhotoPolicy.isValidIdentifier(listingId)
                && validCloudinaryId(publicId)
                && publicId.startsWith("loopi/" + projectId + "/listing-images/" + uid + "/" + listingId + "/");
    }

    /** Content-addressed uploads use overwrite=false, so version is part of the immutable reference. */
    public String identityKey() {
        return FIREBASE.equals(provider) ? FIREBASE + ":" + path
                : CLOUDINARY + ":" + cloudName + ":" + publicId + ":" + version;
    }

    public String cloudinaryUrl() {
        if (!CLOUDINARY.equals(provider) || !CLOUD_NAME.equals(cloudName)
                || !validCloudinaryId(publicId) || version <= 0L || version > MAX_VERSION) {
            throw new IllegalArgumentException("Invalid Cloudinary photograph reference.");
        }
        return "https://res.cloudinary.com/" + cloudName + "/image/upload/v" + version + "/" + publicId + ".jpg";
    }

    public Map<String, Object> toMap() {
        Map<String, Object> data = new HashMap<>();
        data.put("provider", provider);
        if (FIREBASE.equals(provider)) {
            data.put("path", path);
        } else if (CLOUDINARY.equals(provider)) {
            data.put("cloudName", cloudName);
            data.put("publicId", publicId);
            data.put("version", version);
        } else {
            throw new IllegalArgumentException("Unsupported photograph provider.");
        }
        return data;
    }

    /** Strict shape parsing. Owner, listing and project validation is performed by isValidFor. */
    public static ListingPhotoRef fromMap(Object value) {
        if (!(value instanceof Map<?, ?>)) return null;
        Map<?, ?> data = (Map<?, ?>) value;
        Object provider = data.get("provider");
        if (FIREBASE.equals(provider) && data.size() == 2 && data.get("path") instanceof String) {
            return firebase((String) data.get("path"));
        }
        Object version = data.get("version");
        if (CLOUDINARY.equals(provider) && data.size() == 4
                && data.get("cloudName") instanceof String && data.get("publicId") instanceof String
                && (version instanceof Long || version instanceof Integer)
                && ((Number) version).longValue() > 0L && ((Number) version).longValue() <= MAX_VERSION) {
            return cloudinary((String) data.get("cloudName"), (String) data.get("publicId"),
                    ((Number) version).longValue());
        }
        return null;
    }

    private static boolean validCloudinaryId(String publicId) {
        if (publicId == null) return false;
        String[] parts = publicId.split("/", -1);
        return parts.length == 6 && "loopi".equals(parts[0]) && "listing-images".equals(parts[2])
                && ListingPhotoPolicy.isValidIdentifier(parts[1])
                && ListingPhotoPolicy.isValidIdentifier(parts[3])
                && ListingPhotoPolicy.isValidIdentifier(parts[4]) && HASH.matcher(parts[5]).matches();
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ListingPhotoRef)) return false;
        ListingPhotoRef photo = (ListingPhotoRef) other;
        return version == photo.version && Objects.equals(provider, photo.provider)
                && Objects.equals(path, photo.path) && Objects.equals(cloudName, photo.cloudName)
                && Objects.equals(publicId, photo.publicId);
    }

    @Override public int hashCode() {
        return Objects.hash(provider, path, cloudName, publicId, version);
    }
}
