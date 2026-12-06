package com.campus.share.ui.setting;

import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.campus.share.databinding.ItemAccountPostBinding;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ConversationAdapter;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.utils.ListingText;

import java.util.ArrayList;
import java.util.List;

/** Compact owned-listing rows used by the account's management sheet. */
public class AccountPostAdapter extends RecyclerView.Adapter<AccountPostAdapter.ViewHolder> {

    private static final int COLOR_STATUS_CLOSED_TEXT = 0xFF57677D;
    private static final int COLOR_STATUS_ACTIVE_TEXT = 0xFF1B6B3A;
    private static final int COLOR_STATUS_CLOSED_BG = 0xFFEDF1F6;
    private static final int COLOR_STATUS_ACTIVE_BG = 0xFFE6F4EA;

    public interface OnPostClickListener {
        void onPostClick(PostItem item);
    }

    private final List<PostItem> items = new ArrayList<>();
    private final OnPostClickListener listener;

    public AccountPostAdapter(List<PostItem> initial, OnPostClickListener listener) {
        if (initial != null) items.addAll(initial);
        this.listener = listener;
    }

    public void updateList(List<PostItem> updated) {
        AdapterUpdates.replace(this, items, updated,
                (before, after) -> before.getId().equals(after.getId()),
                (before, after) -> false);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemAccountPostBinding binding = ItemAccountPostBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        PostItem post = items.get(position);
        String displayPrice = PostAdapter.formatCardPrice(post);
        holder.binding.tvPostTitle.setText(post.getTitle());
        holder.binding.tvAccountPostPrice.setText(displayPrice);
        ConversationAdapter.bindPillarBadge(holder.binding.tvAccountPostPillarTag, post.getPostType());

        String status = post.getStatusTag() == null ? "" : post.getStatusTag().trim();
        if ("Cần tìm đồ thất lạc".equals(status)) status = "Đang tìm";
        else if ("Nhặt được của rơi".equals(status)) status = "Tìm chủ nhân";
        holder.binding.tvAccountPostStatus.setText(status);
        holder.binding.tvAccountPostStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        String normalized = ListingText.normalize(status);
        boolean closed = normalized.contains("da ") || normalized.contains("dong");
        holder.binding.tvAccountPostStatus.setTextColor(
                closed ? COLOR_STATUS_CLOSED_TEXT : COLOR_STATUS_ACTIVE_TEXT);
        holder.binding.tvAccountPostStatus.setBackgroundTintList(ColorStateList.valueOf(
                closed ? COLOR_STATUS_CLOSED_BG : COLOR_STATUS_ACTIVE_BG));
        holder.binding.tvAccountPostViews.setText(post.getViewCount() + " lượt xem");

        holder.images.clear(holder.binding.ivAccountPostThumb);
        if (post.getImageUris().isEmpty()) {
            holder.binding.ivAccountPostThumb.setImageResource(post.getImageResId());
        } else {
            holder.images
                    .load(Uri.parse(post.getImageUris().get(0)))
                    .placeholder(post.getImageResId())
                    .error(post.getImageResId())
                    .centerCrop()
                    .into(holder.binding.ivAccountPostThumb);
        }
        holder.itemView.setContentDescription(post.getTitle() + ". " + displayPrice
                + (status.isEmpty() ? "" : ". " + status));
        holder.itemView.setOnClickListener(view -> listener.onPostClick(post));
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        holder.images.clear(holder.binding.ivAccountPostThumb);
        holder.binding.ivAccountPostThumb.setImageDrawable(null);
        holder.itemView.setOnClickListener(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemAccountPostBinding binding;
        private final RequestManager images;

        ViewHolder(ItemAccountPostBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            images = Glide.with(binding.getRoot());
        }
    }
}
