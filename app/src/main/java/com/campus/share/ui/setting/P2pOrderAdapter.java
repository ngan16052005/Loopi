package com.campus.share.ui.setting;

import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.campus.share.databinding.ItemP2pOrderBinding;
import com.campus.share.model.P2pOrderRecord;
import com.campus.share.ui.chat.ChatAdapter;
import com.campus.share.ui.common.AdapterUpdates;

import java.util.ArrayList;
import java.util.List;

/**
 * RecyclerView adapter displaying a signed-in user's P2P buying & selling orders
 * inside the Facebook-style "Đơn mua & đơn bán" bottom sheet.
 */
public class P2pOrderAdapter extends RecyclerView.Adapter<P2pOrderAdapter.ViewHolder> {

    private static final int COLOR_SELLER_BG = 0xFFE6F4EA;
    private static final int COLOR_BUYER_BG = 0xFFE7F3FF;
    private static final int COLOR_SELLER_TEXT = 0xFF137333;
    private static final int COLOR_BUYER_TEXT = 0xFF1877F2;

    public interface OnOrderClickListener {
        void onOrderClick(@NonNull P2pOrderRecord record);
    }

    private final List<P2pOrderRecord> items = new ArrayList<>();
    private final OnOrderClickListener listener;

    public P2pOrderAdapter(@NonNull List<P2pOrderRecord> initial,
                           @NonNull OnOrderClickListener listener) {
        this.items.addAll(initial);
        this.listener = listener;
    }

    public void updateItems(@NonNull List<P2pOrderRecord> updated) {
        AdapterUpdates.replace(this, items, updated,
                (before, after) -> before.orderId.equals(after.orderId),
                (before, after) -> before.role == after.role
                        && before.status == after.status
                        && before.deliveryMethod == after.deliveryMethod
                        && before.listingPhotoResId == after.listingPhotoResId
                        && before.cloudBacked == after.cloudBacked
                        && before.updatedAt == after.updatedAt
                        && before.listingTitle.equals(after.listingTitle)
                        && before.priceText.equals(after.priceText)
                        && before.peerName.equals(after.peerName)
                        && before.listingPhotoUrl.equals(after.listingPhotoUrl)
                        && before.roomId.equals(after.roomId)
                        && before.postId.equals(after.postId));
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemP2pOrderBinding binding = ItemP2pOrderBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        P2pOrderRecord record = items.get(position);
        ItemP2pOrderBinding b = holder.binding;

        boolean isSeller = record.role == P2pOrderRecord.Role.SELLER;
        b.tvOrderRoleBadge.setText(isSeller ? "Đơn bán" : "Đơn mua");
        b.tvOrderRoleBadge.setBackgroundTintList(ColorStateList.valueOf(
                isSeller ? COLOR_SELLER_BG : COLOR_BUYER_BG));
        b.tvOrderRoleBadge.setTextColor(isSeller ? COLOR_SELLER_TEXT : COLOR_BUYER_TEXT);

        b.tvOrderCode.setText("#" + record.orderId);
        ChatAdapter.applyStatusBadgeStyle(b.tvOrderStatusBadge, record.status);

        b.tvOrderListingTitle.setText(record.listingTitle.isEmpty() ? "Tin đăng Loopi" : record.listingTitle);
        b.tvOrderPrice.setText(record.priceText.isEmpty() ? "Thỏa thuận" : record.priceText);
        b.tvOrderMeta.setText(record.deliveryMethod.getLabel() + " · " + record.peerName);

        holder.images.clear(b.ivOrderThumb);
        if (!record.listingPhotoUrl.isEmpty()) {
            holder.images
                    .load(Uri.parse(record.listingPhotoUrl))
                    .placeholder(record.listingPhotoResId)
                    .error(record.listingPhotoResId)
                    .centerCrop()
                    .into(b.ivOrderThumb);
        } else {
            b.ivOrderThumb.setImageResource(record.listingPhotoResId);
        }

        holder.itemView.setOnClickListener(v -> listener.onOrderClick(record));
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        holder.images.clear(holder.binding.ivOrderThumb);
        holder.binding.ivOrderThumb.setImageDrawable(null);
        holder.itemView.setOnClickListener(null);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemP2pOrderBinding binding;
        final RequestManager images;

        ViewHolder(ItemP2pOrderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            this.images = Glide.with(binding.getRoot());
        }
    }
}
