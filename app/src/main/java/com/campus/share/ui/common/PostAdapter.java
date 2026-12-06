package com.campus.share.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.campus.share.R;
import com.campus.share.data.MockDataRepository;
import com.campus.share.databinding.ItemPostCardBinding;
import com.campus.share.model.PostItem;
import com.campus.share.utils.ListingText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PostAdapter extends RecyclerView.Adapter<PostAdapter.ViewHolder> {

    private static final int STATUS_FG_DEFAULT = 0xFF176A56;
    private static final ColorStateList STATUS_BG_DEFAULT = ColorStateList.valueOf(0xFFE6F4ED);
    private static final int STATUS_FG_REJECTED = 0xFFC62828;
    private static final ColorStateList STATUS_BG_REJECTED = ColorStateList.valueOf(0xFFFDECEC);
    private static final int STATUS_FG_PENDING = 0xFFB45309;
    private static final ColorStateList STATUS_BG_PENDING = ColorStateList.valueOf(0xFFFEF3C7);
    private static final int STATUS_FG_CLOSED = 0xFF57677D;
    private static final ColorStateList STATUS_BG_CLOSED = ColorStateList.valueOf(0xFFEDF1F6);
    private static final int STATUS_FG_LOST = 0xFFA34621;
    private static final ColorStateList STATUS_BG_LOST = ColorStateList.valueOf(0xFFFFF0E8);
    private static final int STATUS_FG_FOUND = 0xFF245A8D;
    private static final ColorStateList STATUS_BG_FOUND = ColorStateList.valueOf(0xFFEAF4FF);
    private static final int STATUS_FG_EXCHANGE = 0xFF5E35B1;
    private static final ColorStateList STATUS_BG_EXCHANGE = ColorStateList.valueOf(0xFFF3E8FF);

    private static final int BACKDROP_ROOM_RENTAL = 0xFFF8F9FA;
    private static final int BACKDROP_ROOM_SHARED = 0xFFF4F8F4;
    private static final int BACKDROP_ROOM_STUDIO = 0xFFFAF8F5;
    private static final int BACKDROP_WALLET_ID = 0xFFF0F4F8;
    private static final int BACKDROP_WALLET_FOUND = 0xFFEEF6FC;
    private static final int BACKDROP_SMARTKEY = 0xFFF4F5F7;
    private static final int BACKDROP_CAT_PET = 0xFFF4F3F8;
    private static final int BACKDROP_BOOKS = 0xFFFFF8F0;
    private static final int BACKDROP_SMARTPHONE = 0xFFEEF4FC;
    private static final int BACKDROP_DESK_LAMP = 0xFFFBF9F5;
    private static final int BACKDROP_BICYCLE = 0xFFF0F6FF;
    private static final int BACKDROP_EMPTY_BOX = 0xFFEBF4FF;

    public interface OnPostClickListener {
        void onPostClick(PostItem item);
    }

    private final List<PostItem> items;
    private final OnPostClickListener listener;
    private enum CardStyle { DEFAULT, COMPACT, SAVED, EXPLORE }

    private final CardStyle cardStyle;
    private Runnable onSavedStateChanged;

    public void setOnSavedStateChangedListener(Runnable listener) {
        onSavedStateChanged = listener;
    }

    public PostAdapter(List<PostItem> items, OnPostClickListener listener) {
        this(items, listener, CardStyle.DEFAULT);
    }

    public PostAdapter(List<PostItem> items, OnPostClickListener listener, boolean compactCards) {
        this(items, listener, compactCards ? CardStyle.COMPACT : CardStyle.DEFAULT);
    }

    public static PostAdapter forSavedPosts(List<PostItem> items, OnPostClickListener listener) {
        return new PostAdapter(items, listener, CardStyle.SAVED);
    }

    public static PostAdapter forExplorePosts(List<PostItem> items, OnPostClickListener listener) {
        return new PostAdapter(items, listener, CardStyle.EXPLORE);
    }

    private boolean usesListingGridStyle() {
        return cardStyle == CardStyle.SAVED || cardStyle == CardStyle.EXPLORE;
    }

    private PostAdapter(List<PostItem> items, OnPostClickListener listener, CardStyle cardStyle) {
        this.items = new ArrayList<>(items);
        this.listener = listener;
        this.cardStyle = cardStyle;
    }

    public void updateList(List<PostItem> newList) {
        AdapterUpdates.replace(this, items, newList,
                (before, after) -> before.getId().equals(after.getId()),
                // Saved state can change even when the PostItem instance is reused.
                (before, after) -> false);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPostCardBinding binding = ItemPostCardBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        boolean compactCards = cardStyle == CardStyle.COMPACT;
        float density = parent.getResources().getDisplayMetrics().density;
        int screenWidthDp = parent.getResources().getConfiguration().screenWidthDp;
        boolean largeFont = parent.getResources().getConfiguration().fontScale >= 1.3f;
        boolean isGrid = parent instanceof RecyclerView
                && ((RecyclerView) parent).getLayoutManager() instanceof GridLayoutManager;
        if (isGrid) {
            binding.getRoot().getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
            binding.framePostPhoto.getLayoutParams().height = Math.round(146 * density);
            binding.tvStatusTag.setVisibility(compactCards ? View.GONE : View.VISIBLE);
            binding.tvVipBadge.setVisibility(View.GONE);
        } else {
            int targetDp = largeFont
                    ? Math.min(240, screenWidthDp - 48)
                    : Math.min(176, Math.max(148, screenWidthDp - 140));
            binding.getRoot().getLayoutParams().width = Math.round(targetDp * density);
            binding.framePostPhoto.getLayoutParams().height = Math.round(116 * density);
        }
        if (compactCards) {
            binding.framePostPhoto.getLayoutParams().height = Math.round(96 * density);
            ViewGroup.MarginLayoutParams saveParams =
                    (ViewGroup.MarginLayoutParams) binding.ivSavePost.getLayoutParams();
            saveParams.setMargins(Math.round(2 * density), Math.round(2 * density),
                    Math.round(2 * density), Math.round(2 * density));
            binding.tvStatusTag.setVisibility(View.GONE);
            binding.tvPhotoCountBadge.setVisibility(View.GONE);
            binding.tvPostTitle.setTextSize(11);
            binding.tvPostPrice.setTextSize(13);
            binding.tvPostLocation.setTextSize(10);
            binding.tvPostTimeAgo.setTextSize(10);
            binding.layoutPostCardContent.setPadding(Math.round(8 * density), Math.round(7 * density),
                    Math.round(8 * density), Math.round(8 * density));
        }
        if (usesListingGridStyle()) {
            binding.getRoot().setStrokeColor(ContextCompat.getColor(parent.getContext(), R.color.fb_circle_btn));
            binding.tvPostPrice.setTextSize(15);
            binding.tvPostPrice.setTextColor(ContextCompat.getColor(parent.getContext(), R.color.loopi_primary));
            binding.tvPostTitle.setTextSize(13.5f);
            binding.tvPostTitle.setMinLines(2);
            binding.tvPostTitle.setLineSpacing(2f * density, 1f);
            binding.tvPostLocation.setTextSize(11.5f);
            binding.tvPostTimeAgo.setTextSize(11);
            int savePad = Math.round(14 * density);
            binding.ivSavePost.setPadding(savePad, savePad, savePad, savePad);
        }
        binding.tvPostOldPrice.setPaintFlags(
                binding.tvPostOldPrice.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        binding.getRoot().setForeground(AppCompatResources.getDrawable(
                parent.getContext(), R.drawable.bg_card_feedback));
        return new ViewHolder(binding, isGrid);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        PostItem item = items.get(position);
        boolean compactCards = cardStyle == CardStyle.COMPACT;

        int fallbackImage = resolveFallbackImageRes(item);
        String firstUri = firstValidImageUri(item);
        int photoCount = countValidImageUris(item);

        holder.binding.ivPostPhotoPlaceholder.setVisibility(View.GONE);
        if (firstUri != null) {
            if (!firstUri.equals(holder.boundImageUri) || (!holder.imageLoaded && !holder.imageLoading)) {
                holder.boundImageUri = firstUri;
                holder.imageLoaded = false;
                holder.imageLoading = true;
                boolean vectorFallback = isVectorIllustration(fallbackImage);
                applyIllustrationOrPhotoStyle(
                        holder.binding.ivPostImage,
                        holder.binding.framePostPhoto,
                        holder.binding.viewPhotoBottomScrim,
                        vectorFallback,
                        fallbackImage);
                final String expectedUri = firstUri;
                final int expectedFallback = fallbackImage;
                Object model = isHttpUrl(firstUri) ? firstUri : Uri.parse(firstUri);
                Glide.with(holder.binding.ivPostImage)
                        .load(model)
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .placeholder(fallbackImage)
                        .error(fallbackImage)
                        .centerCrop()
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(@Nullable GlideException e,
                                                        @Nullable Object m,
                                                        @NonNull Target<Drawable> target,
                                                        boolean isFirstResource) {
                                if (expectedUri.equals(holder.boundImageUri)) {
                                    holder.imageLoaded = false;
                                    holder.imageLoading = false;
                                    applyIllustrationOrPhotoStyle(
                                            holder.binding.ivPostImage,
                                            holder.binding.framePostPhoto,
                                            holder.binding.viewPhotoBottomScrim,
                                            isVectorIllustration(expectedFallback),
                                            expectedFallback);
                                }
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(@NonNull Drawable resource,
                                                           @NonNull Object m,
                                                           Target<Drawable> target,
                                                           @NonNull DataSource dataSource,
                                                           boolean isFirstResource) {
                                if (expectedUri.equals(holder.boundImageUri)) {
                                    holder.imageLoaded = true;
                                    holder.imageLoading = false;
                                    applyIllustrationOrPhotoStyle(
                                            holder.binding.ivPostImage,
                                            holder.binding.framePostPhoto,
                                            holder.binding.viewPhotoBottomScrim,
                                            false,
                                            0);
                                }
                                return false;
                            }
                        })
                        .into(holder.binding.ivPostImage);
            }
        } else {
            if (holder.boundImageUri != null) {
                Glide.with(holder.binding.ivPostImage).clear(holder.binding.ivPostImage);
            }
            holder.boundImageUri = null;
            holder.imageLoaded = false;
            holder.imageLoading = false;
            applyIllustrationOrPhotoStyle(
                    holder.binding.ivPostImage,
                    holder.binding.framePostPhoto,
                    holder.binding.viewPhotoBottomScrim,
                    isVectorIllustration(fallbackImage),
                    fallbackImage);
            holder.binding.ivPostImage.setImageResource(fallbackImage);
        }

        boolean showPhotoCount = photoCount > 1 && !compactCards;
        holder.binding.tvPhotoCountBadge.setVisibility(showPhotoCount ? View.VISIBLE : View.GONE);
        if (showPhotoCount) {
            holder.binding.tvPhotoCountBadge.setText("1/" + photoCount);
        }
        ViewGroup.MarginLayoutParams statusParams =
                (ViewGroup.MarginLayoutParams) holder.binding.tvStatusTag.getLayoutParams();
        int desiredStatusEnd = showPhotoCount ? holder.statusEndWithPhotoPx : holder.statusEndDefaultPx;
        if (statusParams.getMarginEnd() != desiredStatusEnd) {
            statusParams.setMarginEnd(desiredStatusEnd);
            holder.binding.tvStatusTag.setLayoutParams(statusParams);
        }

        holder.binding.tvPostTitle.setText(item.getTitle());
        holder.binding.tvPostDesc.setText(item.getDescription());
        holder.binding.tvPostPrice.setText(formatCardPrice(item));

        updateSaveButton(holder, item);

        String status = item.getStatusTag();
        if (item.isGroupPendingApproval()) status = "Chờ duyệt nhóm";
        else if (item.isGroupRejectedFromGroup()) status = "Đã gỡ khỏi nhóm";
        else if ("Cần tìm đồ thất lạc".equals(status)) status = "Đang tìm";
        else if ("Nhặt được của rơi".equals(status)) status = "Tìm chủ nhân";
        holder.binding.tvStatusTag.setText(status);
        int foreground = STATUS_FG_DEFAULT;
        ColorStateList background = STATUS_BG_DEFAULT;
        String normalized = ListingText.normalize(status);
        if (item.isGroupRejectedFromGroup()) {
            foreground = STATUS_FG_REJECTED;
            background = STATUS_BG_REJECTED;
        } else if (item.isGroupPendingApproval()) {
            foreground = STATUS_FG_PENDING;
            background = STATUS_BG_PENDING;
        } else if (normalized.contains("da ") || normalized.contains("dong")) {
            foreground = STATUS_FG_CLOSED;
            background = STATUS_BG_CLOSED;
        } else if (item.getPostType() == PostItem.PostType.THAT_LAC) {
            foreground = STATUS_FG_LOST;
            background = STATUS_BG_LOST;
        } else if (item.getPostType() == PostItem.PostType.NHAT_DUOC
                || "Tìm ở ghép".equals(status)) {
            foreground = STATUS_FG_FOUND;
            background = STATUS_BG_FOUND;
        } else if (item.getPostType() == PostItem.PostType.TANG_DO) {
            foreground = STATUS_FG_DEFAULT;
            background = STATUS_BG_DEFAULT;
        } else if (item.getPostType() == PostItem.PostType.TRAO_DOI) {
            foreground = STATUS_FG_EXCHANGE;
            background = STATUS_BG_EXCHANGE;
        }
        holder.binding.tvStatusTag.setTextColor(foreground);
        holder.binding.tvStatusTag.setBackgroundTintList(background);
        holder.binding.tvStatusTag.setVisibility(
                compactCards || cardStyle == CardStyle.SAVED ? View.GONE : View.VISIBLE);
        boolean isLostOrFound = item.getPostType() == PostItem.PostType.THAT_LAC
                || item.getPostType() == PostItem.PostType.NHAT_DUOC;
        holder.binding.tvVipBadge.setVisibility(item.isVipPost() && !holder.isGrid && !isLostOrFound
                ? View.VISIBLE : View.GONE);

        if (!compactCards && item.getOldPrice() != null && !item.getOldPrice().isEmpty()) {
            holder.binding.tvPostOldPrice.setVisibility(View.VISIBLE);
            holder.binding.tvPostOldPrice.setText(item.getOldPrice());
        } else {
            holder.binding.tvPostOldPrice.setVisibility(View.GONE);
        }

        holder.binding.tvPostLocation.setText(item.getLocation());
        String meta = item.isCloudBacked()
                ? item.getTimeAgo()
                : String.format(Locale.getDefault(), "%.1f km", item.getDistanceKm()) + " • " + item.getTimeAgo();
        if (cardStyle == CardStyle.SAVED && !TextUtils.isEmpty(status)) {
            meta = TextUtils.isEmpty(meta) ? status : holder.itemView.getContext()
                    .getString(R.string.saved_posts_listing_meta, status, meta);
        }
        holder.binding.tvPostTimeAgo.setText(meta);

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onPostClick(item);
        });
    }

    private void updateSaveButton(@NonNull ViewHolder holder, @NonNull PostItem item) {
        Context ctx = holder.itemView.getContext();
        boolean signedIn = LoopiDialogs.isSignedIn(ctx);
        boolean saved = signedIn && MockDataRepository.isPostSaved(item.getId());
        holder.binding.ivSavePost.setSelected(saved);
        holder.binding.ivSavePost.setImageResource(saved
                ? R.drawable.cs_ic_heart_filled
                : R.drawable.cs_ic_heart);
        holder.binding.ivSavePost.setColorFilter(saved ? holder.colorPrimary : holder.colorSecondary);
        holder.binding.ivSavePost.setContentDescription((saved ? "Bỏ lưu tin: " : "Lưu tin: ")
                + item.getTitle());
        holder.binding.ivSavePost.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (!LoopiDialogs.requireSignIn(ctx,
                    "Đăng nhập để lưu tin",
                    "Hãy đăng nhập tài khoản Loopi để lưu bài đăng vào mục Yêu thích.")) return;
            MockDataRepository.toggleSavedPost(item);
            updateSaveButton(holder, item);
            if (onSavedStateChanged != null) onSavedStateChanged.run();
        });
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        super.onViewRecycled(holder);
        holder.boundImageUri = null;
        holder.imageLoaded = false;
        holder.imageLoading = false;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static boolean isHttpUrl(@NonNull String uri) {
        return uri.startsWith("http://") || uri.startsWith("https://");
    }

    static int countValidImageUris(@NonNull PostItem item) {
        List<String> uris = item.getImageUris();
        if (uris == null || uris.isEmpty()) return 0;
        int count = 0;
        for (String uri : uris) {
            if (uri != null && !uri.trim().isEmpty()) count++;
        }
        return count;
    }

    @Nullable
    static String firstValidImageUri(@NonNull PostItem item) {
        List<String> uris = item.getImageUris();
        if (uris == null || uris.isEmpty()) return null;
        for (String uri : uris) {
            if (uri != null && !uri.trim().isEmpty()) return uri.trim();
        }
        return null;
    }

    static int resolveFallbackImageRes(@NonNull PostItem item) {
        int resId = item.getImageResId();
        String rawTitle = item.getTitle();
        String normTitle = ListingText.normalize(rawTitle);
        boolean genericIcon = resId == 0
                || resId == R.drawable.ic_cat_secondhand
                || resId == R.drawable.ic_cat_lostfound
                || resId == R.drawable.ic_cat_roomrental
                || resId == R.drawable.ic_cat_giveaway
                || resId == R.drawable.ic_empty_sprout_box;
        if (!genericIcon) {
            if (item.isCloudBacked()) {
                if (resId == R.drawable.ic_post_room_rental
                        && (normTitle.contains("studio") || normTitle.contains("chung cu"))) {
                    return R.drawable.ic_post_room_studio;
                }
                if (resId == R.drawable.ic_post_wallet_id || resId == R.drawable.ic_post_wallet_found) {
                    if (isSmartkeyListingTitle(normTitle)) {
                        return R.drawable.ic_post_smartkey;
                    }
                    if (isPetListingTitle(rawTitle, normTitle)) {
                        return R.drawable.ic_post_cat_pet;
                    }
                }
            }
            return resId;
        }
        PostItem.PostType type = item.getPostType();
        if (type == PostItem.PostType.NHA_TRO) {
            if ("Tìm ở ghép".equalsIgnoreCase(item.getStatusTag()) || normTitle.contains("o ghep")) {
                return R.drawable.ic_post_room_shared;
            }
            if (normTitle.contains("studio") || normTitle.contains("chung cu")) {
                return R.drawable.ic_post_room_studio;
            }
            return R.drawable.ic_post_room_rental;
        }
        if (type == PostItem.PostType.THAT_LAC || type == PostItem.PostType.NHAT_DUOC) {
            if (isSmartkeyListingTitle(normTitle)) {
                return R.drawable.ic_post_smartkey;
            }
            if (isPetListingTitle(rawTitle, normTitle)) {
                return R.drawable.ic_post_cat_pet;
            }
            return type == PostItem.PostType.NHAT_DUOC
                    ? R.drawable.ic_post_wallet_found : R.drawable.ic_post_wallet_id;
        }
        if (type == PostItem.PostType.TANG_DO) {
            return R.drawable.ic_post_books;
        }
        if (normTitle.contains("xe dap") || normTitle.contains("xe may")
                || normTitle.contains("vision") || normTitle.contains("scooter")) {
            return R.drawable.ic_post_bicycle;
        }
        if (normTitle.contains("sach") || normTitle.contains("giao trinh") || normTitle.contains("truyen")) {
            return R.drawable.ic_post_books;
        }
        if (normTitle.contains("dien thoai") || normTitle.contains("iphone")
                || normTitle.contains("samsung") || normTitle.contains("realme")
                || normTitle.contains("laptop") || normTitle.contains("may tinh")
                || normTitle.contains("tai nghe") || normTitle.contains("may anh")
                || normTitle.contains("ps4") || normTitle.contains("loa")) {
            return R.drawable.ic_post_smartphone;
        }
        return R.drawable.ic_post_desk_lamp;
    }

    private static boolean isSmartkeyListingTitle(@NonNull String normTitle) {
        return normTitle.contains("chia khoa")
                || normTitle.contains("smartkey")
                || normTitle.contains("khoa xe");
    }

    private static boolean isPetListingTitle(@Nullable String rawTitle, @NonNull String normTitle) {
        String lower = rawTitle == null ? "" : rawTitle.toLowerCase(Locale.ROOT);
        return lower.contains("mèo")
                || lower.contains("chó")
                || lower.contains("cún")
                || lower.contains("thú cưng")
                || normTitle.contains("thu cung")
                || normTitle.contains("con cho")
                || normTitle.contains("cho con")
                || normTitle.contains("cho meo")
                || normTitle.contains("tim meo")
                || normTitle.contains("poodle")
                || normTitle.contains("corgi")
                || normTitle.contains("husky")
                || normTitle.contains("alaska");
    }

    static boolean isVectorIllustration(int resId) {
        return resId == R.drawable.ic_post_room_rental
                || resId == R.drawable.ic_post_room_shared
                || resId == R.drawable.ic_post_room_studio
                || resId == R.drawable.ic_post_wallet_id
                || resId == R.drawable.ic_post_wallet_found
                || resId == R.drawable.ic_post_smartkey
                || resId == R.drawable.ic_post_cat_pet
                || resId == R.drawable.ic_post_books
                || resId == R.drawable.ic_post_smartphone
                || resId == R.drawable.ic_post_desk_lamp
                || resId == R.drawable.ic_post_bicycle
                || resId == R.drawable.ic_empty_sprout_box;
    }

    static int backdropColorForIllustration(@NonNull Context ctx, int resId) {
        if (resId == R.drawable.ic_post_room_rental) return BACKDROP_ROOM_RENTAL;
        if (resId == R.drawable.ic_post_room_shared) return BACKDROP_ROOM_SHARED;
        if (resId == R.drawable.ic_post_room_studio) return BACKDROP_ROOM_STUDIO;
        if (resId == R.drawable.ic_post_wallet_id) return BACKDROP_WALLET_ID;
        if (resId == R.drawable.ic_post_wallet_found) return BACKDROP_WALLET_FOUND;
        if (resId == R.drawable.ic_post_smartkey) return BACKDROP_SMARTKEY;
        if (resId == R.drawable.ic_post_cat_pet) return BACKDROP_CAT_PET;
        if (resId == R.drawable.ic_post_books) return BACKDROP_BOOKS;
        if (resId == R.drawable.ic_post_smartphone) return BACKDROP_SMARTPHONE;
        if (resId == R.drawable.ic_post_desk_lamp) return BACKDROP_DESK_LAMP;
        if (resId == R.drawable.ic_post_bicycle) return BACKDROP_BICYCLE;
        if (resId == R.drawable.ic_empty_sprout_box) return BACKDROP_EMPTY_BOX;
        return ContextCompat.getColor(ctx, R.color.fb_surface_gray);
    }

    static void applyIllustrationOrPhotoStyle(@NonNull ImageView imageView,
                                              @NonNull View photoFrame,
                                              @Nullable View scrimView,
                                              boolean showingVectorIllustration,
                                              int illustrationResId) {
        if (showingVectorIllustration) {
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            photoFrame.setBackgroundColor(
                    backdropColorForIllustration(imageView.getContext(), illustrationResId));
            if (scrimView != null) scrimView.setVisibility(View.GONE);
        } else {
            imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photoFrame.setBackgroundColor(
                    ContextCompat.getColor(imageView.getContext(), R.color.fb_surface_gray));
            if (scrimView != null) scrimView.setVisibility(View.VISIBLE);
        }
    }

    public static String formatCardPrice(@NonNull PostItem item) {
        String raw = item.getPrice();
        boolean isZeroOrFree = raw == null || raw.trim().isEmpty()
                || raw.contains("Miễn phí") || "0đ".equalsIgnoreCase(raw.trim());
        if (item.getPostType() == PostItem.PostType.NHAT_DUOC && isZeroOrFree) {
            return "Trao trả chủ nhân";
        }
        if (item.getPostType() == PostItem.PostType.THAT_LAC && isZeroOrFree) {
            return "Cần tìm lại";
        }
        if (item.getPostType() == PostItem.PostType.TRAO_DOI && isZeroOrFree) {
            return "Nhận trao đổi";
        }
        return raw;
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemPostCardBinding binding;
        final boolean isGrid;
        final int statusEndWithPhotoPx;
        final int statusEndDefaultPx;
        final int colorPrimary;
        final int colorSecondary;
        String boundImageUri;
        boolean imageLoaded;
        boolean imageLoading;

        ViewHolder(ItemPostCardBinding binding, boolean isGrid) {
            super(binding.getRoot());
            this.binding = binding;
            this.isGrid = isGrid;
            Context ctx = binding.getRoot().getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            this.statusEndWithPhotoPx = Math.round(52 * density);
            this.statusEndDefaultPx = Math.round(8 * density);
            this.colorPrimary = ContextCompat.getColor(ctx, R.color.loopi_primary);
            this.colorSecondary = ContextCompat.getColor(ctx, R.color.fb_text_secondary);
        }
    }
}
