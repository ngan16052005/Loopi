package com.campus.share.ui.chat;

import android.content.res.ColorStateList;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.campus.share.databinding.ItemChatMessageBinding;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.MarketplaceOrderEvent.OrderState;
import com.campus.share.model.MarketplaceOrderEvent.Status;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.utils.MarketplaceOrderCodec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.ViewHolder> {

    private static final int COLOR_STATUS_PENDING_BG = 0xFFFFF4E5;
    private static final int COLOR_STATUS_PENDING_FG = 0xFFB45309;
    private static final int COLOR_STATUS_ACCEPTED_BG = 0xFFE6F4EA;
    private static final int COLOR_STATUS_ACCEPTED_FG = 0xFF137333;
    private static final int COLOR_STATUS_COMPLETED_BG = 0xFFE7F3FF;
    private static final int COLOR_STATUS_COMPLETED_FG = 0xFF1877F2;
    private static final int COLOR_STATUS_DECLINED_BG = 0xFFFDECEC;
    private static final int COLOR_STATUS_DECLINED_FG = 0xFFC5221F;
    private static final int COLOR_STATUS_CANCELLED_BG = 0xFFF0F2F5;
    private static final int COLOR_STATUS_CANCELLED_FG = 0xFF65676B;

    public interface OnOrderActionListener {
        void onAcceptOrder(@NonNull OrderState state);
        void onDeclineOrder(@NonNull OrderState state);
        void onCompleteOrder(@NonNull OrderState state);
        void onCancelOrder(@NonNull OrderState state);
        void onRatePeer(@NonNull OrderState state);
        void onNewOffer();
    }

    private final List<ChatMessage> messages = new ArrayList<>();
    private Map<String, OrderState> orderStates = new HashMap<>();
    private boolean viewerIsSeller;
    private boolean actionsEnabled = true;
    @Nullable private OnOrderActionListener orderActionListener;

    public ChatAdapter(List<ChatMessage> initial) {
        if (initial != null) {
            messages.addAll(initial);
            orderStates = MarketplaceOrderCodec.reduceOrders(messages);
        }
    }

    public void setOrderContext(boolean viewerIsSeller,
                                boolean actionsEnabled,
                                @Nullable OnOrderActionListener listener) {
        boolean changed = this.viewerIsSeller != viewerIsSeller
                || this.actionsEnabled != actionsEnabled
                || this.orderActionListener != listener;
        this.viewerIsSeller = viewerIsSeller;
        this.actionsEnabled = actionsEnabled;
        this.orderActionListener = listener;
        if (changed && !orderStates.isEmpty()) {
            notifyDataSetChanged();
        }
    }

    public void updateMessages(List<ChatMessage> updated) {
        boolean hadOrders = !orderStates.isEmpty();
        Map<String, OrderState> nextStates = MarketplaceOrderCodec.reduceOrders(updated);
        if (hadOrders || !nextStates.isEmpty()) {
            messages.clear();
            if (updated != null) {
                messages.addAll(updated);
            }
            orderStates = nextStates;
            notifyDataSetChanged();
            return;
        }
        orderStates = nextStates;
        AdapterUpdates.replace(this, messages, updated,
                (before, after) -> before == after || (!before.getMessageId().isEmpty()
                        && before.getMessageId().equals(after.getMessageId())
                        && before.getRoomId().equals(after.getRoomId())),
                (before, after) -> before.isSentByMe() == after.isSentByMe()
                        && before.getMessage().equals(after.getMessage())
                        && before.getTime().equals(after.getTime()));
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemChatMessageBinding binding = ItemChatMessageBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ChatMessage msg = messages.get(position);
        MarketplaceOrderEvent orderEvent = MarketplaceOrderCodec.parse(msg.getMessage());
        if (orderEvent != null) {
            holder.binding.layoutIncomingBubble.setVisibility(View.GONE);
            holder.binding.layoutOutgoingBubble.setVisibility(View.GONE);
            holder.binding.cardOrderMessage.setVisibility(View.VISIBLE);
            bindOrderCard(holder.binding, msg, orderEvent, position);
            return;
        }

        holder.binding.cardOrderMessage.setVisibility(View.GONE);
        if (msg.isSentByMe()) {
            holder.binding.layoutIncomingBubble.setVisibility(View.GONE);
            holder.binding.layoutOutgoingBubble.setVisibility(View.VISIBLE);
            holder.binding.tvOutgoingText.setText(msg.getMessage());
            holder.binding.tvOutgoingTime.setText(msg.getTime());
        } else {
            holder.binding.layoutOutgoingBubble.setVisibility(View.GONE);
            holder.binding.layoutIncomingBubble.setVisibility(View.VISIBLE);
            holder.binding.tvIncomingSender.setVisibility(View.GONE);
            holder.binding.tvIncomingText.setText(msg.getMessage());
            holder.binding.tvIncomingTime.setText(msg.getTime());
        }
    }

    private void bindOrderCard(@NonNull ItemChatMessageBinding b,
                               @NonNull ChatMessage msg,
                               @NonNull MarketplaceOrderEvent event,
                               int position) {
        OrderState state = orderStates.get(event.orderId);
        Status displayStatus = state != null ? state.status : statusForEvent(event.action);
        String displayPrice = !event.priceText.isEmpty()
                ? event.priceText
                : (state != null ? state.priceText : "");
        MarketplaceOrderEvent.DeliveryMethod displayDelivery = state != null
                ? state.deliveryMethod : event.deliveryMethod;
        String displayAddress = !event.address.isEmpty()
                ? event.address
                : (state != null ? state.address : "");
        String displayNote = event.note;

        applyStatusBadgeStyle(b.tvOrderCardStatusBadge, displayStatus);
        b.tvOrderCardId.setText("Mã #" + event.orderId);
        b.tvOrderCardTime.setText(msg.getTime());
        b.tvOrderCardTitle.setText(titleForEvent(event.action, msg.isSentByMe(), viewerIsSeller));

        if (displayPrice.isEmpty()) {
            b.tvOrderCardPrice.setVisibility(View.GONE);
        } else {
            b.tvOrderCardPrice.setVisibility(View.VISIBLE);
            b.tvOrderCardPrice.setText(displayPrice);
        }

        if (event.action == MarketplaceOrderEvent.Action.PROPOSE
                || event.action == MarketplaceOrderEvent.Action.ACCEPT) {
            b.tvOrderCardDelivery.setVisibility(View.VISIBLE);
            b.tvOrderCardDelivery.setText("Hình thức: " + displayDelivery.getLabel());
        } else {
            b.tvOrderCardDelivery.setVisibility(View.GONE);
        }

        if (!displayAddress.isEmpty() && (event.action == MarketplaceOrderEvent.Action.PROPOSE
                || event.action == MarketplaceOrderEvent.Action.ACCEPT)) {
            b.tvOrderCardAddress.setVisibility(View.VISIBLE);
            b.tvOrderCardAddress.setText("Khu vực: " + displayAddress);
        } else {
            b.tvOrderCardAddress.setVisibility(View.GONE);
        }

        if (!displayNote.isEmpty()) {
            b.tvOrderCardNote.setVisibility(View.VISIBLE);
            b.tvOrderCardNote.setText("Ghi chú: " + displayNote);
        } else {
            b.tvOrderCardNote.setVisibility(View.GONE);
        }

        boolean isLatestForOrder = state != null && state.latestMessageIndex == position;
        if (!isLatestForOrder || !actionsEnabled || orderActionListener == null) {
            b.layoutOrderCardActions.setVisibility(View.GONE);
            return;
        }

        b.btnOrderPrimaryAction.setVisibility(View.GONE);
        b.btnOrderSecondaryAction.setVisibility(View.GONE);
        b.btnOrderPrimaryAction.setOnClickListener(null);
        b.btnOrderSecondaryAction.setOnClickListener(null);

        boolean showActions = false;
        switch (state.status) {
            case PENDING:
                if (viewerIsSeller) {
                    b.btnOrderSecondaryAction.setText("Từ chối");
                    b.btnOrderSecondaryAction.setVisibility(View.VISIBLE);
                    b.btnOrderSecondaryAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onDeclineOrder(state);
                    });
                    b.btnOrderPrimaryAction.setText("Xác nhận chốt đơn");
                    b.btnOrderPrimaryAction.setVisibility(View.VISIBLE);
                    b.btnOrderPrimaryAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onAcceptOrder(state);
                    });
                    showActions = true;
                } else {
                    b.btnOrderSecondaryAction.setText("Hủy đề nghị");
                    b.btnOrderSecondaryAction.setVisibility(View.VISIBLE);
                    b.btnOrderSecondaryAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onCancelOrder(state);
                    });
                    showActions = true;
                }
                break;

            case ACCEPTED:
                b.btnOrderSecondaryAction.setText("Hủy đơn");
                b.btnOrderSecondaryAction.setVisibility(View.VISIBLE);
                b.btnOrderSecondaryAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    orderActionListener.onCancelOrder(state);
                });
                b.btnOrderPrimaryAction.setText("Hoàn tất giao dịch");
                b.btnOrderPrimaryAction.setVisibility(View.VISIBLE);
                b.btnOrderPrimaryAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    orderActionListener.onCompleteOrder(state);
                });
                showActions = true;
                break;

            case COMPLETED:
                b.btnOrderPrimaryAction.setText("Đánh giá uy tín");
                b.btnOrderPrimaryAction.setVisibility(View.VISIBLE);
                b.btnOrderPrimaryAction.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    orderActionListener.onRatePeer(state);
                });
                showActions = true;
                break;

            case DECLINED:
            case CANCELLED:
                if (!viewerIsSeller) {
                    b.btnOrderPrimaryAction.setText("Gửi đề nghị mới");
                    b.btnOrderPrimaryAction.setVisibility(View.VISIBLE);
                    b.btnOrderPrimaryAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onNewOffer();
                    });
                    showActions = true;
                }
                break;
        }

        boolean showBoth = b.btnOrderPrimaryAction.getVisibility() == View.VISIBLE
                && b.btnOrderSecondaryAction.getVisibility() == View.VISIBLE;
        b.spaceOrderCardGap.setVisibility(showBoth ? View.VISIBLE : View.GONE);
        b.layoutOrderCardActions.setVisibility(showActions ? View.VISIBLE : View.GONE);
    }

    public static void applyStatusBadgeStyle(@NonNull TextView badge, @NonNull Status status) {
        badge.setText(status.getLabel());
        int bgColor;
        int textColor;
        switch (status) {
            case PENDING:
                bgColor = COLOR_STATUS_PENDING_BG;
                textColor = COLOR_STATUS_PENDING_FG;
                break;
            case ACCEPTED:
                bgColor = COLOR_STATUS_ACCEPTED_BG;
                textColor = COLOR_STATUS_ACCEPTED_FG;
                break;
            case COMPLETED:
                bgColor = COLOR_STATUS_COMPLETED_BG;
                textColor = COLOR_STATUS_COMPLETED_FG;
                break;
            case DECLINED:
                bgColor = COLOR_STATUS_DECLINED_BG;
                textColor = COLOR_STATUS_DECLINED_FG;
                break;
            case CANCELLED:
            default:
                bgColor = COLOR_STATUS_CANCELLED_BG;
                textColor = COLOR_STATUS_CANCELLED_FG;
                break;
        }
        badge.setBackgroundTintList(ColorStateList.valueOf(bgColor));
        badge.setTextColor(textColor);
    }

    private static Status statusForEvent(@NonNull MarketplaceOrderEvent.Action action) {
        switch (action) {
            case ACCEPT: return Status.ACCEPTED;
            case DECLINE: return Status.DECLINED;
            case COMPLETE: return Status.COMPLETED;
            case CANCEL: return Status.CANCELLED;
            case PROPOSE:
            default: return Status.PENDING;
        }
    }

    private static String titleForEvent(@NonNull MarketplaceOrderEvent.Action action,
                                        boolean sentByMe,
                                        boolean viewerIsSeller) {
        switch (action) {
            case PROPOSE:
                return viewerIsSeller ? "Đề nghị đặt mua mới" : "Bạn đã gửi đề nghị đặt mua";
            case ACCEPT:
                return viewerIsSeller ? "Bạn đã xác nhận chốt đơn" : "Người bán đã xác nhận chốt đơn";
            case DECLINE:
                return viewerIsSeller ? "Bạn đã từ chối đề nghị" : "Đề nghị đặt mua bị từ chối";
            case COMPLETE:
                return "Giao dịch đã hoàn tất";
            case CANCEL:
                return sentByMe ? "Bạn đã hủy đơn hàng" : "Đơn hàng đã được hủy";
            default:
                return "Cập nhật đơn hàng";
        }
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemChatMessageBinding binding;

        ViewHolder(ItemChatMessageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
