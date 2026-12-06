package com.campus.share.data;

import com.campus.share.model.UserProfile;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Source;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Owner-only profile persistence; never uses the shared demo profile as a fallback. */
public final class UserProfileRepository {
    private static final Set<String> FIELDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "displayName", "contactEmail", "phone", "address", "city", "revision", "createdAt", "updatedAt")));
    private final FirebaseFirestore firestore;
    private final FirebaseAuth auth;

    public UserProfileRepository() {
        this(FirebaseFirestore.getInstance());
    }

    /** A named emulator/staging Firestore client always uses its own Auth instance. */
    public UserProfileRepository(FirebaseFirestore firestore) {
        if (firestore == null) throw new IllegalArgumentException("Firestore is required.");
        this.firestore = firestore;
        this.auth = FirebaseAuth.getInstance(firestore.getApp());
    }

    /** Returns null only when a successful server read confirms no profile exists. */
    public Task<UserProfile> load(String uid) {
        try {
            requireSession(uid);
        } catch (ProfileFailure error) {
            return Tasks.forException(error);
        }
        return reference(uid).get(Source.SERVER).continueWith(task -> {
            requireSession(uid);
            if (!task.isSuccessful()) throw taskError(task.getException());
            return readProfile(task.getResult());
        });
    }

    /** Uses an optimistic revision to reject overwriting changes from another device. */
    public Task<UserProfile> save(String uid, UserProfile draft) {
        try {
            requireSession(uid);
            if (draft == null) throw new ProfileFailure("INVALID", "Vui lòng kiểm tra thông tin hồ sơ.");
            String error = draft.validationError();
            if (error != null) throw new ProfileFailure("INVALID", error);
        } catch (ProfileFailure error) {
            return Tasks.forException(error);
        }

        DocumentReference reference = reference(uid);
        // A server read prevents disabled-network edits from silently entering a write queue.
        // The transaction rereads the document to handle concurrent edits safely.
        return reference.get(Source.SERVER).<UserProfile>continueWithTask(preflight -> {
            requireSession(uid);
            if (!preflight.isSuccessful()) return Tasks.forException(taskError(preflight.getException()));
            return firestore.runTransaction(transaction -> {
                requireSession(uid);
                DocumentSnapshot snapshot = transaction.get(reference);
                UserProfile current = readProfile(snapshot);
                long currentRevision = current == null ? 0 : current.getRevision();
                if (currentRevision != draft.getRevision()) {
                    throw new ProfileFailure("CONFLICT", "Hồ sơ đã thay đổi trên thiết bị khác. Hãy tải lại trước khi lưu.");
                }
                long nextRevision = currentRevision + 1;
                Map<String, Object> data = editableFields(draft, nextRevision);
                data.put("updatedAt", FieldValue.serverTimestamp());
                requireSession(uid);
                if (snapshot.exists()) {
                    transaction.update(reference, data);
                } else {
                    data.put("createdAt", FieldValue.serverTimestamp());
                    transaction.set(reference, data);
                }
                return new UserProfile(draft.getDisplayName(), draft.getContactEmail(),
                        draft.normalizedPhone(), draft.getAddress(), draft.getCity(), nextRevision);
            }).continueWithTask(transactionTask -> {
                requireSession(uid);
                if (transactionTask.isSuccessful()) return transactionTask;
                Exception failure = taskError(transactionTask.getException());
                if (!mayBeRevisionConflict(failure)) return Tasks.forException(failure);

                // Rules may reject a stale revision before the SDK reports a version conflict.
                // Confirm a changed server revision; never retry a write or mask a real denial.
                return reference.get(Source.SERVER).continueWith(latest -> {
                    requireSession(uid);
                    if (!latest.isSuccessful()) throw failure;
                    UserProfile current;
                    try {
                        current = readProfile(latest.getResult());
                    } catch (ProfileFailure invalidData) {
                        throw failure;
                    }
                    long currentRevision = current == null ? 0 : current.getRevision();
                    if (currentRevision != draft.getRevision()) {
                        ProfileFailure conflict = new ProfileFailure("CONFLICT",
                                "Hồ sơ đã thay đổi trên thiết bị khác. Hãy tải lại trước khi lưu.");
                        conflict.initCause(failure);
                        throw conflict;
                    }
                    throw failure;
                });
            });
        }).continueWith(task -> {
            // A completed write must never populate a different account's UI or cache.
            requireSession(uid);
            if (!task.isSuccessful()) throw taskError(task.getException());
            return task.getResult();
        });
    }

    private static boolean mayBeRevisionConflict(Exception error) {
        Throwable current = error;
        for (int i = 0; current != null && i < 12; i++, current = current.getCause()) {
            if (current instanceof FirebaseFirestoreException) {
                FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) current).getCode();
                return code == FirebaseFirestoreException.Code.ABORTED
                        || code == FirebaseFirestoreException.Code.PERMISSION_DENIED;
            }
        }
        return false;
    }

    private void requireSession(String uid) {
        FirebaseUser user = auth.getCurrentUser();
        if (uid == null || uid.trim().isEmpty() || uid.contains("/")
                || user == null || !uid.equals(user.getUid())) {
            throw new ProfileFailure("SESSION", "Phiên đăng nhập đã thay đổi. Hãy mở lại hồ sơ của tài khoản hiện tại.");
        }
    }

    private DocumentReference reference(String uid) {
        return firestore.collection("userProfiles").document(uid);
    }

    private static Map<String, Object> editableFields(UserProfile profile, long revision) {
        Map<String, Object> data = new HashMap<>();
        data.put("displayName", profile.getDisplayName());
        data.put("contactEmail", profile.getContactEmail());
        data.put("phone", profile.normalizedPhone());
        data.put("address", profile.getAddress());
        data.put("city", profile.getCity());
        data.put("revision", revision);
        return data;
    }

    private static UserProfile readProfile(DocumentSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        Map<String, Object> data = snapshot.getData();
        if (data == null || !FIELDS.equals(data.keySet())
                || !(data.get("displayName") instanceof String)
                || !(data.get("contactEmail") instanceof String)
                || !(data.get("phone") instanceof String)
                || !(data.get("address") instanceof String)
                || !(data.get("city") instanceof String)
                || !(data.get("revision") instanceof Long)
                || !(data.get("createdAt") instanceof Timestamp)
                || !(data.get("updatedAt") instanceof Timestamp)) {
            throw invalidData();
        }
        UserProfile result = new UserProfile((String) data.get("displayName"),
                (String) data.get("contactEmail"), (String) data.get("phone"),
                (String) data.get("address"), (String) data.get("city"), (Long) data.get("revision"));
        if (result.getRevision() < 1 || result.validationError() != null
                || !result.getPhone().equals(result.normalizedPhone())) throw invalidData();
        return result;
    }

    private static ProfileFailure invalidData() {
        return new ProfileFailure("DATA", "Dữ liệu hồ sơ chưa hợp lệ. Vui lòng thử tải lại sau.");
    }

    public static boolean isConflict(Exception error) {
        Throwable current = error;
        for (int i = 0; current != null && i < 12; i++, current = current.getCause()) {
            if (current instanceof ProfileFailure && "CONFLICT".equals(((ProfileFailure) current).code)) return true;
        }
        return false;
    }

    public static String errorMessage(Exception error) {
        Throwable current = error;
        for (int i = 0; current != null && i < 12; i++, current = current.getCause()) {
            if (current instanceof ProfileFailure) return current.getMessage();
            if (current instanceof FirebaseFirestoreException) {
                FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) current).getCode();
                if (code == FirebaseFirestoreException.Code.UNAVAILABLE
                        || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                    return "Chưa kết nối được máy chủ. Kiểm tra mạng rồi thử lại; nội dung bạn nhập vẫn được giữ.";
                }
                if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        || code == FirebaseFirestoreException.Code.UNAUTHENTICATED) {
                    return "Chưa được phép truy cập hồ sơ này. Kiểm tra tài khoản đăng nhập rồi thử lại.";
                }
            }
        }
        return "Chưa thể cập nhật hồ sơ. Vui lòng thử lại.";
    }

    private static Exception taskError(Exception error) {
        return error == null ? new IllegalStateException("Profile request failed.") : error;
    }

    private static final class ProfileFailure extends IllegalStateException {
        final String code;
        ProfileFailure(String code, String message) {
            super(message);
            this.code = code;
        }
    }
}
