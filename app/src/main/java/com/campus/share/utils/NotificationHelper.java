package com.campus.share.utils;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.campus.share.R;
import com.campus.share.data.MockDataRepository;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;

public class NotificationHelper {

    public static final String CHANNEL_ID = "campus_share_alerts_channel";
    private static final String CHANNEL_NAME = "Cảnh báo tin mới";
    public static final String CHANNEL_CHAT_ID = "campus_share_chat_channel";
    private static final String CHANNEL_CHAT_NAME = "Tin nhắn trò chuyện";

    public static void ensureChannel(Context context) {
        if (context == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                NotificationChannel channelAlerts = new NotificationChannel(
                        CHANNEL_ID,
                        CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_HIGH
                );
                channelAlerts.setDescription("Nhận thông báo khi có tin đăng mới khớp với cảnh báo tìm kiếm của bạn");
                manager.createNotificationChannel(channelAlerts);

                NotificationChannel channelChat = new NotificationChannel(
                        CHANNEL_CHAT_ID,
                        CHANNEL_CHAT_NAME,
                        NotificationManager.IMPORTANCE_HIGH
                );
                channelChat.setDescription("Nhận thông báo khi có tin nhắn trò chuyện mới");
                manager.createNotificationChannel(channelChat);
            }
        }
    }

    public static void sendPostAlertNotification(Context context, PostItem post, boolean matchedKeywordAlert) {
        if (context == null || post == null) return;
        ensureChannel(context);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        Intent detailIntent = new Intent(context, ProductDetailsActivity.class);
        detailIntent.putExtra("POST_ITEM", post);
        detailIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                (int) (System.currentTimeMillis() & 0xfffffff),
                detailIntent,
                flags
        );

        String title = matchedKeywordAlert
                ? "Có tin mới phù hợp với cảnh báo của bạn"
                : "Tin đăng của bạn đã được tạo";
        String body = post.getTitle() + " • Khu vực: " + post.getLocation();

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_location_pin)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body + "\n" + post.getDescription()))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        try {
            NotificationManagerCompat.from(context)
                    .notify((int) (System.currentTimeMillis() & 0xfffffff), builder.build());
        } catch (SecurityException ignored) {
        }
    }

    public static void sendChatMessageNotification(Context context, ChatRoom room, String currentUid) {
        if (context == null || room == null || room.getLastMessage().isEmpty()) return;
        ensureChannel(context);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        MockDataRepository.init(context);
        PostItem post = MockDataRepository.findPostById(room.getListingId());
        if (post == null) return;

        Intent chatIntent = new Intent(context, ChatDetailActivity.class);
        chatIntent.putExtra("POST_ITEM", post);
        chatIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                room.getRoomId().hashCode(),
                chatIntent,
                flags
        );

        String senderName = room.otherParticipantName(currentUid);
        String title = "Tin nhắn từ " + senderName;
        String body = room.getLastMessage() + " (" + room.getListingTitle() + ")";

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_CHAT_ID)
                .setSmallIcon(R.drawable.cs_ic_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        try {
            NotificationManagerCompat.from(context)
                    .notify(room.getRoomId().hashCode(), builder.build());
        } catch (SecurityException ignored) {
        }
    }
}
