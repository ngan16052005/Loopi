package com.campus.share.ui.admin;

import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.databinding.ItemAdminModerationBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.ModerationReport;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.ui.common.PostAdapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class AdminModerationAdapter extends RecyclerView.Adapter<AdminModerationAdapter.RowViewHolder> {

    private static final int COLOR_DANGER_FG = 0xFFB42318;
    private static final int COLOR_DANGER_BG = 0xFFFEE4E2;
    private static final int COLOR_SUCCESS_FG = 0xFF137333;
    private static final int COLOR_SUCCESS_BG = 0xFFE6F4EA;
    private static final int COLOR_MUTED_FG = 0xFF65676B;
    private static final int COLOR_MUTED_BG = 0xFFE4E6EB;
    private static final int COLOR_WARN_FG = 0xFFB45309;
    private static final int COLOR_WARN_BG = 0xFFFFF4E5;
    private static final int COLOR_INFO_FG = 0xFF1857B7;
    private static final int COLOR_INFO_BG = 0xFFE7F3FF;
    private static final int COLOR_REPORT_REASON_FG = 0xFF8A2D19;
    private static final int COLOR_REPORT_REASON_BG = 0xFFFFF4ED;
    private static final int COLOR_GROUP_DESC_FG = 0xFF344054;
    private static final int COLOR_GROUP_DESC_BG = 0xFFF0F2F5;
    private static final int COLOR_REMOVE_BTN_BG = 0xFFC62828;

    public static final class AdminRow {
        @Nullable public final ModerationReport report;
        @Nullable public final PostItem listing;
        @Nullable public final CommunityGroup group;

        private AdminRow(@Nullable ModerationReport report,
                         @Nullable PostItem listing,
                         @Nullable CommunityGroup group) {
            this.report = report;
            this.listing = listing;
            this.group = group;
        }

        public static AdminRow forReport(@NonNull ModerationReport report, @Nullable PostItem matchedListing) {
            return new AdminRow(report, matchedListing, null);
        }

        public static AdminRow forListing(@NonNull PostItem listing) {
            return new AdminRow(null, listing, null);
        }

        public static AdminRow forGroup(@NonNull CommunityGroup group) {
            return new AdminRow(null, null, group);
        }
    }

    public interface Listener {
        void onViewListing(@NonNull PostItem post);
        void onDismissReport(@NonNull ModerationReport report);
        void onApprovePendingListing(@NonNull PostItem post);
        void onRemoveListing(@NonNull String listingId, @NonNull String title, @Nullable ModerationReport sourceReport);
        void onRestoreListing(@NonNull PostItem post);
        void onViewGroup(@NonNull CommunityGroup group);
        void onToggleGroupStatus(@NonNull CommunityGroup group);
    }

    private final List<AdminRow> items = new ArrayList<>();
    private final Listener listener;

    public AdminModerationAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void submitRows(@NonNull List<AdminRow> newRows) {
        AdapterUpdates.replace(this, items, newRows,
                AdminModerationAdapter::areRowsSameItem,
                AdminModerationAdapter::areRowsSameContent);
    }

    private static boolean areRowsSameItem(@NonNull AdminRow a, @NonNull AdminRow b) {
        if (a.report != null || b.report != null) {
            return a.report != null && b.report != null && a.report.getId().equals(b.report.getId());
        }
        if (a.listing != null || b.listing != null) {
            return a.listing != null && b.listing != null && Objects.equals(a.listing.getId(), b.listing.getId());
        }
        if (a.group != null || b.group != null) {
            return a.group != null && b.group != null && a.group.getId().equals(b.group.getId());
        }
        return false;
    }

    private static boolean areRowsSameContent(@NonNull AdminRow a, @NonNull AdminRow b) {
        if (a.report != null && b.report != null) {
            return a.report.getStatus().equals(b.report.getStatus())
                    && a.report.getTargetType().equals(b.report.getTargetType())
                    && a.report.getListingId().equals(b.report.getListingId())
                    && a.report.getListingTitle().equals(b.report.getListingTitle())
                    && a.report.getSellerName().equals(b.report.getSellerName())
                    && a.report.getReporterUid().equals(b.report.getReporterUid())
                    && a.report.getReason().equals(b.report.getReason())
                    && a.report.getCreatedAtText().equals(b.report.getCreatedAtText())
                    && areListingsSameVisualState(a.listing, b.listing);
        }
        if (a.listing != null && b.listing != null) {
            return areListingsSameVisualState(a.listing, b.listing);
        }
        if (a.group != null && b.group != null) {
            return a.group.isRemoved() == b.group.isRemoved()
                    && a.group.getMemberCount() == b.group.getMemberCount()
                    && a.group.getTopicTag().equals(b.group.getTopicTag())
                    && a.group.getName().equals(b.group.getName())
                    && a.group.getCreatorName().equals(b.group.getCreatorName())
                    && a.group.getLocationScope().equals(b.group.getLocationScope())
                    && a.group.getDescription().equals(b.group.getDescription());
        }
        return false;
    }

    private static boolean areListingsSameVisualState(@Nullable PostItem a, @Nullable PostItem b) {
        if (a == null || b == null) return a == b;
        return a.getReportCount() == b.getReportCount()
                && a.getImageResId() == b.getImageResId()
                && a.isPendingAdminReview() == b.isPendingAdminReview()
                && a.getPostType() == b.getPostType()
                && Objects.equals(a.getId(), b.getId())
                && Objects.equals(a.getTitle(), b.getTitle())
                && Objects.equals(a.getStatusTag(), b.getStatusTag())
                && Objects.equals(a.getModerationReason(), b.getModerationReason())
                && Objects.equals(a.getPrice(), b.getPrice())
                && Objects.equals(a.getContactName(), b.getContactName())
                && Objects.equals(a.getLocation(), b.getLocation())
                && Objects.equals(a.getTimeAgo(), b.getTimeAgo())
                && Objects.equals(firstImageUri(a), firstImageUri(b));
    }

    @Nullable
    private static String firstImageUri(@NonNull PostItem post) {
        List<String> uris = post.getImageUris();
        return uris == null || uris.isEmpty() ? null : uris.get(0);
    }

    public static Map<String, PostItem> indexById(@NonNull List<PostItem> listings) {
        Map<String, PostItem> map = new HashMap<>();
        for (PostItem p : listings) {
            if (p != null && p.getId() != null) map.put(p.getId(), p);
        }
        return map;
    }

    @NonNull
    @Override
    public RowViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemAdminModerationBinding binding = ItemAdminModerationBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new RowViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull RowViewHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public void onViewRecycled(@NonNull RowViewHolder holder) {
        holder.recycle();
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class RowViewHolder extends RecyclerView.ViewHolder {
        private final ItemAdminModerationBinding binding;

        RowViewHolder(@NonNull ItemAdminModerationBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void recycle() {
            Glide.with(binding.ivAdminItemThumb).clear(binding.ivAdminItemThumb);
            binding.layoutAdminContent.setOnClickListener(null);
            binding.btnAdminViewListing.setOnClickListener(null);
            binding.btnAdminSecondaryAction.setOnClickListener(null);
            binding.btnAdminPrimaryAction.setOnClickListener(null);
        }

        void bind(@NonNull AdminRow row, @NonNull Listener listener) {
            if (row.report != null) {
                bindReport(row.report, row.listing, listener);
            } else if (row.listing != null) {
                bindListing(row.listing, listener);
            } else if (row.group != null) {
                bindGroup(row.group, listener);
            }
        }

        private void bindReport(@NonNull ModerationReport report,
                                @Nullable PostItem listing,
                                @NonNull Listener listener) {
            boolean open = report.isOpen();
            binding.tvAdminPrimaryBadge.setText(report.statusLabel());
            if (open) {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_DANGER_FG, COLOR_DANGER_BG);
            } else if (ModerationReport.STATUS_RESOLVED.equals(report.getStatus())) {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_SUCCESS_FG, COLOR_SUCCESS_BG);
            } else {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_MUTED_FG, COLOR_MUTED_BG);
            }

            boolean isChat = ModerationReport.TARGET_CHAT_ROOM.equals(report.getTargetType());
            int reportCount = listing != null ? listing.getReportCount() : 0;
            if (reportCount > 1) {
                binding.tvAdminSecondaryBadge.setText(reportCount + " báo cáo · " + (isChat ? "Chat" : "Tin"));
                if (reportCount >= 3) {
                    tintBadge(binding.tvAdminSecondaryBadge, COLOR_DANGER_FG, COLOR_DANGER_BG);
                } else {
                    tintBadge(binding.tvAdminSecondaryBadge, COLOR_WARN_FG, COLOR_WARN_BG);
                }
            } else {
                binding.tvAdminSecondaryBadge.setText(isChat ? "Từ phòng chat" : "Từ chi tiết tin");
                tintBadge(binding.tvAdminSecondaryBadge, COLOR_INFO_FG, COLOR_INFO_BG);
            }
            binding.tvAdminTime.setText(report.getCreatedAtText());

            binding.tvAdminItemTitle.setText(report.getListingTitle());
            String reporterUid = report.getReporterUid() == null ? "" : report.getReporterUid();
            String reporterShort = reporterUid.length() > 6 ? reporterUid.substring(0, 6) : reporterUid;
            binding.tvAdminItemSubtitle.setText("Người đăng: " + report.getSellerName()
                    + " · Người báo cáo: #" + reporterShort);

            binding.tvAdminReasonBox.setVisibility(View.VISIBLE);
            binding.tvAdminReasonBox.setText("Lý do báo cáo: " + report.getReason());
            tintBadge(binding.tvAdminReasonBox, COLOR_REPORT_REASON_FG, COLOR_REPORT_REASON_BG);

            bindThumbnail(listing);

            View.OnClickListener openListing = listing != null ? v -> listener.onViewListing(listing) : null;
            binding.layoutAdminContent.setOnClickListener(openListing);
            binding.layoutAdminContent.setClickable(listing != null);
            binding.btnAdminViewListing.setText("Xem chi tiết tin ›");
            binding.btnAdminViewListing.setVisibility(listing != null ? View.VISIBLE : View.GONE);
            binding.btnAdminViewListing.setOnClickListener(openListing);

            boolean alreadyRemoved = listing != null
                    && MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(listing.getStatusTag());
            if (open) {
                styleSecondaryNeutral(binding.btnAdminSecondaryAction, "Bỏ qua");
                binding.btnAdminSecondaryAction.setVisibility(View.VISIBLE);
                binding.btnAdminSecondaryAction.setOnClickListener(v -> listener.onDismissReport(report));

                binding.btnAdminPrimaryAction.setVisibility(View.VISIBLE);
                binding.btnAdminPrimaryAction.setText(alreadyRemoved ? "Xác nhận đã gỡ" : "Gỡ bài vi phạm");
                binding.btnAdminPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_REMOVE_BTN_BG));
                binding.btnAdminPrimaryAction.setOnClickListener(v ->
                        listener.onRemoveListing(report.getListingId(), report.getListingTitle(), report));
            } else {
                binding.btnAdminSecondaryAction.setVisibility(View.GONE);
                if (alreadyRemoved && listing != null) {
                    binding.btnAdminPrimaryAction.setVisibility(View.VISIBLE);
                    binding.btnAdminPrimaryAction.setText("Khôi phục tin");
                    binding.btnAdminPrimaryAction.setBackgroundTintList(
                            ColorStateList.valueOf(ContextCompat.getColor(
                                    binding.getRoot().getContext(), R.color.loopi_primary)));
                    binding.btnAdminPrimaryAction.setOnClickListener(v -> listener.onRestoreListing(listing));
                } else {
                    binding.btnAdminPrimaryAction.setVisibility(View.GONE);
                }
            }
            syncActionBarVisibility();
        }

        private void bindListing(@NonNull PostItem post, @NonNull Listener listener) {
            boolean removed = MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(post.getStatusTag());
            boolean pendingReview = !removed && post.isPendingAdminReview();
            binding.tvAdminPrimaryBadge.setText(pendingReview ? "Chờ kiểm duyệt" : post.getStatusTag());
            if (removed) {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_DANGER_FG, COLOR_DANGER_BG);
            } else if (pendingReview) {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_WARN_FG, COLOR_WARN_BG);
            } else {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_SUCCESS_FG, COLOR_SUCCESS_BG);
            }

            if (pendingReview && post.getReportCount() > 0) {
                binding.tvAdminSecondaryBadge.setText(post.getReportCount() + " báo cáo");
                if (post.getReportCount() >= 3) {
                    tintBadge(binding.tvAdminSecondaryBadge, COLOR_DANGER_FG, COLOR_DANGER_BG);
                } else {
                    tintBadge(binding.tvAdminSecondaryBadge, COLOR_WARN_FG, COLOR_WARN_BG);
                }
            } else {
                binding.tvAdminSecondaryBadge.setText(pillarLabel(post.getPostType()));
                tintBadge(binding.tvAdminSecondaryBadge, COLOR_INFO_FG, COLOR_INFO_BG);
            }
            binding.tvAdminTime.setText(post.getTimeAgo());

            binding.tvAdminItemTitle.setText(post.getTitle());
            binding.tvAdminItemSubtitle.setText(PostAdapter.formatCardPrice(post)
                    + " · " + post.getContactName() + " · " + post.getLocation());

            if (pendingReview && !post.getModerationReason().isEmpty()) {
                binding.tvAdminReasonBox.setVisibility(View.VISIBLE);
                binding.tvAdminReasonBox.setText("Bộ lọc tự động: " + post.getModerationReason());
                tintBadge(binding.tvAdminReasonBox, COLOR_WARN_FG, COLOR_WARN_BG);
            } else {
                binding.tvAdminReasonBox.setVisibility(View.GONE);
            }
            bindThumbnail(post);

            View.OnClickListener openListing = v -> listener.onViewListing(post);
            binding.layoutAdminContent.setOnClickListener(openListing);
            binding.layoutAdminContent.setClickable(true);
            binding.btnAdminViewListing.setText("Xem chi tiết tin ›");
            binding.btnAdminViewListing.setVisibility(View.VISIBLE);
            binding.btnAdminViewListing.setOnClickListener(openListing);

            if (pendingReview) {
                styleSecondaryApprove(binding.btnAdminSecondaryAction, "Duyệt hiển thị");
                binding.btnAdminSecondaryAction.setVisibility(View.VISIBLE);
                binding.btnAdminSecondaryAction.setOnClickListener(v -> listener.onApprovePendingListing(post));
            } else {
                binding.btnAdminSecondaryAction.setVisibility(View.GONE);
            }

            binding.btnAdminPrimaryAction.setVisibility(View.VISIBLE);
            if (removed) {
                binding.btnAdminPrimaryAction.setText("Khôi phục tin");
                binding.btnAdminPrimaryAction.setBackgroundTintList(
                        ColorStateList.valueOf(ContextCompat.getColor(
                                binding.getRoot().getContext(), R.color.loopi_primary)));
                binding.btnAdminPrimaryAction.setOnClickListener(v -> listener.onRestoreListing(post));
            } else {
                binding.btnAdminPrimaryAction.setText(pendingReview ? "Gỡ vi phạm" : "Gỡ bài");
                binding.btnAdminPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_REMOVE_BTN_BG));
                binding.btnAdminPrimaryAction.setOnClickListener(v ->
                        listener.onRemoveListing(post.getId(), post.getTitle(), null));
            }
            syncActionBarVisibility();
        }

        private void bindGroup(@NonNull CommunityGroup group, @NonNull Listener listener) {
            boolean removed = group.isRemoved();
            binding.tvAdminPrimaryBadge.setText(removed ? "Đã khóa nhóm" : "Đang hoạt động");
            if (removed) {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_DANGER_FG, COLOR_DANGER_BG);
            } else {
                tintBadge(binding.tvAdminPrimaryBadge, COLOR_SUCCESS_FG, COLOR_SUCCESS_BG);
            }

            binding.tvAdminSecondaryBadge.setText(group.getTopicTag());
            tintBadge(binding.tvAdminSecondaryBadge, COLOR_INFO_FG, COLOR_INFO_BG);
            binding.tvAdminTime.setText(group.getMemberCount() + " thành viên");

            binding.tvAdminItemTitle.setText(group.getName());
            binding.tvAdminItemSubtitle.setText("Quản trị: " + group.getCreatorName()
                    + " · " + group.getLocationScope());

            binding.tvAdminReasonBox.setVisibility(View.VISIBLE);
            binding.tvAdminReasonBox.setText(group.getDescription());
            tintBadge(binding.tvAdminReasonBox, COLOR_GROUP_DESC_FG, COLOR_GROUP_DESC_BG);

            Glide.with(binding.ivAdminItemThumb).clear(binding.ivAdminItemThumb);
            binding.ivAdminItemThumb.setImageResource(R.drawable.cs_ic_groups);
            binding.ivAdminItemThumb.setBackgroundResource(R.color.loopi_background);

            View.OnClickListener openGroup = v -> listener.onViewGroup(group);
            binding.layoutAdminContent.setOnClickListener(openGroup);
            binding.layoutAdminContent.setClickable(true);
            binding.btnAdminViewListing.setText("Xem hội nhóm ›");
            binding.btnAdminViewListing.setVisibility(View.VISIBLE);
            binding.btnAdminViewListing.setOnClickListener(openGroup);
            binding.btnAdminSecondaryAction.setVisibility(View.GONE);

            binding.btnAdminPrimaryAction.setVisibility(View.VISIBLE);
            if (removed) {
                binding.btnAdminPrimaryAction.setText("Mở lại nhóm");
                binding.btnAdminPrimaryAction.setBackgroundTintList(
                        ColorStateList.valueOf(ContextCompat.getColor(
                                binding.getRoot().getContext(), R.color.loopi_primary)));
            } else {
                binding.btnAdminPrimaryAction.setText("Tạm khóa nhóm");
                binding.btnAdminPrimaryAction.setBackgroundTintList(ColorStateList.valueOf(COLOR_REMOVE_BTN_BG));
            }
            binding.btnAdminPrimaryAction.setOnClickListener(v -> listener.onToggleGroupStatus(group));
            syncActionBarVisibility();
        }

        private void syncActionBarVisibility() {
            boolean hasSecondary = binding.btnAdminSecondaryAction.getVisibility() == View.VISIBLE;
            boolean hasPrimary = binding.btnAdminPrimaryAction.getVisibility() == View.VISIBLE;
            boolean hasAnyAction = hasSecondary || hasPrimary;
            binding.dividerAdminActions.setVisibility(hasAnyAction ? View.VISIBLE : View.GONE);
            binding.layoutAdminActionBar.setVisibility(hasAnyAction ? View.VISIBLE : View.GONE);
        }

        private void styleSecondaryApprove(@NonNull TextView button, @NonNull String label) {
            button.setText(label);
            button.setBackgroundResource(R.drawable.bg_fb_admin_action_approve);
            button.setTextColor(COLOR_SUCCESS_FG);
        }

        private void styleSecondaryNeutral(@NonNull TextView button, @NonNull String label) {
            button.setText(label);
            button.setBackgroundResource(R.drawable.bg_fb_secondary_btn);
            button.setTextColor(ContextCompat.getColor(button.getContext(), R.color.fb_text_primary));
        }

        private void bindThumbnail(@Nullable PostItem post) {
            if (post == null) {
                Glide.with(binding.ivAdminItemThumb).clear(binding.ivAdminItemThumb);
                binding.ivAdminItemThumb.setImageResource(R.drawable.ic_account_moderation);
                binding.ivAdminItemThumb.setBackgroundResource(R.color.loopi_background);
                return;
            }
            binding.ivAdminItemThumb.setBackgroundResource(R.color.loopi_background);
            List<String> uris = post.getImageUris();
            if (uris != null && !uris.isEmpty()) {
                Glide.with(binding.ivAdminItemThumb)
                        .load(Uri.parse(uris.get(0)))
                        .placeholder(post.getImageResId())
                        .error(post.getImageResId())
                        .centerCrop()
                        .into(binding.ivAdminItemThumb);
            } else {
                Glide.with(binding.ivAdminItemThumb).clear(binding.ivAdminItemThumb);
                binding.ivAdminItemThumb.setImageResource(post.getImageResId());
            }
        }

        private static void tintBadge(@NonNull TextView tv, int fgColor, int bgColor) {
            tv.setTextColor(fgColor);
            tv.setBackgroundTintList(ColorStateList.valueOf(bgColor));
        }

        private static String pillarLabel(PostItem.PostType type) {
            if (type == PostItem.PostType.THAT_LAC) return "Thất lạc";
            if (type == PostItem.PostType.NHAT_DUOC) return "Của rơi";
            if (type == PostItem.PostType.NHA_TRO) return "Phòng trọ";
            if (type == PostItem.PostType.TANG_DO) return "Tặng 0đ";
            if (type == PostItem.PostType.TRAO_DOI) return "Trao đổi đồ";
            return "Đồ cũ";
        }
    }
}
