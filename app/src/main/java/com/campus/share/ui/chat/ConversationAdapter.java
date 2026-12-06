package com.campus.share.ui.chat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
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
import com.bumptech.glide.RequestManager;
import com.campus.share.R;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.databinding.ItemConversationBinding;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.campus.share.ui.common.AdapterUpdates;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.MarketplaceOrderCodec;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.ViewHolder> {

    private static final int COLOR_PILLAR_LOST_FG = 0xFFA34621;
    private static final int COLOR_PILLAR_LOST_BG = 0xFFFFF0E8;
    private static final int COLOR_PILLAR_FOUND_FG = 0xFF245A8D;
    private static final int COLOR_PILLAR_FOUND_BG = 0xFFEAF4FF;
    private static final int COLOR_PILLAR_ROOM_FG = 0xFF1E5B94;
    private static final int COLOR_PILLAR_ROOM_BG = 0xFFE8F3FF;
    private static final int COLOR_PILLAR_GIVEAWAY_FG = 0xFF176A56;
    private static final int COLOR_PILLAR_GIVEAWAY_BG = 0xFFE6F4ED;
    private static final int COLOR_PILLAR_SECONDHAND_FG = 0xFF1B6B3A;
    private static final int COLOR_PILLAR_SECONDHAND_BG = 0xFFE6F4EA;

    public interface OnConversationListener {
        void onOpenChat(PostItem post);
        void onLongPressDelete(PostItem post);
    }

    private static final class RowEntry {
        final PostItem post;
        @Nullable final ChatRoom room;
        final String itemKey;
        @Nullable final String contentFingerprint;

        RowEntry(@NonNull PostItem post,
                 @Nullable ChatRoom room,
                 @NonNull String itemKey,
                 @Nullable String contentFingerprint) {
            this.post = post;
            this.room = room;
            this.itemKey = itemKey;
            this.contentFingerprint = contentFingerprint;
        }
    }

    private final List<RowEntry> entries = new ArrayList<>();
    private final OnConversationListener listener;
    private final Map<PostItem, ChatRoom> cloudRooms = new IdentityHashMap<>();
    private String cloudUid;
    private String cloudOwnerScope;
    @Nullable private Context appContext;

    public ConversationAdapter(List<PostItem> initial, OnConversationListener listener) {
        if (initial != null) {
            for (PostItem post : initial) {
                entries.add(buildEntry(post));
            }
        }
        this.listener = listener;
    }

    public void updateList(List<PostItem> newList) {
        List<RowEntry> nextEntries = new ArrayList<>(newList == null ? 0 : newList.size());
        if (newList != null) {
            for (PostItem post : newList) {
                nextEntries.add(buildEntry(post));
            }
        }
        AdapterUpdates.replace(this, entries, nextEntries,
                (before, after) -> before.itemKey.equals(after.itemKey),
                (before, after) -> before.contentFingerprint != null
                        && before.contentFingerprint.equals(after.contentFingerprint));
    }

    public void setCloudRooms(Map<PostItem, ChatRoom> rooms, String uid, String ownerScope) {
        cloudRooms.clear();
        if (rooms != null) {
            cloudRooms.putAll(rooms);
        }
        cloudUid = uid;
        cloudOwnerScope = ownerScope;
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        appContext = recyclerView.getContext().getApplicationContext();
    }

    private RowEntry buildEntry(@NonNull PostItem post) {
        ChatRoom room = cloudRooms.get(post);
        String itemKey = room != null ? "room:" + room.getRoomId() : "local:" + post.getId();
        Context ctx = appContext;
        if (ctx == null) {
            return new RowEntry(post, room, itemKey, null);
        }
        ChatMessage lastMessage = resolveLastMessage(post, room);
        String contact = post.getContactName() == null ? "" : post.getContactName().trim();
        String draft = resolveDraft(ctx, post, room);
        int unread = resolveUnread(ctx, post, room);
        String preview = MarketplaceOrderCodec.toInboxPreview(lastMessage.getMessage());
        String firstImage = post.getImageUris().isEmpty() ? "" : post.getImageUris().get(0);
        String peerUid = room != null ? room.otherParticipantUid(cloudUid)
                : (post.isCloudBacked() ? post.getSellerUid() : "");
        boolean canSend = room == null || room.canSendMessages(cloudUid);
        String fingerprint = String.valueOf(cloudUid) + '\u001f'
                + cloudOwnerScope + '\u001f'
                + contact + '\u001f'
                + post.getTitle() + '\u001f'
                + post.getPostType() + '\u001f'
                + PostAdapter.formatCardPrice(post) + '\u001f'
                + firstImage + '\u001f'
                + post.getImageResId() + '\u001f'
                + peerUid + '\u001f'
                + canSend + '\u001f'
                + lastMessage.isSentByMe() + '\u001f'
                + preview + '\u001f'
                + lastMessage.getTime() + '\u001f'
                + (room != null ? room.getLastMessageTime() : 0L) + '\u001f'
                + draft + '\u001f'
                + unread;
        return new RowEntry(post, room, itemKey, fingerprint);
    }

    private ChatMessage resolveLastMessage(@NonNull PostItem post, @Nullable ChatRoom room) {
        if (room == null) {
            return MockDataRepository.getLastChatMessage(post.getId());
        }
        String text = !room.canSendMessages(cloudUid)
                ? ChatRoom.READ_ONLY_NOTICE
                : (room.getLastMessage().isEmpty() ? "Chưa có tin nhắn" : room.getLastMessage());
        return new ChatMessage(
                room.otherParticipantName(cloudUid),
                text,
                ChatMessage.formatTime(room.getLastMessageTime()),
                Objects.equals(cloudUid, room.getLastSenderUid()));
    }

    private String resolveDraft(@NonNull Context context, @NonNull PostItem post, @Nullable ChatRoom room) {
        if (room != null && !room.canSendMessages(cloudUid)) {
            return "";
        }
        String key = room == null ? post.getId() : ChatUiState.cloudKey(cloudOwnerScope, room.getRoomId());
        return ChatUiState.draft(context, key);
    }

    private int resolveUnread(@NonNull Context context, @NonNull PostItem post, @Nullable ChatRoom room) {
        return room == null
                ? ChatUiState.unreadCount(context, post)
                : ChatUiState.unreadCloudCount(context, room, cloudUid, cloudOwnerScope);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (appContext == null) {
            appContext = parent.getContext().getApplicationContext();
        }
        return new ViewHolder(ItemConversationBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        RowEntry entry = entries.get(position);
        PostItem post = entry.post;
        Context context = holder.itemView.getContext();
        ChatRoom room = entry.room;
        ChatMessage lastMessage = resolveLastMessage(post, room);
        String contact = post.getContactName() == null ? "" : post.getContactName().trim();
        String draft = resolveDraft(context, post, room);
        int unread = resolveUnread(context, post, room);

        holder.binding.rowConversationRoot.setBackgroundColor(ContextCompat.getColor(context,
                unread > 0 ? R.color.notification_unread_surface : R.color.white));
        holder.binding.tvConvSellerName.setText(contact);
        holder.binding.tvConvSellerName.setTypeface(holder.messageTypeface,
                unread > 0 ? Typeface.BOLD : Typeface.NORMAL);
        holder.binding.tvConvPostTitle.setText(post.getTitle());
        bindPillarBadge(holder.binding.tvConvPillarTag, post.getPostType());

        boolean largeText = context.getResources().getConfiguration().fontScale >= 1.3f;
        boolean narrowScreen = context.getResources().getConfiguration().screenWidthDp < 360;
        holder.binding.tvConvPostPrice.setText(PostAdapter.formatCardPrice(post));
        holder.binding.tvConvPostPrice.setVisibility(largeText || narrowScreen ? View.GONE : View.VISIBLE);

        String avatarInitials = ListingText.initials(contact);
        holder.binding.tvConvAvatar.setText(avatarInitials.isEmpty() ? "?" : avatarInitials);
        boolean greenAvatar = (contact.hashCode() & 1) != 0;
        holder.binding.tvConvAvatar.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(context, greenAvatar
                        ? R.color.loopi_inbox_avatar_green : R.color.loopi_inbox_avatar_background)));
        holder.binding.tvConvAvatar.setTextColor(ContextCompat.getColor(context, greenAvatar
                ? R.color.loopi_inbox_avatar_green_text : R.color.loopi_inbox_avatar_text));
        String peerUid = room != null ? room.otherParticipantUid(cloudUid)
                : (post.isCloudBacked() ? post.getSellerUid() : "");
        PublicProfileRepository.bindAvatar(
                context, peerUid, contact,
                holder.binding.ivConvAvatarPhoto, holder.binding.tvConvAvatar);
        String formattedLastMessage = MarketplaceOrderCodec.toInboxPreview(lastMessage.getMessage());
        holder.binding.tvConvLastMessage.setText(!draft.isEmpty()
                ? context.getString(R.string.inbox_draft, draft)
                : lastMessage.isSentByMe()
                    ? context.getString(R.string.inbox_message_sent, formattedLastMessage)
                    : formattedLastMessage);
        holder.binding.tvConvLastMessage.setTextColor(ContextCompat.getColor(context,
                !draft.isEmpty() ? R.color.loopi_primary
                        : unread > 0 ? R.color.fb_text_primary : R.color.fb_text_secondary));
        holder.binding.tvConvLastMessage.setTypeface(holder.messageTypeface,
                unread > 0 && draft.isEmpty() ? Typeface.BOLD : Typeface.NORMAL);
        holder.binding.tvConvTime.setText(lastMessage.getTime());
        holder.binding.tvConvTime.setTextColor(ContextCompat.getColor(context,
                unread > 0 ? R.color.loopi_primary : R.color.fb_text_secondary));
        holder.binding.tvConvTime.setTypeface(holder.messageTypeface,
                unread > 0 ? Typeface.BOLD : Typeface.NORMAL);
        holder.binding.tvConvUnreadCount.setText(unread > 99 ? "99+" : String.valueOf(unread));
        holder.binding.tvConvUnreadCount.setVisibility(unread > 0 ? View.VISIBLE : View.GONE);
        holder.binding.tvConvSellerName.setMaxLines(largeText ? 2 : 1);
        holder.binding.tvConvLastMessage.setMaxLines(largeText ? 2 : 1);
        holder.binding.tvConvPostTitle.setMaxLines(largeText ? 2 : 1);
        holder.itemView.setContentDescription(contact + ". " + holder.binding.tvConvPillarTag.getText()
                + ". " + post.getTitle() + ". "
                + (unread > 0 ? context.getResources().getQuantityString(R.plurals.inbox_row_unread, unread, unread) + " " : "")
                + holder.binding.tvConvLastMessage.getText());

        holder.images.clear(holder.binding.ivConvThumb);
        if (!post.getImageUris().isEmpty()) {
            holder.images
                    .load(Uri.parse(post.getImageUris().get(0)))
                    .placeholder(post.getImageResId())
                    .error(post.getImageResId())
                    .centerCrop()
                    .into(holder.binding.ivConvThumb);
        } else {
            holder.binding.ivConvThumb.setImageResource(post.getImageResId());
        }
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onOpenChat(post);
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) listener.onLongPressDelete(post);
            return true;
        });
    }

    @Override
    public void onViewRecycled(@NonNull ViewHolder holder) {
        holder.images.clear(holder.binding.ivConvThumb);
        holder.binding.ivConvThumb.setImageDrawable(null);
        holder.itemView.setOnClickListener(null);
        holder.itemView.setOnLongClickListener(null);
        super.onViewRecycled(holder);
    }

    public static void bindListingType(@NonNull TextView view, @Nullable PostItem.PostType type) {
        String label;
        if (type == PostItem.PostType.THAT_LAC) {
            label = "Tìm đồ";
        } else if (type == PostItem.PostType.NHAT_DUOC) {
            label = "Của rơi";
        } else if (type == PostItem.PostType.NHA_TRO) {
            label = "Phòng trọ";
        } else if (type == PostItem.PostType.TANG_DO) {
            label = "Tặng 0đ";
        } else {
            label = "Đồ cũ";
        }
        view.setText(label);
    }

    public static void bindPillarBadge(@NonNull TextView view, @Nullable PostItem.PostType type) {
        int fg;
        int bg;
        if (type == PostItem.PostType.THAT_LAC) {
            fg = COLOR_PILLAR_LOST_FG;
            bg = COLOR_PILLAR_LOST_BG;
        } else if (type == PostItem.PostType.NHAT_DUOC) {
            fg = COLOR_PILLAR_FOUND_FG;
            bg = COLOR_PILLAR_FOUND_BG;
        } else if (type == PostItem.PostType.NHA_TRO) {
            fg = COLOR_PILLAR_ROOM_FG;
            bg = COLOR_PILLAR_ROOM_BG;
        } else if (type == PostItem.PostType.TANG_DO) {
            fg = COLOR_PILLAR_GIVEAWAY_FG;
            bg = COLOR_PILLAR_GIVEAWAY_BG;
        } else {
            fg = COLOR_PILLAR_SECONDHAND_FG;
            bg = COLOR_PILLAR_SECONDHAND_BG;
        }
        bindListingType(view, type);
        view.setTextColor(fg);
        view.setBackgroundTintList(ColorStateList.valueOf(bg));
        view.setVisibility(View.VISIBLE);
    }

    @Override
    public int getItemCount() { return entries.size(); }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ItemConversationBinding binding;
        final Typeface messageTypeface;
        final RequestManager images;

        ViewHolder(ItemConversationBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            messageTypeface = binding.tvConvLastMessage.getTypeface();
            images = Glide.with(binding.getRoot());
        }
    }
}
