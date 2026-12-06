package com.campus.share.data;

import android.content.Context;
import android.net.Uri;

import com.campus.share.model.ListingPhotoRef;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.storage.FirebaseStorage;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Uploads prepared photographs through a Firebase-authenticated gateway. API secrets never enter
 * this client. Returned references are checked against this Firebase project, owner and listing.
 */
public final class CloudinaryPhotoRepository {
    private static final int MAX_RESPONSE_BYTES = 16 * 1024;
    private static final String CLOUDINARY_URL_PREFIX =
            "https://res.cloudinary.com/" + ListingPhotoRef.CLOUD_NAME + "/image/upload/v";
    private static final Pattern VERSION_DIGITS = Pattern.compile("[1-9][0-9]{0,15}");
    private static final Set<String> RESPONSE_KEYS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("provider", "cloudName", "publicId", "version")));
    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "loopi-cloudinary-photos");
        thread.setDaemon(true);
        return thread;
    });
    private final Context context;
    private final FirebaseApp app;
    private final FirebaseAuth auth;
    private final CloudinaryPhotoConfig config;
    private final ListingPhotoEncoder encoder;
    private final String projectId;
    private final ConnectionFactory connections;

    interface ConnectionFactory { HttpURLConnection open(URL url) throws IOException; }

    public CloudinaryPhotoRepository(Context context, FirebaseApp app) {
        this(context, app, CloudinaryPhotoConfig.from(context));
    }

    public CloudinaryPhotoRepository(Context context, FirebaseApp app, CloudinaryPhotoConfig config) {
        this(context, app, config, url -> (HttpURLConnection) url.openConnection());
    }

    /** Local test seam; endpoint validation and Firebase identity checks are still applied. */
    CloudinaryPhotoRepository(Context context, FirebaseApp app, CloudinaryPhotoConfig config,
                             ConnectionFactory connections) {
        if (context == null || app == null || config == null) {
            throw new IllegalArgumentException("Photo service is required.");
        }
        this.context = context.getApplicationContext();
        this.app = app;
        this.auth = FirebaseAuth.getInstance(app);
        this.config = config;
        this.encoder = new ListingPhotoEncoder(context);
        this.projectId = app.getOptions().getProjectId();
        if (config.isReady() && !config.matchesFirebaseProject(projectId)) {
            throw new IllegalArgumentException("Photo gateway and Firebase environment do not match.");
        }
        this.connections = connections;
    }

    public Task<List<ListingPhotoRef>> upload(String uid, String listingId,
                                             List<String> selectedImageUris,
                                             ListingPhotoRepository.ProgressListener progress) {
        final List<String> sources;
        try {
            requireSession(uid);
            if (!ListingPhotoPolicy.isValidIdentifier(listingId)
                    || !ListingPhotoPolicy.isValidIdentifier(projectId)
                    || selectedImageUris == null || selectedImageUris.size() > ListingPhotoPolicy.MAX_PHOTOS) {
                throw invalidPhotos();
            }
            sources = new ArrayList<>(selectedImageUris);
            boolean needsGateway = false;
            for (String source : sources) {
                if (source == null || source.isEmpty()) throw invalidPhotos();
                String scheme = Uri.parse(source).getScheme();
                String retainedFb = retainedFirebase(source, uid, listingId);
                if (!("file".equals(scheme) || "content".equals(scheme))
                        && retainedCloudinary(source, uid, listingId, projectId) == null
                        && retainedFb == null) throw invalidPhotos();
                if (retainedFb == null) needsGateway = true;
            }
            // Existing Firebase photographs remain editable while the new gateway is configured.
            if (needsGateway && !config.isReady()) {
                throw new GatewayFailure("CONFIG", "Tính năng tải ảnh chưa sẵn sàng. Bản nháp của bạn vẫn được giữ.");
            }
        } catch (Exception failure) {
            return Tasks.forException(failure);
        }

        UploadOperation operation = new UploadOperation(uid, sources.size(), progress);
        FirebaseAuth.AuthStateListener sessionListener = ignored -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user == null || !uid.equals(user.getUid())) {
                operation.sessionChanged = true;
                HttpURLConnection connection = operation.connection;
                if (connection != null) connection.disconnect();
            }
        };
        auth.addAuthStateListener(sessionListener);
        operation.progress(0, 0);
        Task<List<ListingPhotoRef>> chain = Tasks.forResult(new ArrayList<>());
        for (int i = 0; i < sources.size(); i++) {
            final int index = i;
            final String source = sources.get(i);
            chain = chain.onSuccessTask(photos -> {
                operation.checkSession();
                return uploadOne(operation, listingId, source, index).continueWith(task -> {
                    operation.checkSession();
                    if (!task.isSuccessful()) throw taskError(task.getException());
                    ListingPhotoRef photo = task.getResult();
                    if (photo == null || !photo.isValidFor(uid, listingId, projectId)) throw invalidPhotos();
                    boolean duplicate = false;
                    for (ListingPhotoRef prior : photos) {
                        if (prior.identityKey().equals(photo.identityKey())) { duplicate = true; break; }
                    }
                    if (!duplicate) photos.add(photo);
                    operation.progress(index + 1, 0);
                    return photos;
                });
            });
        }
        Task<List<ListingPhotoRef>> result = chain.continueWith(task -> {
            operation.checkSession();
            if (!task.isSuccessful()) throw taskError(task.getException());
            operation.progress(sources.size(), 0);
            return Collections.unmodifiableList(new ArrayList<>(task.getResult()));
        });
        result.addOnCompleteListener(ignored -> {
            auth.removeAuthStateListener(sessionListener);
            HttpURLConnection connection = operation.connection;
            if (connection != null) connection.disconnect();
            operation.connection = null;
        });
        return result;
    }

    /** Retires stale unreferenced uploads and retries any Cloudinary deletes for this owner. */
    public Task<Void> cleanup(String uid) {
        if (!config.isReady()) return Tasks.forResult(null);
        final FirebaseUser user;
        try {
            requireSession(uid);
            user = auth.getCurrentUser();
        } catch (Exception failure) {
            return Tasks.forException(failure);
        }
        return user.getIdToken(false).onSuccessTask(tokenResult -> {
            String token = tokenResult.getToken();
            if (token == null || token.isEmpty()) return Tasks.forException(sessionFailure());
            return Tasks.call(IO, () -> cleanupRequest(uid, token));
        });
    }

    private Void cleanupRequest(String uid, String token) throws Exception {
        requireSession(uid);
        HttpURLConnection connection = null;
        try {
            URL url = new URL(config.getGatewayUrl() + "/v1/photo-assets/cleanup");
            connection = connections.open(url);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            byte[] body = new byte[0];
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) { output.write(body); }
            requireSession(uid);
            int status = connection.getResponseCode();
            requireSession(uid);
            if (status != 200) throw httpFailure(status);
            String type = connection.getContentType();
            if (type == null || !type.toLowerCase(Locale.US).startsWith("application/json")) {
                throw invalidResponse();
            }
            String payload;
            try (InputStream input = connection.getInputStream()) { payload = readResponse(input); }
            JsonObject response = JsonParser.parseString(payload).getAsJsonObject();
            if (!response.has("processed") || !response.get("processed").isJsonPrimitive()
                    || !response.get("processed").getAsJsonPrimitive().isNumber()
                    || response.get("processed").getAsInt() < 0
                    || response.get("processed").getAsInt() > 10) throw invalidResponse();
            requireSession(uid);
            return null;
        } catch (IOException network) {
            throw new GatewayFailure("NETWORK", "Chưa thể dọn ảnh chưa sử dụng. Sẽ thử lại lần sau.");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private Task<ListingPhotoRef> uploadOne(UploadOperation operation, String listingId,
                                           String source, int index) {
        String firebasePath = retainedFirebase(source, operation.uid, listingId);
        if (firebasePath != null) {
            // Keep existing Firebase media readable while new photographs use Cloudinary.
            ListingPhotoRepository legacy = new ListingPhotoRepository(context, FirebaseStorage.getInstance(app));
            return legacy.upload(operation.uid, listingId, Collections.singletonList(source), null)
                    .continueWith(task -> {
                        operation.checkSession();
                        if (!task.isSuccessful()) throw taskError(task.getException());
                        if (task.getResult().size() != 1 || !firebasePath.equals(task.getResult().get(0))) {
                            throw invalidPhotos();
                        }
                        return ListingPhotoRef.firebase(firebasePath);
                    });
        }
        ListingPhotoRef retained = retainedCloudinary(source, operation.uid, listingId, projectId);
        if (retained != null) {
            String hash = retained.getPublicId().substring(retained.getPublicId().lastIndexOf('/') + 1);
            return authenticatedRequest(operation, listingId, hash, null, index, false);
        }
        return Tasks.call(IO, () -> {
            operation.checkSession();
            return encoder.encode(Uri.parse(source));
        }).onSuccessTask(bytes -> {
            operation.checkSession();
            return authenticatedRequest(operation, listingId, sha256(bytes), bytes, index, true);
        });
    }

    private Task<ListingPhotoRef> authenticatedRequest(UploadOperation operation, String listingId,
                                                       String hash, byte[] bytes, int index,
                                                       boolean allowUpload) {
        operation.checkSession();
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) return Tasks.forException(sessionFailure());
        return user.getIdToken(false).onSuccessTask(tokenResult -> {
            operation.checkSession();
            String token = tokenResult.getToken();
            if (token == null || token.isEmpty()) return Tasks.forException(sessionFailure());
            return Tasks.call(IO, () -> {
                operation.checkSession();
                ListingPhotoRef existing = request(operation, listingId, hash, "GET", token, null, index);
                if (existing != null) return existing;
                if (!allowUpload || bytes == null) {
                    throw new GatewayFailure("MISSING", "Một ảnh đã lưu không còn tồn tại. Hãy chọn lại ảnh rồi thử đăng tin.");
                }
                operation.checkSession();
                return request(operation, listingId, hash, "POST", token, bytes, index);
            });
        });
    }

    private ListingPhotoRef request(UploadOperation operation, String listingId, String hash,
                                     String method, String token, byte[] bytes, int index) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(config.getGatewayUrl() + "/v1/listing-photos/" + listingId + "/" + hash);
            connection = connections.open(url);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            operation.connection = connection;
            operation.checkSession();
            if (bytes != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "image/jpeg");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    for (int offset = 0; offset < bytes.length; offset += 16 * 1024) {
                        operation.checkSession();
                        int length = Math.min(16 * 1024, bytes.length - offset);
                        output.write(bytes, offset, length);
                        operation.progress(index, Math.min(95, (int) ((offset + (long) length) * 95L / bytes.length)));
                    }
                }
            }
            int status = connection.getResponseCode();
            operation.checkSession();
            if ("GET".equals(method) && status == 404) return null;
            if (!(status == 200 || ("POST".equals(method) && status == 201))) throw httpFailure(status);
            String type = connection.getContentType();
            if (type == null || !type.toLowerCase(Locale.US).startsWith("application/json")) {
                throw invalidResponse();
            }
            String payload;
            try (InputStream input = connection.getInputStream()) {
                payload = readResponse(input);
            }
            operation.checkSession();
            return parseResponse(payload, config.getCloudName(), operation.uid, listingId, projectId, hash);
        } catch (IOException network) {
            operation.checkSession();
            throw new GatewayFailure("NETWORK", "Chưa tải xong ảnh. Kiểm tra kết nối rồi thử lại; bản nháp vẫn được giữ.");
        } finally {
            if (connection != null) connection.disconnect();
            if (operation.connection == connection) operation.connection = null;
        }
    }

    static ListingPhotoRef parseResponse(String payload, String cloudName, String uid,
                                          String listingId, String projectId, String hash) {
        try {
            JsonElement parsed = JsonParser.parseString(payload);
            if (!parsed.isJsonObject()) throw invalidResponse();
            JsonObject object = parsed.getAsJsonObject();
            if (!object.keySet().equals(RESPONSE_KEYS)
                    || !isString(object.get("provider")) || !isString(object.get("cloudName"))
                    || !isString(object.get("publicId")) || !object.get("version").isJsonPrimitive()
                    || !object.get("version").getAsJsonPrimitive().isNumber()) throw invalidResponse();
            long version = object.get("version").getAsBigDecimal().longValueExact();
            String expectedId = "loopi/" + projectId + "/listing-images/" + uid + "/" + listingId + "/" + hash;
            if (!"cloudinary".equals(object.get("provider").getAsString())
                    || !cloudName.equals(object.get("cloudName").getAsString())
                    || !expectedId.equals(object.get("publicId").getAsString())) throw invalidResponse();
            ListingPhotoRef ref = ListingPhotoRef.cloudinary(cloudName, expectedId, version);
            if (!ref.isValidFor(uid, listingId, projectId)) throw invalidResponse();
            return ref;
        } catch (GatewayFailure invalid) {
            throw invalid;
        } catch (Exception malformed) {
            throw invalidResponse();
        }
    }

    static ListingPhotoRef retainedCloudinary(String source, String uid, String listingId, String projectId) {
        if (source == null) return null;
        if (!source.startsWith(CLOUDINARY_URL_PREFIX) || !source.endsWith(".jpg")) return null;
        try {
            URI uri = new URI(source);
            if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null
                    || uri.getPort() != -1) return null;
            String tail = source.substring(CLOUDINARY_URL_PREFIX.length(), source.length() - 4);
            int slash = tail.indexOf('/');
            if (slash <= 0 || !VERSION_DIGITS.matcher(tail.substring(0, slash)).matches()) return null;
            long version = Long.parseLong(tail.substring(0, slash));
            ListingPhotoRef ref = ListingPhotoRef.cloudinary(ListingPhotoRef.CLOUD_NAME, tail.substring(slash + 1), version);
            return ref.isValidFor(uid, listingId, projectId) && source.equals(ref.cloudinaryUrl()) ? ref : null;
        } catch (Exception invalid) {
            return null;
        }
    }

    private String retainedFirebase(String source, String uid, String listingId) {
        String bucket = app.getOptions().getStorageBucket();
        if (bucket == null || bucket.isEmpty() || source == null) return null;
        String prefix = "https://firebasestorage.googleapis.com/v0/b/" + Uri.encode(bucket) + "/o/";
        if (!source.startsWith(prefix) || !source.endsWith("?alt=media")) return null;
        String path = Uri.decode(source.substring(prefix.length(), source.length() - "?alt=media".length()));
        return ListingPhotoPolicy.isValidPath(path, uid, listingId)
                && source.equals(ListingPhotoRepository.publicImageUrl(app, path)) ? path : null;
    }

    private static boolean isString(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static String readResponse(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        for (int read; (read = input.read(buffer)) != -1;) {
            if (output.size() + read > MAX_RESPONSE_BYTES) throw invalidResponse();
            output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        char[] hex = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            int value = digest[i] & 0xff;
            hex[i * 2] = HEX_CHARS[value >>> 4];
            hex[i * 2 + 1] = HEX_CHARS[value & 0x0f];
        }
        return new String(hex);
    }

    private void requireSession(String uid) {
        FirebaseUser user = auth.getCurrentUser();
        if (!ListingPhotoPolicy.isValidIdentifier(uid) || user == null || !uid.equals(user.getUid())) {
            throw sessionFailure();
        }
    }

    public static String errorMessage(Exception error) {
        Throwable current = error;
        for (int i = 0; current != null && i < 12; i++, current = current.getCause()) {
            if (current instanceof GatewayFailure) return current.getMessage();
        }
        return ListingPhotoRepository.errorMessage(error);
    }

    private static GatewayFailure httpFailure(int status) {
        switch (status) {
            case 401: return new GatewayFailure("AUTH", "Hãy đăng nhập lại để tải ảnh sản phẩm.");
            case 403: return new GatewayFailure("FORBIDDEN", "Bạn chưa được phép thay đổi ảnh của tin này.");
            case 404: return new GatewayFailure("MISSING", "Một ảnh đã lưu không còn tồn tại. Hãy chọn lại ảnh rồi thử đăng tin.");
            case 413: return new GatewayFailure("SIZE", "Ảnh vẫn quá lớn sau khi nén. Hãy chọn ảnh khác rồi thử lại.");
            case 429: return new GatewayFailure("LIMIT", "Bạn đang tải ảnh quá nhanh. Hãy đợi một chút rồi thử lại.");
            case 400: case 409: case 415: return invalidPhotos();
            default: return new GatewayFailure("SERVICE", "Dịch vụ ảnh đang bận. Hãy thử lại sau; bản nháp vẫn được giữ.");
        }
    }

    private static GatewayFailure invalidResponse() {
        return new GatewayFailure("RESPONSE", "Chưa xác nhận được ảnh đã tải. Hãy thử lại; bản nháp vẫn được giữ.");
    }

    private static GatewayFailure invalidPhotos() {
        return new GatewayFailure("INVALID", "Ảnh sản phẩm chưa hợp lệ. Hãy chọn lại ảnh từ thư viện.");
    }

    private static GatewayFailure sessionFailure() {
        return new GatewayFailure("SESSION", "Phiên đăng nhập đã thay đổi. Hãy mở lại tin của tài khoản hiện tại.");
    }

    private static Exception taskError(Exception failure) { return failure == null ? invalidPhotos() : failure; }

    private final class UploadOperation {
        final String uid;
        final int total;
        final ListingPhotoRepository.ProgressListener listener;
        volatile boolean sessionChanged;
        volatile HttpURLConnection connection;
        int lastPercent = -1;
        int lastCompleted = -1;

        UploadOperation(String uid, int total, ListingPhotoRepository.ProgressListener listener) {
            this.uid = uid;
            this.total = total;
            this.listener = listener;
        }

        void checkSession() {
            if (sessionChanged) throw sessionFailure();
            requireSession(uid);
        }

        synchronized void progress(int completed, int partial) {
            if (listener == null || sessionChanged) return;
            int percent = total == 0 ? 100 : Math.min(100, (completed * 100 + partial) / total);
            if (percent == lastPercent && completed == lastCompleted) return;
            lastPercent = percent;
            lastCompleted = completed;
            listener.onProgress(completed, total, percent);
        }
    }

    private static final class GatewayFailure extends IllegalArgumentException {
        final String code;
        GatewayFailure(String code, String message) { super(message); this.code = code; }
    }
}
