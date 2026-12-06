package com.campus.share.ui.common;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.campus.share.R;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.databinding.ItemSocialFeedPostBinding;
import com.campus.share.model.PostItem;
import com.campus.share.utils.ListingText;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Full-bleed Facebook Android feed slab adapter with:
 * - Dual Group Avatar stack (square group icon + ringed author sub-avatar) for group posts
 * - ••• More Options & ✕ Instant Hide Post with Undo
 * - Inline "... xem thêm" caption expansion
 * - 100% edge-to-edge photos & 3-column Thích / Bình luận / Chia sẻ bar
 */
public final class SocialFeedAdapter extends RecyclerView.Adapter<SocialFeedAdapter.FeedViewHolder> {

    public interface Listener {
        void onOpenPost(@NonNull PostItem post, boolean focusComments);
        void onOpenAuthorWall(@NonNull PostItem post);
        void onOpenGroup(@NonNull String groupId, @NonNull String groupName);
        void onToggleLike(@NonNull PostItem post, int position);
        void onMessageSeller(@NonNull PostItem post);
        default void onSavedChanged() {}
        default void onPostHidden(@NonNull PostItem post) {}
        default void onRemovePostFromGroup(@NonNull PostItem post, int position) {}
        default void onAdminRemovePost(@NonNull PostItem post, int position) {}
        default void onJoinGroupFromPost(@NonNull String groupId, @NonNull String groupName) {}
    }

    private static final int STATUS_FG_DEFAULT = 0xFF176A56;
    private static final ColorStateList STATUS_BG_DEFAULT = ColorStateList.valueOf(0xFFE6F4ED);
    private static final int STATUS_FG_CLOSED = 0xFF57677D;
    private static final ColorStateList STATUS_BG_CLOSED = ColorStateList.valueOf(0xFFEDF1F6);
    private static final int STATUS_FG_LOST = 0xFFA34621;
    private static final ColorStateList STATUS_BG_LOST = ColorStateList.valueOf(0xFFFFF0E8);
    private static final int STATUS_FG_FOUND = 0xFF245A8D;
    private static final ColorStateList STATUS_BG_FOUND = ColorStateList.valueOf(0xFFEAF4FF);
    private static final int STATUS_FG_EXCHANGE = 0xFF5E35B1;
    private static final ColorStateList STATUS_BG_EXCHANGE = ColorStateList.valueOf(0xFFF3E8FF);

    private final List<PostItem> items = new ArrayList<>();
    private final Set<String> expandedIds = new HashSet<>();
    private final Map<String, String> groupCoverUrls = new HashMap<>();
    private final Set<String> joinedGroupIds = new HashSet<>();
    private final Listener listener;
    private boolean hideGroupBadge;
    private boolean showInlineGroupJoin;
    private String groupOwnerUid = "";
    private boolean viewerIsGroupAdmin;
    private Snackbar activeHideSnackbar;

    public SocialFeedAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setGroupFeedMetadata(@NonNull Map<String, String> coverUrls,
                                     @NonNull Set<String> joinedOrPendingGroupIds,
                                     boolean showInlineJoin) {
        boolean changed = this.showInlineGroupJoin != showInlineJoin
                || !this.groupCoverUrls.equals(coverUrls)
                || !this.joinedGroupIds.equals(joinedOrPendingGroupIds);
        this.showInlineGroupJoin = showInlineJoin;
        this.groupCoverUrls.clear();
        this.groupCoverUrls.putAll(coverUrls);
        this.joinedGroupIds.clear();
        this.joinedGroupIds.addAll(joinedOrPendingGroupIds);
        if (changed && !items.isEmpty()) {
            notifyItemRangeChanged(0, items.size());
        }
    }

    public void setHideGroupBadge(boolean hideGroupBadge) {
        this.hideGroupBadge = hideGroupBadge;
    }

