package com.campus.share.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class ChatMessage implements Serializable {
    private static final class CachedTimeFormat {
        Locale locale;
        String timeZoneId;
        SimpleDateFormat format;
        final Date date = new Date();
    }

    private static final ThreadLocal<CachedTimeFormat> TIME_FORMAT = new ThreadLocal<CachedTimeFormat>() {
        @Override
        protected CachedTimeFormat initialValue() {
            return new CachedTimeFormat();
        }
    };

    private final String messageId;
    private final String roomId;
    private final String senderUid;
    private final String senderName;
    private final String message;
    private final String time;
    private final long sentAt;
    private final boolean sentByMe;

    /** Legacy constructor for mock and offline chat */
    public ChatMessage(String senderName, String message, String time, boolean sentByMe) {
        this("", "", "", senderName, message, time, System.currentTimeMillis(), sentByMe);
    }

    /** Full constructor for cloud real-time chat */
    public ChatMessage(String messageId, String roomId, String senderUid, String senderName,
                       String message, String time, long sentAt, boolean sentByMe) {
        this.messageId = messageId != null ? messageId : "";
        this.roomId = roomId != null ? roomId : "";
        this.senderUid = senderUid != null ? senderUid : "";
        this.senderName = senderName != null ? senderName : "";
        this.message = message != null ? message : "";
        this.time = time != null ? time : "";
        this.sentAt = sentAt;
        this.sentByMe = sentByMe;
    }

    @Nullable
    public static ChatMessage fromDocument(@NonNull DocumentSnapshot snapshot, @Nullable String currentUid) {
        if (!snapshot.exists()) return null;
        String messageId = snapshot.getId();
        String roomId = snapshot.getReference().getParent().getParent() != null
                ? snapshot.getReference().getParent().getParent().getId() : "";
        String senderUid = snapshot.getString("senderUid");
        String senderName = snapshot.getString("senderName");
        String text = snapshot.getString("text");
        Timestamp sentAtTs = snapshot.getTimestamp("sentAt");

        long sentAt = sentAtTs != null ? sentAtTs.toDate().getTime() : System.currentTimeMillis();
        String timeStr = formatTime(sentAt);
        boolean sentByMe = currentUid != null && currentUid.equals(senderUid);

        return new ChatMessage(messageId, roomId, senderUid, senderName, text, timeStr, sentAt, sentByMe);
    }

    public static String formatTime(long timestamp) {
        CachedTimeFormat cached = TIME_FORMAT.get();
        Locale locale = Locale.getDefault();
        TimeZone timeZone = TimeZone.getDefault();
        String timeZoneId = timeZone.getID();
        if (cached == null) {
            SimpleDateFormat sdf = new SimpleDateFormat("HH:mm", locale);
            sdf.setTimeZone(timeZone);
            return sdf.format(new Date(timestamp));
        }
        if (cached.format == null || !locale.equals(cached.locale) || !timeZoneId.equals(cached.timeZoneId)) {
            cached.format = new SimpleDateFormat("HH:mm", locale);
            cached.format.setTimeZone(timeZone);
            cached.locale = locale;
            cached.timeZoneId = timeZoneId;
        }
        cached.date.setTime(timestamp);
        return cached.format.format(cached.date);
    }

    public String getMessageId() { return messageId; }
    public String getRoomId() { return roomId; }
    public String getSenderUid() { return senderUid; }
    public String getSenderName() { return senderName; }
    public String getMessage() { return message; }
    public String getTime() { return time; }
    public long getSentAt() { return sentAt; }
    public boolean isSentByMe() { return sentByMe; }
}
