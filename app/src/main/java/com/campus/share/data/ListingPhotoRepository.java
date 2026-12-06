package com.campus.share.data;

import android.content.Context;
import android.net.Uri;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageException;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;
import com.google.firebase.storage.UploadTask;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Uploads JPEG product photographs before a listing is committed. Contains no Activity references.
 * Content-addressed object names preserve published images while edits or retries are in progress.
 */
public final class ListingPhotoRepository {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    public static final int MAX_EDGE = 1600;
    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();
    private static final ExecutorService IMAGE_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "loopi-listing-photos");
        thread.setDaemon(true);
        return thread;
    });

    public interface ProgressListener {
        /** Overall progress; completedPhotos counts images confirmed or retained on the server. */
        void onProgress(int completedPhotos, int totalPhotos, int percent);
    }

    private final ListingPhotoEncoder encoder;
    private final FirebaseStorage storage;
    private final FirebaseAuth auth;
    private final String bucket;

    public ListingPhotoRepository(Context context) {
        this(context, FirebaseStorage.getInstance());
    }

    /** Keeps the named Storage and Auth clients together for local Emulator tests. */
    public ListingPhotoRepository(Context context, FirebaseStorage storage) {
        if (context == null || storage == null) throw new IllegalArgumentException("Photo storage is required.");
        this.encoder = new ListingPhotoEncoder(context);
        this.storage = storage;
        this.auth = FirebaseAuth.getInstance(storage.getApp());
        this.bucket = storage.getReference().getBucket();
        storage.setMaxUploadRetryTimeMillis(30_000L);
        storage.setMaxChunkUploadRetry(10_000L);
        storage.setMaxOperationRetryTimeMillis(15_000L);
    }

    /**
     * Accepts app-private file/content URIs or canonical photographs already owned by this listing.
     * The returned paths are suitable for Firestore; local URIs are never returned or published.
     */
    public Task<List<String>> upload(String uid, String listingId, List<String> selectedImageUris,
                                     ProgressListener progress) {
        final List<String> sources;
        try {
            requireSession(uid);
            if (!ListingPhotoPolicy.isValidIdentifier(listingId)) throw invalidPhotos();
            if (selectedImageUris == null || selectedImageUris.size() > ListingPhotoPolicy.MAX_PHOTOS) {
                throw invalidPhotos();
            }
            sources = new ArrayList<>(selectedImageUris);
            for (String source : sources) {
                if (source == null || source.trim().isEmpty()) throw invalidPhotos();
                Uri uri = Uri.parse(source);
                String scheme = uri.getScheme();
                if (!("file".equals(scheme) || "content".equals(scheme))
                        && retainedPath(source, uid, listingId) == null) throw invalidPhotos();
            }
        } catch (Exception error) {
            return Tasks.forException(error);
        }

        UploadOperation operation = new UploadOperation(uid, sources.size(), progress);
        FirebaseAuth.AuthStateListener sessionListener = ignored -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user == null || !uid.equals(user.getUid())) {
                operation.sessionChanged = true;
                UploadTask current = operation.currentUpload;
                if (current != null) current.cancel();
            }
        };
        auth.addAuthStateListener(sessionListener);
        operation.progress(0, 0);
        Task<List<String>> chain = Tasks.forResult(new ArrayList<>());
        for (int i = 0; i < sources.size(); i++) {
            final int index = i;
            final String source = sources.get(i);
            chain = chain.onSuccessTask(paths -> {
                operation.checkSession();
                return uploadOne(operation, listingId, source, index).continueWith(task -> {
                    operation.checkSession();
                    if (!task.isSuccessful()) throw taskError(task.getException());
                    String path = task.getResult();
                    // Separate picks can refer to the same photograph through different local files.
                    // Publish its immutable object once and preserve the first occurrence as cover.
                    if (!paths.contains(path)) paths.add(path);
                    operation.progress(index + 1, 0);
                    return paths;
                });
            });
        }
        Task<List<String>> result = chain.continueWith(task -> {
            operation.checkSession();
            if (!task.isSuccessful()) throw taskError(task.getException());
            ListingPhotoPolicy.validatePaths(task.getResult(), uid, listingId);
            operation.progress(sources.size(), 0);
            return Collections.unmodifiableList(new ArrayList<>(task.getResult()));
        });
        result.addOnCompleteListener(ignored -> {
            auth.removeAuthStateListener(sessionListener);
            operation.currentUpload = null;
        });
        return result;
    }

    private Task<String> uploadOne(UploadOperation operation, String listingId, String source, int index) {
        String retained = retainedPath(source, operation.uid, listingId);
        if (retained != null) {
            // Retention only accepts our canonical owner/listing URL. Confirm the object still exists.
            return storage.getReference(retained).getMetadata().continueWith(task -> {
                operation.checkSession();
                if (!task.isSuccessful()) throw taskError(task.getException());
                if (!validMetadata(task.getResult())) throw invalidPhotos();
                return retained;
            });
        }
        return Tasks.call(IMAGE_EXECUTOR, () -> {
            operation.checkSession();
            return encoder.encode(Uri.parse(source));
        }).onSuccessTask(bytes -> {
            operation.checkSession();
            String hash = sha256(bytes);
            String path = "listing-images/" + operation.uid + "/" + listingId + "/" + hash + ".jpg";
            StorageReference reference = storage.getReference(path);
            return reference.getMetadata().continueWithTask(metadata -> {
                operation.checkSession();
                if (metadata.isSuccessful()) {
                    StorageMetadata existing = metadata.getResult();
                    if (!validMetadata(existing) || existing.getSizeBytes() != bytes.length) {
                        return Tasks.forException(invalidPhotos());
                    }
                    return Tasks.forResult(path);
                }
                Exception failure = taskError(metadata.getException());
                if (!(failure instanceof StorageException)
                        || ((StorageException) failure).getErrorCode() != StorageException.ERROR_OBJECT_NOT_FOUND) {
                    return Tasks.forException(failure);
                }
                operation.checkSession();
                StorageMetadata uploadMetadata = new StorageMetadata.Builder()
                        .setContentType("image/jpeg")
                        .setCacheControl("public,max-age=86400")
                        .setCustomMetadata("sha256", hash).build();
                UploadTask upload = reference.putBytes(bytes, uploadMetadata);
                operation.currentUpload = upload;
                if (operation.sessionChanged) upload.cancel();
                upload.addOnProgressListener(snapshot -> {
                    long total = snapshot.getTotalByteCount();
                    int percentage = total <= 0 ? 0 : (int) (snapshot.getBytesTransferred() * 100L / total);
                    operation.progress(index, percentage);
                });
                return upload.continueWith(task -> {
                    operation.currentUpload = null;
                    operation.checkSession();
                    if (!task.isSuccessful()) throw taskError(task.getException());
                    return path;
                });
            });
        });
    }

    /** Public product objects use read rules, not long-lived download tokens. */
    public static String publicImageUrl(FirebaseApp app, String path) {
        String configuredBucket = app.getOptions().getStorageBucket();
        if (configuredBucket == null || configuredBucket.trim().isEmpty() || path == null) {
            throw new IllegalStateException("Firebase Storage chưa được cấu hình.");
        }
        return "https://firebasestorage.googleapis.com/v0/b/" + Uri.encode(configuredBucket)
                + "/o/" + Uri.encode(path) + "?alt=media";
    }

    private String retainedPath(String source, String uid, String listingId) {
        String prefix = "https://firebasestorage.googleapis.com/v0/b/" + Uri.encode(bucket) + "/o/";
        if (!source.startsWith(prefix) || !source.endsWith("?alt=media")) return null;
        String encoded = source.substring(prefix.length(), source.length() - "?alt=media".length());
        String path = Uri.decode(encoded);
        if (!ListingPhotoPolicy.isValidPath(path, uid, listingId)) return null;
        String canonical = prefix + Uri.encode(path) + "?alt=media";
        return canonical.equals(source) ? path : null;
    }

    private static boolean validMetadata(StorageMetadata metadata) {
        return metadata != null && "image/jpeg".equals(metadata.getContentType())
                && metadata.getSizeBytes() > 0 && metadata.getSizeBytes() <= MAX_BYTES;
    }

    private void requireSession(String uid) {
        FirebaseUser user = auth.getCurrentUser();
        if (!ListingPhotoPolicy.isValidIdentifier(uid) || user == null || !uid.equals(user.getUid())) {
            throw new PhotoFailure("SESSION", "Phiên đăng nhập đã thay đổi. Hãy mở lại tin của tài khoản hiện tại.");
        }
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

    public static String errorMessage(Exception error) {
        Throwable current = error;
        for (int i = 0; current != null && i < 12; i++, current = current.getCause()) {
            if (current instanceof PhotoFailure || current instanceof ListingPhotoEncoder.EncodingFailure) return current.getMessage();
            if (current instanceof StorageException) {
                switch (((StorageException) current).getErrorCode()) {
                    case StorageException.ERROR_NOT_AUTHENTICATED:
                        return "Hãy đăng nhập lại để tải ảnh sản phẩm.";
                    case StorageException.ERROR_NOT_AUTHORIZED:
                        return "Chưa được phép tải ảnh. Hãy kiểm tra kết nối và thử lại.";
                    case StorageException.ERROR_BUCKET_NOT_FOUND:
                    case StorageException.ERROR_PROJECT_NOT_FOUND:
                        return "Dịch vụ ảnh chưa sẵn sàng. Ảnh và bản nháp của bạn vẫn được giữ.";
                    case StorageException.ERROR_QUOTA_EXCEEDED:
                        return "Dịch vụ ảnh đang tạm hết dung lượng. Hãy thử lại sau.";
                    case StorageException.ERROR_OBJECT_NOT_FOUND:
                        return "Một ảnh đã lưu không còn tồn tại. Hãy chọn lại ảnh rồi thử đăng tin.";
                    case StorageException.ERROR_RETRY_LIMIT_EXCEEDED:
                    case StorageException.ERROR_CANCELED:
                        return "Chưa tải xong ảnh. Kiểm tra kết nối rồi thử lại; bản nháp vẫn được giữ.";
                    default: break;
                }
            }
            if (current instanceof SecurityException || current instanceof IOException) {
                return "Không đọc được ảnh đã chọn. Hãy chọn lại ảnh từ thư viện rồi thử lại.";
            }
        }
        return "Chưa tải được ảnh sản phẩm. Bản nháp vẫn được giữ để bạn thử lại.";
    }

    private static PhotoFailure invalidPhotos() {
        return new PhotoFailure("INVALID", "Ảnh sản phẩm chưa hợp lệ. Hãy chọn lại ảnh từ thư viện.");
    }

    private static Exception taskError(Exception error) {
        return error == null ? invalidPhotos() : error;
    }

    private final class UploadOperation {
        final String uid;
        final int total;
        final ProgressListener listener;
        volatile boolean sessionChanged;
        volatile UploadTask currentUpload;
        private int lastPercent = -1;
        private int lastCompleted = -1;

        UploadOperation(String uid, int total, ProgressListener listener) {
            this.uid = uid;
            this.total = total;
            this.listener = listener;
        }

        void checkSession() {
            if (sessionChanged) throw new PhotoFailure("SESSION", "Phiên đăng nhập đã thay đổi. Hãy mở lại tin của tài khoản hiện tại.");
            requireSession(uid);
        }

        synchronized void progress(int completed, int photoPercent) {
            if (listener == null || sessionChanged) return;
            int percent = total == 0 ? 100 : Math.min(100, (completed * 100 + photoPercent) / total);
            if (percent == lastPercent && completed == lastCompleted) return;
            lastPercent = percent;
            lastCompleted = completed;
            listener.onProgress(completed, total, percent);
        }
    }

    private static final class PhotoFailure extends IllegalArgumentException {
        final String code;
        PhotoFailure(String code, String message) { super(message); this.code = code; }
    }
}