    public void setGroupOwnerUid(@Nullable String groupOwnerUid) {
        String owner = groupOwnerUid == null ? "" : groupOwnerUid.trim();
        if (owner.equals(this.groupOwnerUid)) return;
        this.groupOwnerUid = owner;
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size());
        }
    }

    public void setViewerIsGroupAdmin(boolean viewerIsGroupAdmin) {
        if (this.viewerIsGroupAdmin == viewerIsGroupAdmin) return;
        this.viewerIsGroupAdmin = viewerIsGroupAdmin;
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size());
        }
    }

    public void dismissActiveSnackbar() {
        if (activeHideSnackbar != null) {
            activeHideSnackbar.dismiss();
            activeHideSnackbar = null;
        }
    }

    public void submitList(@NonNull List<PostItem> posts) {
        AdapterUpdates.replace(this, items, posts,
                (before, after) -> before.getId().equals(after.getId()),
                (before, after) -> false);
    }

    @NonNull
    @Override
    public FeedViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemSocialFeedPostBinding binding = ItemSocialFeedPostBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new FeedViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull FeedViewHolder holder, int position) {
        holder.bind(items.get(position), hideGroupBadge, groupOwnerUid,
                viewerIsGroupAdmin, expandedIds, listener, this);
    }

    @Override
    public void onViewRecycled(@NonNull FeedViewHolder holder) {
        super.onViewRecycled(holder);
        holder.resetPhotoTracking();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    void hideAt(int position, @NonNull View anchor) {
        if (position < 0 || position >= items.size()) return;
        Context ctx = anchor.getContext();
        PostItem removed = items.remove(position);
        UgcModerationStore.hidePost(ctx, removed);
        notifyItemRemoved(position);
        notifyItemRangeChanged(position, items.size() - position);
        listener.onPostHidden(removed);

        dismissActiveSnackbar();
        if (!anchor.isAttachedToWindow()) return;
        Snackbar snackbar = Snackbar.make(anchor, "Đã ẩn bài viết khỏi bảng tin", Snackbar.LENGTH_LONG)
                .setAction("Hoàn tác", v -> {
                    UgcModerationStore.unhidePost(ctx, removed.getId());
                    int insertPos = Math.min(position, items.size());
                    items.add(insertPos, removed);
                    notifyItemInserted(insertPos);
                });
        activeHideSnackbar = snackbar;
        snackbar.show();
    }

    static final class FeedViewHolder extends RecyclerView.ViewHolder {
        private final ItemSocialFeedPostBinding binding;
        private final int colorPrimary;
        private final int colorSecondary;
        private final int colorTextPrimary;
        private final int groupMetaMaxWidthPx;
        private final int soloMetaMaxWidthPx;
        private final int likeSummaryMarginPx;
        @Nullable private final Typeface likeFontBold;
        @Nullable private final Typeface likeFontNormal;
        private String boundImageUri;
        private String boundGroupCoverUri;
        private boolean imageLoaded;
        private boolean imageLoading;

        FeedViewHolder(@NonNull ItemSocialFeedPostBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            Context ctx = binding.getRoot().getContext();
            float density = ctx.getResources().getDisplayMetrics().density;
            this.colorPrimary = ContextCompat.getColor(ctx, R.color.loopi_primary);
            this.colorSecondary = ContextCompat.getColor(ctx, R.color.fb_text_secondary);
            this.colorTextPrimary = ContextCompat.getColor(ctx, R.color.fb_text_primary);
            this.groupMetaMaxWidthPx = Math.round(148 * density);
            this.soloMetaMaxWidthPx = Math.round(228 * density);
            this.likeSummaryMarginPx = Math.round(6 * density);
            Typeface baseFont = ResourcesCompat.getFont(ctx, R.font.be_vietnam_pro);
            if (baseFont != null) {
                this.likeFontBold = Typeface.create(baseFont, Typeface.BOLD);
                this.likeFontNormal = Typeface.create(baseFont, Typeface.NORMAL);
            } else {
                this.likeFontBold = null;
                this.likeFontNormal = null;
            }
            binding.ivFeedThirdIcon.setImageResource(R.drawable.cs_ic_share);
            binding.tvFeedThirdLabel.setText("Chia sẻ");
        }

        void resetPhotoTracking() {
            boundImageUri = null;
            boundGroupCoverUri = null;
            imageLoaded = false;
            imageLoading = false;
        }

        void bind(@NonNull PostItem item,
                  boolean hideGroupBadge,
                  @NonNull String groupOwnerUid,
                  boolean viewerIsGroupAdmin,
                  @NonNull Set<String> expandedIds,
                  @NonNull Listener listener,
                  @NonNull SocialFeedAdapter ownerAdapter) {
            Context ctx = binding.getRoot().getContext();
            String author = item.getContactName() == null || item.getContactName().trim().isEmpty()
                    ? "Thành viên Loopi" : item.getContactName().trim();

            View.OnClickListener authorClick = v -> listener.onOpenAuthorWall(item);
            boolean showAsGroupPost = !hideGroupBadge && item.hasGroup();

            if (showAsGroupPost) {
                final String gId = item.getGroupId();
                final String gName = item.getGroupName();
                View.OnClickListener groupClick = v -> listener.onOpenGroup(gId, gName);
                binding.frameGroupAvatarStack.setVisibility(View.VISIBLE);
                binding.btnFeedAuthorAvatar.setVisibility(View.GONE);
                PublicProfileRepository.bindAvatar(
                        ctx, item.getSellerUid(), author,
                        binding.ivSubAuthorAvatar, binding.tvSubAuthorInitials);

                String groupCover = ownerAdapter.groupCoverUrls.get(gId);
                if (groupCover != null && !groupCover.isEmpty()) {
                    binding.ivGroupSquareCover.setVisibility(View.VISIBLE);
                    if (!groupCover.equals(boundGroupCoverUri)) {
                        boundGroupCoverUri = groupCover;
                        Object model = (groupCover.startsWith("http://") || groupCover.startsWith("https://"))
                                ? groupCover : Uri.parse(groupCover);
                        Glide.with(binding.ivGroupSquareCover)
                                .load(model)
                                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                                .centerCrop()
                                .into(binding.ivGroupSquareCover);
                    }
                } else {
                    if (boundGroupCoverUri != null) {
                        Glide.with(binding.ivGroupSquareCover).clear(binding.ivGroupSquareCover);
                        boundGroupCoverUri = null;
                    }
                    binding.ivGroupSquareCover.setVisibility(View.GONE);
                }

                binding.frameGroupAvatarStack.setOnClickListener(groupClick);
                binding.btnSubAuthorAvatar.setOnClickListener(authorClick);

                boolean canOfferJoin = ownerAdapter.showInlineGroupJoin
                        && !gId.isEmpty()
                        && !ownerAdapter.joinedGroupIds.contains(gId);
                binding.tvFeedPrimaryHeader.setMaxLines(2);
                if (canOfferJoin) {
                    SpannableStringBuilder sb = new SpannableStringBuilder();
                    sb.append(gName);
                    sb.setSpan(new ClickableSpan() {
                        @Override
                        public void onClick(@NonNull View widget) {
                            listener.onOpenGroup(gId, gName);
                        }

                        @Override
                        public void updateDrawState(@NonNull TextPaint ds) {
                            ds.setColor(colorTextPrimary);
                            ds.setUnderlineText(false);
                        }
                    }, 0, gName.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

                    int dotStart = sb.length();
                    sb.append(" ·\u00A0");
                    sb.setSpan(new ForegroundColorSpan(colorSecondary),
                            dotStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.setSpan(new StyleSpan(Typeface.NORMAL),
                            dotStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

                    int joinStart = sb.length();
                    sb.append("Tham\u00A0gia");
                    sb.setSpan(new ClickableSpan() {
                        @Override
                        public void onClick(@NonNull View widget) {
                            widget.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            listener.onJoinGroupFromPost(gId, gName);
                        }

                        @Override
                        public void updateDrawState(@NonNull TextPaint ds) {
                            ds.setColor(colorPrimary);
                            ds.setUnderlineText(false);
                        }
                    }, joinStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

                    binding.tvFeedPrimaryHeader.setOnClickListener(null);
                    binding.tvFeedPrimaryHeader.setMovementMethod(LinkMovementMethod.getInstance());
                    binding.tvFeedPrimaryHeader.setHighlightColor(Color.TRANSPARENT);
                    binding.tvFeedPrimaryHeader.setText(sb);
                } else {
                    binding.tvFeedPrimaryHeader.setMovementMethod(null);
                    binding.tvFeedPrimaryHeader.setText(gName);
                    binding.tvFeedPrimaryHeader.setOnClickListener(groupClick);
                }

                binding.tvFeedAuthorName.setVisibility(View.VISIBLE);
                binding.tvFeedAuthorName.setText(author);
                binding.tvFeedAuthorName.setOnClickListener(authorClick);
                binding.tvFeedMetaSub.setMaxWidth(groupMetaMaxWidthPx);
                binding.tvFeedMetaSub.setText(" · " + item.getTimeAgo() + " · " + item.getLocation());
            } else {
                if (boundGroupCoverUri != null) {
                    Glide.with(binding.ivGroupSquareCover).clear(binding.ivGroupSquareCover);
                    boundGroupCoverUri = null;
                }
                binding.frameGroupAvatarStack.setVisibility(View.GONE);
                binding.btnFeedAuthorAvatar.setVisibility(View.VISIBLE);
                PublicProfileRepository.bindAvatar(
                        ctx, item.getSellerUid(), author,
                        binding.ivFeedAuthorAvatar, binding.tvFeedAuthorInitials);
                binding.btnFeedAuthorAvatar.setOnClickListener(authorClick);

                binding.tvFeedPrimaryHeader.setMovementMethod(null);
                binding.tvFeedPrimaryHeader.setMaxLines(1);
                binding.tvFeedPrimaryHeader.setText(author);
                binding.tvFeedPrimaryHeader.setOnClickListener(authorClick);

                // Keep tvFeedAuthorName bound for accessibility/tests while hiding duplicate text
                binding.tvFeedAuthorName.setText(author);
                binding.tvFeedAuthorName.setVisibility(View.GONE);
                binding.tvFeedMetaSub.setMaxWidth(soloMetaMaxWidthPx);
                binding.tvFeedMetaSub.setText(item.getTimeAgo() + " · " + item.getLocation());
            }

            // ••• More Options & ✕ Hide Post
            boolean authorIsGroupAdmin = !groupOwnerUid.isEmpty()
                    && groupOwnerUid.equals(item.getSellerUid())
                    && !showAsGroupPost;
            binding.tvFeedAdminBadge.setVisibility(authorIsGroupAdmin ? View.VISIBLE : View.GONE);
            binding.btnFeedMore.setOnClickListener(v -> showMoreMenu(
                    ctx, item, viewerIsGroupAdmin, v, listener, ownerAdapter));
            binding.btnFeedHide.setOnClickListener(v -> ownerAdapter.hideAt(getBindingAdapterPosition(), v));

            bindStatusBadge(item);

            binding.tvFeedTitle.setText(item.getTitle());
            binding.tvFeedPrice.setText(PostAdapter.formatCardPrice(item));

            String desc = item.getDescription() == null ? "" : item.getDescription().trim();
            if (desc.isEmpty()) {
                binding.tvFeedDescription.setVisibility(View.GONE);
                binding.tvFeedSeeMore.setVisibility(View.GONE);
            } else {
                binding.tvFeedDescription.setVisibility(View.VISIBLE);
                binding.tvFeedDescription.setText(desc);
                boolean expanded = expandedIds.contains(item.getId());
                boolean longText = desc.length() > 105;
                binding.tvFeedDescription.setMaxLines(expanded ? 30 : 3);
                binding.tvFeedSeeMore.setVisibility(!expanded && longText ? View.VISIBLE : View.GONE);
                binding.tvFeedSeeMore.setOnClickListener(v -> {
                    expandedIds.add(item.getId());
                    binding.tvFeedDescription.setMaxLines(30);
                    binding.tvFeedSeeMore.setVisibility(View.GONE);
                });
            }

            // Full-bleed Photo
            String firstUri = PostAdapter.firstValidImageUri(item);
            int photoCount = PostAdapter.countValidImageUris(item);
            int fallbackRes = PostAdapter.resolveFallbackImageRes(item);
            if (firstUri != null) {
                binding.frameFeedPhoto.setVisibility(View.VISIBLE);
                if (!firstUri.equals(boundImageUri) || (!imageLoaded && !imageLoading)) {
                    boundImageUri = firstUri;
                    imageLoaded = false;
                    imageLoading = true;
                    boolean vectorFallback = PostAdapter.isVectorIllustration(fallbackRes);
                    PostAdapter.applyIllustrationOrPhotoStyle(
                            binding.ivFeedPhoto, binding.frameFeedPhoto, null, vectorFallback, fallbackRes);
                    final String expectedUri = firstUri;
                    final int expectedFallback = fallbackRes;
                    Object model = PostAdapter.isHttpUrl(firstUri) ? firstUri : Uri.parse(firstUri);
                    Glide.with(binding.ivFeedPhoto)
                            .load(model)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                            .placeholder(fallbackRes)
                            .error(fallbackRes)
                            .centerCrop()
                            .listener(new RequestListener<Drawable>() {
                                @Override
                                public boolean onLoadFailed(@Nullable GlideException e,
                                                            @Nullable Object m,
                                                            @NonNull Target<Drawable> target,
                                                            boolean isFirstResource) {
                                    if (expectedUri.equals(boundImageUri)) {
                                        imageLoaded = false;
                                        imageLoading = false;
                                        PostAdapter.applyIllustrationOrPhotoStyle(
                                                binding.ivFeedPhoto,
                                                binding.frameFeedPhoto,
                                                null,
                                                PostAdapter.isVectorIllustration(expectedFallback),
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
                                    if (expectedUri.equals(boundImageUri)) {
                                        imageLoaded = true;
                                        imageLoading = false;
                                        PostAdapter.applyIllustrationOrPhotoStyle(
                                                binding.ivFeedPhoto,
                                                binding.frameFeedPhoto,
                                                null,
                                                false,
                                                0);
                                    }
                                    return false;
                                }
                            })
                            .into(binding.ivFeedPhoto);
                }
                if (photoCount > 1) {
                    binding.tvFeedPhotoCount.setVisibility(View.VISIBLE);
                    binding.tvFeedPhotoCount.setText("+" + (photoCount - 1) + " ảnh");
                } else {
                    binding.tvFeedPhotoCount.setVisibility(View.GONE);
                }
            } else if (!item.isCloudBacked()) {
                binding.frameFeedPhoto.setVisibility(View.VISIBLE);
                if (boundImageUri != null) {
                    Glide.with(binding.ivFeedPhoto).clear(binding.ivFeedPhoto);
                }
                resetPhotoTracking();
                PostAdapter.applyIllustrationOrPhotoStyle(
                        binding.ivFeedPhoto,
                        binding.frameFeedPhoto,
                        null,
                        PostAdapter.isVectorIllustration(fallbackRes),
                        fallbackRes);
                binding.ivFeedPhoto.setImageResource(fallbackRes);
                binding.tvFeedPhotoCount.setVisibility(View.GONE);
            } else {
                if (boundImageUri != null) {
                    Glide.with(binding.ivFeedPhoto).clear(binding.ivFeedPhoto);
                }
                resetPhotoTracking();
                binding.frameFeedPhoto.setVisibility(View.GONE);
                binding.tvFeedPhotoCount.setVisibility(View.GONE);
            }

            View.OnClickListener openDetails = v -> listener.onOpenPost(item, false);
            binding.layoutFeedTextBody.setOnClickListener(openDetails);
            binding.frameFeedPhoto.setOnClickListener(openDetails);

            // Reaction counts row
            int likes = item.getLikeCount();
            int comments = item.getCommentCount();
            binding.frameReactionBadge.setVisibility(likes > 0 ? View.VISIBLE : View.GONE);
            ViewGroup.MarginLayoutParams likesParams =
                    (ViewGroup.MarginLayoutParams) binding.tvFeedLikesSummary.getLayoutParams();
            int desiredLikeStart = likes > 0 ? likeSummaryMarginPx : 0;
            if (likesParams.getMarginStart() != desiredLikeStart) {
                likesParams.setMarginStart(desiredLikeStart);
                binding.tvFeedLikesSummary.setLayoutParams(likesParams);
            }
            binding.tvFeedLikesSummary.setText(likes > 0 ? String.valueOf(likes) : "Chưa có lượt thích");
            binding.tvFeedCommentsSummary.setText(comments > 0 ? comments + " bình luận" : "Bình luận");
            binding.tvFeedCommentsSummary.setOnClickListener(v -> listener.onOpenPost(item, true));

            // 3-Button Bar: Thích | Bình luận | Chia sẻ
            boolean liked = item.isLikedByMe();
            binding.btnFeedLike.setSelected(liked);
            binding.ivFeedLikeIcon.setImageResource(
                    liked ? R.drawable.cs_ic_thumb_up_filled : R.drawable.cs_ic_thumb_up);
            int likeColor = liked ? colorPrimary : colorSecondary;
            binding.ivFeedLikeIcon.setColorFilter(likeColor);
            binding.tvFeedLikeLabel.setTextColor(likeColor);
            if (liked && likeFontBold != null) {
                binding.tvFeedLikeLabel.setTypeface(likeFontBold);
            } else if (!liked && likeFontNormal != null) {
                binding.tvFeedLikeLabel.setTypeface(likeFontNormal);
            } else {
                binding.tvFeedLikeLabel.setTypeface(
                        binding.tvFeedLikeLabel.getTypeface(),
                        liked ? Typeface.BOLD : Typeface.NORMAL);
            }
            binding.tvFeedLikeLabel.setText(liked ? "Đã thích" : "Thích");
            binding.btnFeedLike.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                int adapterPos = getBindingAdapterPosition();
                if (adapterPos != RecyclerView.NO_POSITION) {
                    listener.onToggleLike(item, adapterPos);
                }
            });

            binding.btnFeedComment.setOnClickListener(v -> listener.onOpenPost(item, true));
            binding.btnFeedShare.setOnClickListener(v -> sharePost(ctx, item));
        }

        private void showMoreMenu(@NonNull Context ctx,
                                  @NonNull PostItem item,
                                  boolean viewerIsGroupAdmin,
                                  @NonNull View anchor,
                                  @NonNull Listener listener,
                                  @NonNull SocialFeedAdapter ownerAdapter) {
            boolean saved = LoopiDialogs.isSignedIn(ctx) && MockDataRepository.isPostSaved(item.getId());
            List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
            items.add(LoopiBottomSheets.ActionItem.standard(
                    saved ? "Bỏ lưu bài viết" : "Lưu bài viết",
                    saved ? "Gỡ khỏi danh sách Tin đã lưu của bạn" : "Lưu lại để xem sau trong mục Tin đã lưu",
                    saved ? R.drawable.cs_ic_bookmark_filled : R.drawable.cs_ic_bookmark,
                    () -> {
                        if (!LoopiDialogs.requireSignIn(ctx,
                                "Đăng nhập để lưu tin",
                                "Hãy đăng nhập tài khoản Loopi để lưu bài đăng vào mục Yêu thích.")) return;
                        anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        MockDataRepository.toggleSavedPost(item);
                        listener.onSavedChanged();
                        Toast.makeText(ctx, saved ? "Đã bỏ lưu bài viết" : "Đã lưu bài viết", Toast.LENGTH_SHORT).show();
                    }));
            items.add(LoopiBottomSheets.ActionItem.nav(
                    "Xem trang cá nhân " + item.getContactName(),
                    "Xem bài viết khác và uy tín người đăng",
                    R.drawable.cs_ic_user,
                    () -> listener.onOpenAuthorWall(item)));
            if (!item.isOwnedByCurrentUser()) {
                items.add(LoopiBottomSheets.ActionItem.nav(
                        "Nhắn tin cho " + item.getContactName(),
                        "Trao đổi trực tiếp về bài đăng này",
                        R.drawable.cs_ic_messenger,
                        () -> listener.onMessageSeller(item)));
            }
            if (item.hasGroup()) {
                items.add(LoopiBottomSheets.ActionItem.nav(
                        "Vào nhóm " + item.getGroupName(),
                        "Xem thêm bài đăng trong hội nhóm",
                        R.drawable.cs_ic_groups,
                        () -> listener.onOpenGroup(item.getGroupId(), item.getGroupName())));
            }
            if (viewerIsGroupAdmin && item.hasGroup()) {
                items.add(LoopiBottomSheets.ActionItem.danger(
                        "Gỡ bài khỏi nhóm (Quản trị viên)",
                        "Ẩn bài đăng này khỏi bảng tin nhóm",
                        R.drawable.ic_form_delete,
                        () -> listener.onRemovePostFromGroup(item, getBindingAdapterPosition())));
            }
            FirebaseUser viewer = null;
            try {
                viewer = FirebaseAuth.getInstance().getCurrentUser();
            } catch (IllegalStateException ignored) {}
            if (item.isCloudBacked() && viewer != null
                    && AdminModerationRepository.peekCachedIsAdmin(viewer.getUid())) {
                items.add(LoopiBottomSheets.ActionItem.danger(
                        "Gỡ bài vi phạm (Admin hệ thống)",
                        "Gỡ tin khỏi toàn hệ thống Loopi",
                        R.drawable.ic_inbox_shield,
                        () -> listener.onAdminRemovePost(item, getBindingAdapterPosition())));
            }
            if (!item.isOwnedByCurrentUser()) {
                items.add(LoopiBottomSheets.ActionItem.standard(
                        "Ẩn bài viết khỏi bảng tin",
                        "Ít nhìn thấy bài đăng tương tự hơn",
                        R.drawable.ic_account_moderation,
                        () -> ownerAdapter.hideAt(getBindingAdapterPosition(), anchor)));
                items.add(LoopiBottomSheets.ActionItem.danger(
                        "Báo cáo bài viết vi phạm",
                        "Báo tin giả mạo, lừa đảo hoặc spam",
                        R.drawable.ic_inbox_shield,
                        () -> {
                            UgcModerationStore.reportPost(ctx, item, "Báo cáo từ bảng tin");
                            new AdminModerationRepository().submitListingReport(
                                    item, "Báo cáo vi phạm từ bảng tin cộng đồng");
                            ownerAdapter.hideAt(getBindingAdapterPosition(), anchor);
                            Toast.makeText(ctx, "Đã gửi báo cáo tới Quản trị viên", Toast.LENGTH_SHORT).show();
                        }));
            }
            LoopiBottomSheets.showActions(ctx, item.getTitle(), "Tùy chọn bài viết", items, null);
        }

        private static void sharePost(@NonNull Context ctx, @NonNull PostItem item) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, item.getTitle() + " (" + PostAdapter.formatCardPrice(item)
                    + ") - " + item.getLocation() + " trên cộng đồng Loopi.");
            ctx.startActivity(Intent.createChooser(share, "Chia sẻ bài viết"));
        }

        private void bindStatusBadge(@NonNull PostItem item) {
            String status = item.getStatusTag();
            if ("Cần tìm đồ thất lạc".equals(status)) status = "Đang tìm";
            else if ("Nhặt được của rơi".equals(status)) status = "Tìm chủ nhân";
            else if ("Đang mở giao lưu".equals(status)) status = "Nhận trao đổi";
            binding.tvFeedStatusTag.setText(status);

            int fg = STATUS_FG_DEFAULT;
            ColorStateList bg = STATUS_BG_DEFAULT;
            String norm = ListingText.normalize(status);
            if (norm.contains("da ") || norm.contains("dong")) {
                fg = STATUS_FG_CLOSED;
                bg = STATUS_BG_CLOSED;
            } else if (item.getPostType() == PostItem.PostType.THAT_LAC) {
                fg = STATUS_FG_LOST;
                bg = STATUS_BG_LOST;
            } else if (item.getPostType() == PostItem.PostType.NHAT_DUOC
                    || "Tìm ở ghép".equals(status)) {
                fg = STATUS_FG_FOUND;
                bg = STATUS_BG_FOUND;
            } else if (item.getPostType() == PostItem.PostType.TRAO_DOI) {
                fg = STATUS_FG_EXCHANGE;
                bg = STATUS_BG_EXCHANGE;
            }
            binding.tvFeedStatusTag.setTextColor(fg);
            binding.tvFeedStatusTag.setBackgroundTintList(bg);
        }
    }
}
