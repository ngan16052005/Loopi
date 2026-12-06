package com.campus.share.data;

import android.content.Context;

import com.campus.share.R;
import com.campus.share.model.ListingPhotoRef;

import java.net.URI;
import java.net.URISyntaxException;

/** Public environment configuration only. Cloudinary secrets belong on the gateway. */
public final class CloudinaryPhotoConfig {
    private final String cloudName;
    private final String gatewayUrl;
    private final String firebaseProjectId;

    public CloudinaryPhotoConfig(String cloudName, String gatewayUrl) {
        this(cloudName, gatewayUrl, "");
    }

    CloudinaryPhotoConfig(String cloudName, String gatewayUrl, String firebaseProjectId) {
        if (!ListingPhotoRef.CLOUD_NAME.equals(cloudName)) {
            throw new IllegalArgumentException("Unsupported photo environment.");
        }
        if (firebaseProjectId == null || (!firebaseProjectId.isEmpty()
                && !ListingPhotoPolicy.isValidIdentifier(firebaseProjectId))) {
            throw new IllegalArgumentException("Invalid photo Firebase project.");
        }
        this.cloudName = cloudName;
        this.gatewayUrl = normalizeGateway(gatewayUrl);
        this.firebaseProjectId = firebaseProjectId;
    }

    public static CloudinaryPhotoConfig from(Context context) {
        return new CloudinaryPhotoConfig(context.getString(R.string.cloudinary_cloud_name),
                context.getString(R.string.cloudinary_gateway_url),
                context.getString(R.string.cloudinary_firebase_project_id));
    }

    public String getCloudName() { return cloudName; }
    public String getGatewayUrl() { return gatewayUrl; }
    public boolean isReady() { return !gatewayUrl.isEmpty(); }
    public boolean matchesFirebaseProject(String projectId) {
        return firebaseProjectId.isEmpty() || firebaseProjectId.equals(projectId);
    }

    static String normalizeGateway(String value) {
        if (value == null || value.isEmpty()) return "";
        if (!value.equals(value.trim())) throw new IllegalArgumentException("Invalid photo endpoint.");
        try {
            URI uri = new URI(value);
            String path = uri.getRawPath();
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null
                    || uri.getHost().isEmpty() || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getPort() != -1 || !(path == null || path.isEmpty() || "/".equals(path))) {
                throw new IllegalArgumentException("Invalid photo endpoint.");
            }
            return "https://" + uri.getHost();
        } catch (URISyntaxException invalid) {
            throw new IllegalArgumentException("Invalid photo endpoint.");
        }
    }
}
