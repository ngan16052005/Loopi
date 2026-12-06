package com.campus.share.ui.notification;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.ItemNotificationEntryBinding;
import com.campus.share.model.ListingPhotoRef;
import com.campus.share.model.NotificationEntry;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.AdapterUpdates;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class NotificationEntryAdapter extends RecyclerView.Adapter<NotificationEntryAdapter.EntryViewHolder> {

    private static final int UNREAD_ROW_BG = 0xFFE2F0FF;
    private static final int UNREAD_TEXT_PRIMARY = 0xFF1C1E21;
    private static final int READ_TEXT_GRAY = 0xFF65676B;
    private static final int READ_TIME_GRAY = 0xFF8A8D91;
    private static final int TIME_UNREAD_BLUE = 0xFF1877F2;

    private static final int AVATAR_BG_SILHOUETTE = 0xFFDFE3E8;
    private static final int AVATAR_TINT_SILHOUETTE = 0xFF969BA3;
    private static final int[] COMMUNITY_AVATAR_COLORS = {
            0xFFEC268F, 0xFF1877F2, 0xFF00897B, 0xFF7B1FA2, 0xFFE65100
    };

    private static final ColorStateList WHITE_TINT = ColorStateList.valueOf(0xFFFFFFFF);
    private static final ColorStateList SILHOUETTE_TINT = ColorStateList.valueOf(AVATAR_TINT_SILHOUETTE);
    private static final ColorStateList MORE_UNREAD_TINT = ColorStateList.valueOf(UNREAD_TEXT_PRIMARY);
    private static final ColorStateList MORE_READ_TINT = ColorStateList.valueOf(READ_TIME_GRAY);

    private static final ThreadLocal<SimpleDateFormat> SHORT_DATE_FORMAT = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("dd 'thg' M", Locale.getDefault());
        }
    };

    public interface OnEntryClickListener {
        void onClick(NotificationEntry entry);
        default void onMoreClick(NotificationEntry entry) {}
        default void onSeeEarlierClick() {}
    }

    private final List<NotificationEntry> entries;
    private final OnEntryClickListener listener;
    private boolean showSeeEarlierFooter;
    private Typeface baseFontFamily;
    private Typeface fontNormal;
    private Typeface fontBold;

    public NotificationEntryAdapter(List<NotificationEntry> entries, OnEntryClickListener listener) {
        this.entries = entries;
        this.listener = listener;
    }

    public void setShowSeeEarlierFooter(boolean show) {
        if (this.showSeeEarlierFooter == show) return;
        this.showSeeEarlierFooter = show;
        if (!entries.isEmpty()) {
            notifyItemChanged(entries.size() - 1);
        }
    }

    public void replaceEntries(List<NotificationEntry> updated) {
        // Section headers and footer visibility depend on neighboring rows after filtering/expanding.
        AdapterUpdates.replace(this, entries, updated,
                (before, after) -> before.getId().equals(after.getId()),
                (before, after) -> false);
    }

    @NonNull
    @Override
    public EntryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (baseFontFamily == null) {
            baseFontFamily = ResourcesCompat.getFont(parent.getContext(), R.font.be_vietnam_pro);
            if (baseFontFamily != null) {
                fontNormal = Typeface.create(baseFontFamily, Typeface.NORMAL);
                fontBold = Typeface.create(baseFontFamily, Typeface.BOLD);
            }
        }
        ItemNotificationEntryBinding binding = ItemNotificationEntryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        ViewCompat.setAccessibilityHeading(binding.tvNotificationGroup, true);
        return new EntryViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull EntryViewHolder holder, int position) {
        NotificationEntry entry = entries.get(position);
        boolean unread = !entry.isRead();
        int rowBgColor = unread ? UNREAD_ROW_BG : holder.surfaceBgColor;
        String formattedTime = formatTime(entry.getCreatedAt());

        holder.binding.tvNotificationTitle.setText(entry.getTitle());
        String rawBody = entry.getBody();
        if (rawBody.isEmpty()) {
            holder.binding.tvNotificationBody.setVisibility(View.GONE);
            holder.binding.tvNotificationBody.setText("");
        } else {
            holder.binding.tvNotificationBody.setVisibility(View.VISIBLE);
            holder.binding.tvNotificationBody.setText(unread ? formatRichBody(rawBody) : rawBody);
        }
        holder.binding.tvNotificationTime.setText(formattedTime);

        Calendar cal = Calendar.getInstance();
        int todayYear = cal.get(Calendar.YEAR);
        int todayDay = cal.get(Calendar.DAY_OF_YEAR);

        String groupLabel = formatGroup(entry.getCreatedAt(), cal, todayYear, todayDay);
        boolean startsGroup = position == 0
                || !groupLabel.equals(formatGroup(entries.get(position - 1).getCreatedAt(),
                cal, todayYear, todayDay));
        holder.binding.tvNotificationGroup.setText(groupLabel);
        if (startsGroup) {
            float density = holder.itemView.getResources().getDisplayMetrics().density;
            int horizontalPx = Math.round(16f * density);
            int topPx = Math.round((position == 0 ? 6f : 14f) * density);
            int bottomPx = Math.round(8f * density);
            holder.binding.tvNotificationGroup.setPadding(horizontalPx, topPx, horizontalPx, bottomPx);
            holder.binding.tvNotificationGroup.setVisibility(View.VISIBLE);
        } else {
            holder.binding.tvNotificationGroup.setVisibility(View.GONE);
        }

        bindAvatar(holder, entry);
        bindNotificationBadge(holder.binding.flNotificationIconBg,
                holder.binding.ivNotificationIcon, entry, rowBgColor);

        float avatarAlpha = unread ? 1.0f : 0.84f;
        holder.binding.cardNotificationAvatar.setAlpha(avatarAlpha);
        holder.binding.flNotificationIconBg.setAlpha(unread ? 1.0f : 0.9f);

        Typeface boldTypeface = fontBold != null
                ? fontBold : Typeface.create(holder.binding.tvNotificationTitle.getTypeface(), Typeface.BOLD);
        Typeface normalTypeface = fontNormal != null
                ? fontNormal : Typeface.create(holder.binding.tvNotificationTitle.getTypeface(), Typeface.NORMAL);

        holder.binding.tvNotificationTitle.setTypeface(unread ? boldTypeface : normalTypeface);
        holder.binding.tvNotificationTitle.setTextColor(unread ? UNREAD_TEXT_PRIMARY : READ_TEXT_GRAY);
        holder.binding.tvNotificationBody.setTypeface(normalTypeface);
        holder.binding.tvNotificationBody.setTextColor(unread ? UNREAD_TEXT_PRIMARY : READ_TEXT_GRAY);
        holder.binding.tvNotificationTime.setTextColor(unread ? TIME_UNREAD_BLUE : READ_TIME_GRAY);
        holder.binding.tvNotificationTime.setTypeface(unread ? boldTypeface : normalTypeface);
        ImageViewCompat.setImageTintList(holder.binding.btnNotificationMore,
                unread ? MORE_UNREAD_TINT : MORE_READ_TINT);

        holder.binding.cardNotification.setBackgroundColor(rowBgColor);
        holder.binding.cardNotification.setContentDescription((unread ? "Chưa đọc. " : "Đã đọc. ")
                + entry.getTitle() + ". " + rawBody + ". " + formattedTime);
        holder.binding.cardNotification.setOnClickListener(v -> listener.onClick(entry));
        holder.binding.btnNotificationMore.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            listener.onMoreClick(entry);
        });

        boolean isLastRow = position == entries.size() - 1;
        if (isLastRow && showSeeEarlierFooter) {
            holder.binding.btnSeeEarlierNotifications.setVisibility(View.VISIBLE);
            holder.binding.btnSeeEarlierNotifications.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                listener.onSeeEarlierClick();
            });
        } else {
            holder.binding.btnSeeEarlierNotifications.setVisibility(View.GONE);
            holder.binding.btnSeeEarlierNotifications.setOnClickListener(null);
        }
    }

    private void bindAvatar(@NonNull EntryViewHolder holder, @NonNull NotificationEntry entry) {
        ImageView iv = holder.binding.ivNotificationAvatar;
        Glide.with(iv).clear(iv);
        holder.binding.tvNotificationAvatarInitials.setVisibility(View.GONE);
        iv.setVisibility(View.VISIBLE);

        String targetId = entry.getTargetId();
        PostItem post = !targetId.isEmpty() && NotificationEntry.TYPE_POST.equals(entry.getTargetType())
                ? MockDataRepository.findPostById(targetId) : null;

        if (post != null) {
            String photoUrl = resolvePostPhotoUrl(post);
            if (photoUrl != null) {
                ImageViewCompat.setImageTintList(iv, null);
                holder.binding.cardNotificationAvatar.setCardBackgroundColor(AVATAR_BG_SILHOUETTE);
                Glide.with(iv)
                        .load(photoUrl)
                        .centerCrop()
                        .placeholder(R.drawable.cs_ic_fb_avatar_silhouette)
                        .error(R.drawable.cs_ic_fb_avatar_silhouette)
                        .into(iv);
                return;
            }
            if (!post.isCloudBacked()) {
                int resId = post.getImageResId();
                if (resId != 0 && resId != R.drawable.ic_cat_secondhand) {
                    ImageViewCompat.setImageTintList(iv, null);
                    holder.binding.cardNotificationAvatar.setCardBackgroundColor(AVATAR_BG_SILHOUETTE);
                    Glide.with(iv)
                            .load(resId)
                            .centerCrop()
                            .into(iv);
                    return;
                }
            }
        }

        String titleLower = entry.getTitle().toLowerCase(Locale.ROOT);
        boolean communityEngagement = NotificationEntry.TYPE_GROUP.equals(entry.getTargetType())
                || NotificationEntry.TYPE_GROUP_MOD.equals(entry.getTargetType())
                || titleLower.contains("bình luận")
                || titleLower.contains("thích")
                || titleLower.contains("nhóm");

        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageResource(R.drawable.cs_ic_fb_avatar_silhouette);
        if (communityEngagement) {
            int hash = Math.abs(entry.getId().hashCode());
            int color = COMMUNITY_AVATAR_COLORS[hash % COMMUNITY_AVATAR_COLORS.length];
            holder.binding.cardNotificationAvatar.setCardBackgroundColor(color);
            ImageViewCompat.setImageTintList(iv, WHITE_TINT);
        } else {
            holder.binding.cardNotificationAvatar.setCardBackgroundColor(AVATAR_BG_SILHOUETTE);
            ImageViewCompat.setImageTintList(iv, SILHOUETTE_TINT);
        }
    }

    private String resolvePostPhotoUrl(@NonNull PostItem post) {
        if (post.hasCloudPhotos()) {
            for (ListingPhotoRef ref : post.getCloudPhotos()) {
                if (ref != null && ListingPhotoRef.CLOUDINARY.equals(ref.getProvider())) {
                    try {
                        return ref.cloudinaryUrl();
                    } catch (RuntimeException ignored) {
                        // Fall through to local/other photo candidates.
                    }
                }
            }
        }
        List<String> uris = post.getImageUris();
        if (uris != null && !uris.isEmpty()) {
            String first = uris.get(0);
            if (first != null && !first.trim().isEmpty()) {
                return first.trim();
            }
        }
        return null;
    }

    private void bindNotificationBadge(@NonNull FrameLayout badgeContainer,
                                       @NonNull ImageView icon,
                                       @NonNull NotificationEntry entry,
                                       int rowBgColor) {
        String title = entry.getTitle().toLowerCase(Locale.ROOT);
        String targetType = entry.getTargetType();

        int iconRes;
        int badgeBgRes;

        if (NotificationEntry.TYPE_CHAT.equals(targetType)
                || title.contains("tin nhắn") || title.contains("trò chuyện")) {
            iconRes = R.drawable.cs_ic_messenger_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_blue;
        } else if (title.contains("bình luận") || title.contains("phản hồi")) {
            iconRes = R.drawable.cs_ic_comment_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_green;
        } else if (title.contains("thích") || title.contains("lưu")
                || title.contains("yêu thích") || title.contains("cảm xúc")) {
            iconRes = R.drawable.cs_ic_heart_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_red;
        } else if (title.contains("đăng nhập") || title.contains("bảo mật")
                || title.contains("mật khẩu") || title.contains("phê duyệt")) {
            iconRes = R.drawable.cs_ic_shield_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_blue;
        } else if (title.contains("bị gỡ") || title.contains("từ chối") || title.contains("báo cáo")) {
            iconRes = R.drawable.ic_account_moderation;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_amber;
        } else if (title.contains("admin duyệt") || title.contains("được duyệt")
                || title.contains("đã được tạo") || title.contains("đăng thành công")
                || title.contains("cập nhật") || title.contains("hoàn tất")
                || title.contains("xác nhận")) {
            iconRes = R.drawable.ic_check_white;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_green;
        } else if (NotificationEntry.TYPE_GROUP_MOD.equals(targetType)
                || title.contains("chờ duyệt") || title.contains("yêu cầu tham gia")) {
            iconRes = R.drawable.cs_ic_groups_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_amber;
        } else if (NotificationEntry.TYPE_GROUP.equals(targetType) || title.contains("nhóm")) {
            iconRes = R.drawable.cs_ic_groups_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_blue;
        } else if (title.contains("cảnh báo") || title.contains("phù hợp")) {
            iconRes = R.drawable.cs_ic_search;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_amber;
        } else {
            iconRes = R.drawable.cs_ic_bell_filled;
            badgeBgRes = R.drawable.bg_fb_notif_subbadge_blue;
        }

        badgeContainer.setBackgroundResource(badgeBgRes);
        Drawable bg = badgeContainer.getBackground();
        if (bg instanceof GradientDrawable) {
            GradientDrawable ring = (GradientDrawable) bg.mutate();
            int strokePx = Math.max(2, Math.round(2f * badgeContainer.getResources().getDisplayMetrics().density));
            ring.setStroke(strokePx, rowBgColor);
        }
        icon.setImageResource(iconRes);
        ImageViewCompat.setImageTintList(icon, WHITE_TINT);
    }

    @NonNull
    private CharSequence formatRichBody(@NonNull String body) {
        SpannableString span = new SpannableString(body);
        applyDelimitedBold(span, body, '"', '"');
        applyDelimitedBold(span, body, '[', ']');
        return span;
    }

    private void applyDelimitedBold(@NonNull SpannableString span,
                                    @NonNull String text,
                                    char openChar,
                                    char closeChar) {
        int start = text.indexOf(openChar);
        while (start >= 0 && start + 1 < text.length()) {
            int end = text.indexOf(closeChar, start + 1);
            if (end > start + 1) {
                span.setSpan(new StyleSpan(Typeface.BOLD), start, end + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                start = text.indexOf(openChar, end + 1);
            } else {
                break;
            }
        }
    }

    private String formatTime(long timestamp) {
        long elapsed = Math.max(0L, System.currentTimeMillis() - timestamp);
        if (elapsed < 60_000L) return "Vừa xong";
        if (elapsed < 3_600_000L) return (elapsed / 60_000L) + " phút";
        if (elapsed < 86_400_000L) return (elapsed / 3_600_000L) + " giờ";
        long days = elapsed / 86_400_000L;
        if (days < 7L) return days + " ngày";
        if (days < 30L) return (days / 7L) + " tuần";
        return Objects.requireNonNull(SHORT_DATE_FORMAT.get()).format(new Date(timestamp));
    }

    private String formatGroup(long timestamp,
                               @NonNull Calendar scratch,
                               int todayYear,
                               int todayDay) {
        scratch.setTimeInMillis(timestamp);
        int entryYear = scratch.get(Calendar.YEAR);
        int entryDay = scratch.get(Calendar.DAY_OF_YEAR);
        if (entryYear == todayYear && entryDay == todayDay) {
            return "Hôm nay";
        }
        return "Trước đó";
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    static class EntryViewHolder extends RecyclerView.ViewHolder {
        final ItemNotificationEntryBinding binding;
        final int surfaceBgColor;

        EntryViewHolder(ItemNotificationEntryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            Context context = binding.getRoot().getContext();
            this.surfaceBgColor = ContextCompat.getColor(context, R.color.loopi_surface);
        }
    }
}
