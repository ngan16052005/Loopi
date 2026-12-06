package com.campus.share.ui.groups;

import android.content.Context;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.campus.share.R;
import com.campus.share.databinding.ItemFbGroupPinRowBinding;
import com.campus.share.databinding.LayoutGroupsForYouHeaderBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.utils.ListingText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders the top Facebook Groups "Nhóm của bạn" (pinned/joined preview rows + Xem tất cả)
 * and the "Đề xuất cho bạn" heading right above the group post stream.
 */
final class GroupsForYouHeaderAdapter extends RecyclerView.Adapter<GroupsForYouHeaderAdapter.HeaderHolder> {

    interface Listener {
        void onOpenGroup(@NonNull CommunityGroup group);
        void onTogglePin(@NonNull CommunityGroup group);
        void onSeeAllClicked(boolean hasJoinedGroups);
    }

    private final Listener listener;
    private final List<CommunityGroup> previewGroups = new ArrayList<>();
    private final Map<String, String> coverUrls = new HashMap<>();
    private final Map<String, Integer> postCounts = new HashMap<>();
    private boolean showingJoinedGroups;
    private boolean visible;

    GroupsForYouHeaderAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    void updateData(boolean visible,
                    boolean showingJoinedGroups,
                    @NonNull List<CommunityGroup> groups,
                    @NonNull Map<String, String> groupCoverUrls,
                    @NonNull Map<String, Integer> groupPostCounts) {
        boolean countChanged = this.visible != visible;
        this.visible = visible;
        this.showingJoinedGroups = showingJoinedGroups;
        this.previewGroups.clear();
        this.previewGroups.addAll(groups);
        this.coverUrls.clear();
        this.coverUrls.putAll(groupCoverUrls);
        this.postCounts.clear();
        this.postCounts.putAll(groupPostCounts);
        if (countChanged) {
            notifyDataSetChanged();
        } else if (visible) {
            notifyItemChanged(0);
        }
    }

    @Override
    public int getItemCount() {
        return visible ? 1 : 0;
    }

    @NonNull
    @Override
    public HeaderHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutGroupsForYouHeaderBinding binding = LayoutGroupsForYouHeaderBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new HeaderHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull HeaderHolder holder, int position) {
        Context ctx = holder.binding.getRoot().getContext();
        LayoutInflater inflater = LayoutInflater.from(ctx);

        if (previewGroups.isEmpty()) {
            holder.binding.layoutYourGroupsPreviewBlock.setVisibility(View.GONE);
        } else {
            holder.binding.layoutYourGroupsPreviewBlock.setVisibility(View.VISIBLE);
            holder.binding.tvForYouGroupsTitle.setText(
                    showingJoinedGroups ? "Nhóm của bạn" : "Hội nhóm nổi bật");
            holder.binding.btnSeeAllYourGroups.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                listener.onSeeAllClicked(showingJoinedGroups);
            });

            holder.binding.containerForYouGroupRows.removeAllViews();
            int colorPrimary = ContextCompat.getColor(ctx, R.color.loopi_primary);
            int colorSecondary = ContextCompat.getColor(ctx, R.color.fb_text_secondary);

            int limit = Math.min(3, previewGroups.size());
            for (int i = 0; i < limit; i++) {
                final CommunityGroup g = previewGroups.get(i);
                ItemFbGroupPinRowBinding row = ItemFbGroupPinRowBinding.inflate(
                        inflater, holder.binding.containerForYouGroupRows, false);

                row.tvPinGroupName.setText(g.getName());
                Integer postCountObj = postCounts.get(g.getId());
                int postCount = postCountObj == null ? 0 : postCountObj;
                if (postCount > 0) {
                    row.tvPinGroupSub.setText(postCount + " bài viết mới");
                    row.viewPinGroupBlueDot.setVisibility(View.VISIBLE);
                } else {
                    row.tvPinGroupSub.setText(g.formatPrivacyAndMembers());
                    row.viewPinGroupBlueDot.setVisibility(View.GONE);
                }

                int[] palette = CommunityGroupAdapter.resolveEmblemPalette(g);
                row.cardPinGroupCover.setCardBackgroundColor(palette[0]);
                row.tvPinGroupInitials.setTextColor(palette[1]);
                String initials = ListingText.initials(g.getName());
                row.tvPinGroupInitials.setText(initials.isEmpty() ? "NH" : initials);

                String coverUrl = coverUrls.get(g.getId());
                if (coverUrl != null && !coverUrl.isEmpty()) {
                    row.ivPinGroupCover.setVisibility(View.VISIBLE);
                    Object model = (coverUrl.startsWith("http://") || coverUrl.startsWith("https://"))
                            ? coverUrl : Uri.parse(coverUrl);
                    Glide.with(row.ivPinGroupCover)
                            .load(model)
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                            .centerCrop()
                            .into(row.ivPinGroupCover);
                } else {
                    row.ivPinGroupCover.setVisibility(View.GONE);
                }

                if (showingJoinedGroups) {
                    boolean pinned = GroupMemberPreferences.isPinned(ctx, g.getId());
                    row.btnPinGroup.setVisibility(View.VISIBLE);
                    row.btnPinGroup.setImageResource(
                            pinned ? R.drawable.cs_ic_pin_filled : R.drawable.cs_ic_pin);
                    ImageViewCompat.setImageTintList(row.btnPinGroup,
                            ColorStateList.valueOf(pinned ? colorPrimary : colorSecondary));
                    row.btnPinGroup.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        listener.onTogglePin(g);
                    });
                } else {
                    row.btnPinGroup.setVisibility(View.GONE);
                }

                row.getRoot().setOnClickListener(v -> listener.onOpenGroup(g));
                holder.binding.containerForYouGroupRows.addView(row.getRoot());
            }
        }
    }

    static final class HeaderHolder extends RecyclerView.ViewHolder {
        final LayoutGroupsForYouHeaderBinding binding;

        HeaderHolder(@NonNull LayoutGroupsForYouHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
