package com.campus.share.ui.groups;

import android.content.Context;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.campus.share.R;
import com.campus.share.databinding.ItemGroupCardBinding;
import com.campus.share.databinding.ItemGroupJoinedCardBinding;
import com.campus.share.model.CommunityGroup;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.utils.ListingText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class CommunityGroupAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {
        void onOpenGroup(@NonNull CommunityGroup group);
        void onToggleJoin(@NonNull CommunityGroup group, int position);
        default void onTogglePin(@NonNull CommunityGroup group) {}
    }

    private static final int VIEW_TYPE_COVER_CARD = 0;
    private static final int VIEW_TYPE_JOINED_COMPACT = 1;

    private static final Object PAYLOAD_REBIND = new Object();

    private static final int[][] EMBLEM_PALETTES = new int[][]{
            {0xFFE7F3FF, 0xFF1877F2}, // Social Blue
            {0xFFE6F4EA, 0xFF137333}, // Community Green
            {0xFFFFF3E0, 0xFFC2410C}, // Warm Amber
            {0xFFEEF2FF, 0xFF4338CA}, // Study Indigo
            {0xFFFCE7F3, 0xFFBE185D}, // Lifestyle Rose
            {0xFFE0F2FE, 0xFF0369A1}  // Sky Cyan
    };

    private final List<CommunityGroup> items = new ArrayList<>();
    private final Map<String, String> groupCoverUrls = new HashMap<>();
    private final Map<String, Integer> groupPostCounts = new HashMap<>();
    private final Listener listener;
    private String currentUid = "";
    private boolean compactMode;

    public CommunityGroupAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setCurrentUid(@Nullable String uid) {
        String nextUid = uid == null ? "" : uid.trim();
        if (nextUid.equals(this.currentUid)) return;
        this.currentUid = nextUid;
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size(), PAYLOAD_REBIND);
        }
    }

    public void setCompactMode(boolean compactMode) {
        if (this.compactMode == compactMode) return;
        this.compactMode = compactMode;
        notifyDataSetChanged();
    }

    @NonNull
    public Map<String, String> getGroupCoverUrls() {
        return Collections.unmodifiableMap(groupCoverUrls);
    }

    @NonNull
    public Map<String, Integer> getGroupPostCounts() {
        return Collections.unmodifiableMap(groupPostCounts);
    }

    public void notifyPinStateChanged() {
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size(), PAYLOAD_REBIND);
        }
    }

    public void submitList(@NonNull List<CommunityGroup> groups) {
        AdapterUpdates.replace(this, items, groups,
                (before, after) -> before.getId().equals(after.getId()),
                (before, after) -> false);
    }

    boolean updateGroupItem(@NonNull CommunityGroup updated) {
        String targetId = updated.getId();
        for (int i = 0; i < items.size(); i++) {
            if (targetId.equals(items.get(i).getId())) {
                items.set(i, updated);
                notifyItemChanged(i, PAYLOAD_REBIND);
                return true;
            }
        }
        return false;
    }

    public void updateGroupCoversFromPosts(@NonNull List<PostItem> posts) {
        Map<String, String> nextCovers = new HashMap<>();
        Map<String, Integer> nextCounts = new HashMap<>();
        for (PostItem p : posts) {
            if (p != null && p.hasGroup() && p.isGroupApprovedForPublicFeed()) {
                String gId = p.getGroupId();
                Integer prevCount = nextCounts.get(gId);
                nextCounts.put(gId, (prevCount == null ? 0 : prevCount) + 1);
                if (!nextCovers.containsKey(gId)) {
                    List<String> uris = p.getImageUris();
                    if (uris != null && !uris.isEmpty()) {
                        String first = uris.get(0);
                        if (first != null && !first.trim().isEmpty()) {
                            nextCovers.put(gId, first.trim());
                        }
                    }
                }
            }
        }
        if (nextCovers.equals(groupCoverUrls) && nextCounts.equals(groupPostCounts)) return;
        Map<String, String> previousCovers = new HashMap<>(groupCoverUrls);
        Map<String, Integer> previousCounts = new HashMap<>(groupPostCounts);
        groupCoverUrls.clear();
        groupCoverUrls.putAll(nextCovers);
        groupPostCounts.clear();
        groupPostCounts.putAll(nextCounts);
        for (int i = 0; i < items.size(); i++) {
            String groupId = items.get(i).getId();
            if (!Objects.equals(previousCovers.get(groupId), groupCoverUrls.get(groupId))
                    || !Objects.equals(previousCounts.get(groupId), groupPostCounts.get(groupId))) {
                notifyItemChanged(i, PAYLOAD_REBIND);
            }
        }
    }

    @Override
    public int getItemViewType(int position) {
        return compactMode ? VIEW_TYPE_JOINED_COMPACT : VIEW_TYPE_COVER_CARD;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_JOINED_COMPACT) {
            ItemGroupJoinedCardBinding binding = ItemGroupJoinedCardBinding.inflate(inflater, parent, false);
            return new JoinedCompactHolder(binding);
        }
        ItemGroupCardBinding binding = ItemGroupCardBinding.inflate(inflater, parent, false);
        return new CoverGroupHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder rawHolder, int position) {
        CommunityGroup g = items.get(position);
        if (rawHolder instanceof JoinedCompactHolder) {
            bindJoinedCompactCard((JoinedCompactHolder) rawHolder, g);
        } else if (rawHolder instanceof CoverGroupHolder) {
            bindCoverCard((CoverGroupHolder) rawHolder, g, position);
        }
    }

    private void bindCoverCard(@NonNull CoverGroupHolder holder, @NonNull CommunityGroup g, int position) {
        holder.binding.tvGroupCardName.setText(g.getName());
        holder.binding.ivGroupPrivacyIcon.setImageResource(g.isRequireMemberApproval()
                ? R.drawable.cs_ic_fb_lock_filled
                : R.drawable.cs_ic_fb_globe_filled);
        holder.binding.tvGroupCardMeta.setText(g.formatGridPrivacyAndMembers());

        String topic = g.getTopicTag().trim();
        if (topic.isEmpty()) {
            holder.binding.tvGroupCoverTopic.setVisibility(View.GONE);
        } else {
            holder.binding.tvGroupCoverTopic.setVisibility(View.VISIBLE);
            holder.binding.tvGroupCoverTopic.setText(topic);
        }

        holder.binding.tvGroupCardDesc.setVisibility(View.GONE);

        int[] palette = resolveEmblemPalette(g);
        holder.binding.frameGroupCover.setBackgroundColor(palette[0]);
        holder.binding.tvGroupCoverInitials.setTextColor(palette[1]);
        String initials = ListingText.initials(g.getName());
        holder.binding.tvGroupCoverInitials.setText(initials.isEmpty() ? "NH" : initials);

        String coverUrl = groupCoverUrls.get(g.getId());
        if (coverUrl != null && !coverUrl.isEmpty()) {
            holder.binding.ivGroupCardCover.setVisibility(View.VISIBLE);
            holder.binding.viewGroupCoverScrim.setVisibility(View.VISIBLE);
            if (!coverUrl.equals(holder.boundCoverUrl)) {
                holder.boundCoverUrl = coverUrl;
                Object model = (coverUrl.startsWith("http://") || coverUrl.startsWith("https://"))
                        ? coverUrl : Uri.parse(coverUrl);
                Glide.with(holder.binding.ivGroupCardCover)
                        .load(model)
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .centerCrop()
                        .into(holder.binding.ivGroupCardCover);
            }
        } else {
            if (holder.boundCoverUrl != null) {
                Glide.with(holder.binding.ivGroupCardCover).clear(holder.binding.ivGroupCardCover);
                holder.boundCoverUrl = null;
            }
            holder.binding.ivGroupCardCover.setVisibility(View.GONE);
            holder.binding.viewGroupCoverScrim.setVisibility(View.GONE);
        }

        boolean isOwner = g.isOwnedBy(currentUid);
        boolean joined = g.isJoinedByMe();
        boolean pending = g.isPendingJoinByMe();

        if (isOwner) {
            holder.binding.tvGroupCardBadge.setVisibility(View.VISIBLE);
            holder.binding.tvGroupCardBadge.setText("QTV");
            holder.binding.tvGroupCardBadge.setBackgroundResource(R.drawable.bg_fb_social_badge_blue);
            holder.binding.tvGroupCardBadge.setTextColor(holder.colorActionText);
        } else if (g.isRequireMemberApproval()) {
            holder.binding.tvGroupCardBadge.setVisibility(View.VISIBLE);
            holder.binding.tvGroupCardBadge.setText("Cần duyệt");
            holder.binding.tvGroupCardBadge.setBackgroundResource(R.drawable.bg_fb_group_meta_pill);
            holder.binding.tvGroupCardBadge.setTextColor(holder.colorTextPrimary);
        } else {
            holder.binding.tvGroupCardBadge.setVisibility(View.GONE);
        }

        if (isOwner) {
            holder.binding.btnGroupCardJoin.setText("Quản lý");
            holder.binding.btnGroupCardJoin.setBackgroundResource(R.drawable.bg_fb_social_tint_btn_10);
            holder.binding.btnGroupCardJoin.setTextColor(holder.colorPrimary);
            holder.binding.btnGroupCardJoin.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                listener.onOpenGroup(g);
            });
        } else {
            if (pending) {
                holder.binding.btnGroupCardJoin.setText("Chờ duyệt");
                holder.binding.btnGroupCardJoin.setBackgroundResource(R.drawable.bg_fb_group_join_joined);
                holder.binding.btnGroupCardJoin.setTextColor(holder.colorTextSecondary);
            } else if (joined) {
                holder.binding.btnGroupCardJoin.setText("Đã tham gia");
                holder.binding.btnGroupCardJoin.setBackgroundResource(R.drawable.bg_fb_group_join_joined);
                holder.binding.btnGroupCardJoin.setTextColor(holder.colorTextPrimary);
            } else {
                holder.binding.btnGroupCardJoin.setText(
                        g.isRequireMemberApproval() ? "Xin tham gia" : "Tham gia");
                holder.binding.btnGroupCardJoin.setBackgroundResource(R.drawable.bg_fb_social_tint_btn_10);
                holder.binding.btnGroupCardJoin.setTextColor(holder.colorPrimary);
            }
            holder.binding.btnGroupCardJoin.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                int pos = holder.getBindingAdapterPosition();
                listener.onToggleJoin(g, pos != RecyclerView.NO_POSITION ? pos : position);
            });
        }

        holder.itemView.setOnClickListener(v -> listener.onOpenGroup(g));
    }

    private void bindJoinedCompactCard(@NonNull JoinedCompactHolder holder, @NonNull CommunityGroup g) {
        Context ctx = holder.binding.getRoot().getContext();
        boolean isOwner = g.isOwnedBy(currentUid);
        holder.binding.tvJoinedGroupName.setText(g.getName());

        Integer postCountObj = groupPostCounts.get(g.getId());
        int postCount = postCountObj == null ? 0 : postCountObj;
        if (postCount > 0) {
            holder.binding.tvJoinedGroupMeta.setText(postCount + " bài viết mới");
            holder.binding.viewJoinedGroupBlueDot.setVisibility(View.VISIBLE);
        } else {
            String role = isOwner ? "Quản trị viên" : "Thành viên";
            holder.binding.tvJoinedGroupMeta.setText(role + " · " + g.formatMemberCountCompact());
            holder.binding.viewJoinedGroupBlueDot.setVisibility(View.GONE);
        }

        int[] palette = resolveEmblemPalette(g);
        holder.binding.cardJoinedGroupCover.setCardBackgroundColor(palette[0]);
        holder.binding.tvJoinedGroupInitials.setTextColor(palette[1]);
        String initials = ListingText.initials(g.getName());
        holder.binding.tvJoinedGroupInitials.setText(initials.isEmpty() ? "NH" : initials);

        String coverUrl = groupCoverUrls.get(g.getId());
        if (coverUrl != null && !coverUrl.isEmpty()) {
            holder.binding.ivJoinedGroupCover.setVisibility(View.VISIBLE);
            if (!coverUrl.equals(holder.boundCoverUrl)) {
                holder.boundCoverUrl = coverUrl;
                Object model = (coverUrl.startsWith("http://") || coverUrl.startsWith("https://"))
                        ? coverUrl : Uri.parse(coverUrl);
                Glide.with(holder.binding.ivJoinedGroupCover)
                        .load(model)
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .centerCrop()
                        .into(holder.binding.ivJoinedGroupCover);
            }
        } else {
            if (holder.boundCoverUrl != null) {
                Glide.with(holder.binding.ivJoinedGroupCover).clear(holder.binding.ivJoinedGroupCover);
                holder.boundCoverUrl = null;
            }
            holder.binding.ivJoinedGroupCover.setVisibility(View.GONE);
        }

        boolean pinned = GroupMemberPreferences.isPinned(ctx, g.getId());
        holder.binding.btnJoinedGroupAction.setImageResource(
                pinned ? R.drawable.cs_ic_pin_filled : R.drawable.cs_ic_pin);
        ImageViewCompat.setImageTintList(holder.binding.btnJoinedGroupAction,
                ColorStateList.valueOf(pinned ? holder.colorPrimary : holder.colorTextSecondary));
        holder.binding.btnJoinedGroupAction.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            listener.onTogglePin(g);
        });

        holder.itemView.setOnClickListener(v -> listener.onOpenGroup(g));
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewRecycled(holder);
        if (holder instanceof CoverGroupHolder) {
            ((CoverGroupHolder) holder).boundCoverUrl = null;
        } else if (holder instanceof JoinedCompactHolder) {
            ((JoinedCompactHolder) holder).boundCoverUrl = null;
        }
    }

    @NonNull
    static int[] resolveEmblemPalette(@NonNull CommunityGroup group) {
        String key = ListingText.normalize(group.getTopicTag() + " " + group.getName());
        if (key.contains("phong tro") || key.contains("nha tro") || key.contains("o ghep")) {
            return EMBLEM_PALETTES[2];
        }
        if (key.contains("tang") || key.contains("0d") || key.contains("doi do") || key.contains("tu thien")) {
            return EMBLEM_PALETTES[1];
        }
        if (key.contains("sach") || key.contains("hoc tap") || key.contains("giao trinh") || key.contains("sinh vien")) {
            return EMBLEM_PALETTES[3];
        }
        if (key.contains("thoi trang") || key.contains("my pham") || key.contains("doi song")) {
            return EMBLEM_PALETTES[4];
        }
        if (key.contains("that lac") || key.contains("tim do") || key.contains("nhat duoc")) {
            return EMBLEM_PALETTES[5];
        }
        if (key.contains("cong nghe") || key.contains("dien tu") || key.contains("laptop") || key.contains("dien thoai")) {
            return EMBLEM_PALETTES[0];
        }
        String seed = group.getId() + "|" + group.getName();
        int idx = Math.floorMod(seed.hashCode(), EMBLEM_PALETTES.length);
        return EMBLEM_PALETTES[idx];
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class CoverGroupHolder extends RecyclerView.ViewHolder {
        final ItemGroupCardBinding binding;
        final int colorPrimary;
        final int colorActionText;
        final int colorTextSecondary;
        final int colorTextPrimary;
        String boundCoverUrl;

        CoverGroupHolder(@NonNull ItemGroupCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            Context ctx = binding.getRoot().getContext();
            this.colorPrimary = ContextCompat.getColor(ctx, R.color.loopi_primary);
            this.colorActionText = ContextCompat.getColor(ctx, R.color.loopi_action_text);
            this.colorTextSecondary = ContextCompat.getColor(ctx, R.color.fb_text_secondary);
            this.colorTextPrimary = ContextCompat.getColor(ctx, R.color.fb_text_primary);
        }
    }

    static final class JoinedCompactHolder extends RecyclerView.ViewHolder {
        final ItemGroupJoinedCardBinding binding;
        final int colorPrimary;
        final int colorTextSecondary;
        String boundCoverUrl;

        JoinedCompactHolder(@NonNull ItemGroupJoinedCardBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            Context ctx = binding.getRoot().getContext();
            this.colorPrimary = ContextCompat.getColor(ctx, R.color.loopi_primary);
            this.colorTextSecondary = ContextCompat.getColor(ctx, R.color.fb_text_secondary);
        }
    }
}
