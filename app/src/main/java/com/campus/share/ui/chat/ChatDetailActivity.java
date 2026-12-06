package com.campus.share.ui.chat;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.ChatRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.P2pOrderStore;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.ActivityChatDetailBinding;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.P2pOrderRecord;
import com.campus.share.model.PostItem;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.common.MarketplaceOrderBottomSheet;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.utils.MarketplaceOrderCodec;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ChatDetailActivity extends AppCompatActivity {
    public static final String EXTRA_ROOM_ID = "CHAT_ROOM_ID";
    public static final String EXTRA_PENDING_ORDER_PAYLOAD = "PENDING_ORDER_PAYLOAD";
    public static final String EXTRA_OPEN_ORDER_SHEET = "OPEN_ORDER_SHEET";

    private ActivityChatDetailBinding binding;
    private ChatAdapter chatAdapter;
    private PostItem currentPost;
    private String postId = "default_post";
    private String sellerName = "Người đăng tin";
    private String sellerPhone = "";
    private ChatRepository chatRepository;
    private ListenerRegistration messagesRegistration;
    private ListenerRegistration roomRegistration;
    private String currentRoomId;
    private String currentUid;
    private String currentUserName;
    private boolean cloudConversation;
    private boolean started;
    private boolean openingRoom;
    private String listingLocation;
    private boolean observingSend;
    private FirebaseAuth.AuthStateListener sessionListener;
    private Snackbar connectionError;
    private SendState sendState;
    private String ownerScope;
    private boolean rejectedCloudState;
    private ChatRoom activeRoom;
    private boolean roomReadOnly;
    private MarketplaceOrderEvent.OrderState latestOrderState;
    private String pendingOrderPayload;
    private boolean openOrderSheetOnReady;
    private boolean orderSendInFlight;
    private boolean keyboardTyping;
    private Dialog activeDialog;
    private final Runnable openOfferSheetRunnable = this::openMakeOfferSheet;
    private Runnable scrollToLatestRunnable;
    private final TextWatcher messageTextWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
            updateSendEnabled();
        }
        @Override public void afterTextChanged(Editable text) {}
    };

    public static class SendState extends ViewModel {
        Task<Void> request;
        String text;
        String uid;
        String resolvedBuyerName;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MockDataRepository.init(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        binding = ActivityChatDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        PostItem post = readPostExtra(getIntent(), "POST_ITEM");
        if (post == null) {
            Toast.makeText(this, "Không tìm thấy bài đăng để trò chuyện", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        currentPost = post;
        cloudConversation = post.isCloudBacked();
        sellerPhone = post.getContactPhone() == null ? "" : post.getContactPhone().trim();
        if (!cloudConversation) MockDataRepository.rememberConversationPost(post);
        chatRepository = new ChatRepository();
        currentUid = chatRepository.currentUid();
        currentRoomId = getIntent().getStringExtra(EXTRA_ROOM_ID);
        sendState = new ViewModelProvider(this).get(SendState.class);
        if (cloudConversation) {
            ownerScope = FirebaseApp.getInstance().getOptions().getProjectId() + ":" + currentUid;
            if (currentUid == null || (sendState.uid != null && !currentUid.equals(sendState.uid))
                    || (savedInstanceState != null && !ownerScope.equals(savedInstanceState.getString("chat_owner_scope")))) {
                closeForSessionChange();
                return;
            }
            sendState.uid = currentUid;
        }
        FirebaseUser firebaseUser = FirebaseAuth.getInstance().getCurrentUser();
        currentUserName = firebaseUser != null && firebaseUser.getDisplayName() != null
                && !firebaseUser.getDisplayName().trim().isEmpty()
                ? firebaseUser.getDisplayName().trim() : cloudConversation ? "Người dùng" : MockDataRepository.getUserName();

        postId = post.getId();
        sellerName = post.getContactName() == null || post.getContactName().trim().isEmpty()
                ? "Người đăng tin" : post.getContactName().trim();
        String postTitle = post.getTitle();

        binding.tvChatSellerName.setText(sellerName);
        binding.tvChatSellerStatus.setText(subtitleForType(post.getPostType()));
        binding.tvChatPostTitle.setText(post.getTitle());
        binding.tvChatPostPrice.setText(PostAdapter.formatCardPrice(post));
        ConversationAdapter.bindListingType(binding.tvChatPostPillarBadge, post.getPostType());
        listingLocation = post.getLocation();
        showListingLocation(listingLocation);
        binding.tvChatSafetyTip.setText(safetyTipForType(post.getPostType()));

        if (!post.getImageUris().isEmpty()) {
            Glide.with(this)
                    .load(Uri.parse(post.getImageUris().get(0)))
                    .placeholder(post.getImageResId())
                    .error(post.getImageResId())
                    .centerCrop()
                    .into(binding.ivChatPostThumb);
        } else {
            binding.ivChatPostThumb.setImageResource(post.getImageResId());
        }

        binding.cardPinnedPostSummary.setOnClickListener(v -> openPostDetails());
        binding.btnChatMakeOffer.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            openMakeOfferSheet();
        });
        setupQuickChips(post.getPostType());

        if (savedInstanceState == null) {
            pendingOrderPayload = getIntent().getStringExtra(EXTRA_PENDING_ORDER_PAYLOAD);
            openOrderSheetOnReady = getIntent().getBooleanExtra(EXTRA_OPEN_ORDER_SHEET, false);
        }

        binding.btnBackChat.setOnClickListener(v -> finish());
        boolean hasPhone = !sellerPhone.isEmpty();
        binding.btnCallFromChat.setVisibility(hasPhone ? View.VISIBLE : View.GONE);
        binding.btnCallFromChat.setOnClickListener(v -> {
            if (sellerPhone.isEmpty()) return;
            Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + sellerPhone));
            try { startActivity(dial); } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Số liên hệ: " + sellerPhone, Toast.LENGTH_LONG).show();
            }
        });
        binding.btnMoreChat.setOnClickListener(v -> showChatModerationMenu());

        List<ChatMessage> initialMessages =
                cloudConversation ? Collections.emptyList() : MockDataRepository.getChatMessages(postId, sellerName, postTitle);
        binding.rvChatMessages.setLayoutManager(new LinearLayoutManager(this));
        chatAdapter = new ChatAdapter(initialMessages);
        chatAdapter.setOrderContext(isViewerSeller(), !roomReadOnly, orderActionListener);
        binding.rvChatMessages.setAdapter(chatAdapter);
        binding.rvChatMessages.scrollToPosition(Math.max(0, chatAdapter.getItemCount() - 1));
        if (!cloudConversation) {
            ChatUiState.markRead(this, postId, initialMessages);
            onMessagesUpdated(initialMessages);
            if (pendingOrderPayload != null && !pendingOrderPayload.trim().isEmpty()) {
                String payload = pendingOrderPayload;
                pendingOrderPayload = null;
                sendEncodedOrderPayload(payload);
            } else if (openOrderSheetOnReady) {
                openOrderSheetOnReady = false;
                binding.getRoot().post(openOfferSheetRunnable);
            }
        } else {
            refreshOrderUi();
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets keyboard = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            boolean typing = windowInsets.isVisible(WindowInsetsCompat.Type.ime());
            keyboardTyping = typing;
            binding.cardPinnedPostSummary.setVisibility(typing ? View.GONE : View.VISIBLE);
            binding.cardActiveOrderBanner.setVisibility(typing || latestOrderState == null ? View.GONE : View.VISIBLE);
            binding.layoutChatSafetyTip.setVisibility(typing ? View.GONE : View.VISIBLE);
            binding.quickRepliesContainer.setVisibility(typing || roomReadOnly ? View.GONE : View.VISIBLE);
            if (typing && chatAdapter.getItemCount() > 0) {
                scrollToLatestMessage(true);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(binding.getRoot());

        binding.btnAttachImage.setVisibility(View.GONE);
        binding.viewChatOnlineDot.setVisibility(View.GONE);

        binding.etChatMessage.addTextChangedListener(messageTextWatcher);
        binding.etChatMessage.setRawInputType(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        binding.etChatMessage.setHorizontallyScrolling(false);
        binding.etChatMessage.setMaxLines(4);
        binding.etChatMessage.setImeOptions(
                EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        binding.etChatMessage.setOnEditorActionListener((view, actionId, event) -> {
            boolean isSendAction = actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE;
            boolean isEnterKey = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && !event.isShiftPressed();
            if (!isSendAction && !isEnterKey) return false;
            if (isEnterKey && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            if (binding.btnSendChat.isEnabled()) {
                sendDraft();
            }
            return true;
        });
        String draft = savedInstanceState == null ? ChatUiState.draft(this, draftKey())
                : savedInstanceState.getString("chat_draft", "");
        binding.etChatMessage.setText(draft);
        binding.etChatMessage.setSelection(draft.length());
        updateSendEnabled();
        binding.btnSendChat.setOnClickListener(v -> sendDraft());
        binding.rvChatMessages.addOnLayoutChangeListener((v, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom < oldBottom && chatAdapter.getItemCount() > 0) {
                scrollToLatestMessage(true);
            }
        });
    }

    private void showListingLocation(String location) {
        boolean hasLocation = location != null && !location.trim().isEmpty();
        binding.tvChatPostLocation.setVisibility(hasLocation ? View.VISIBLE : View.GONE);
        binding.tvChatPostLocation.setText(hasLocation
                ? getString(R.string.chat_listing_location, location.trim()) : "");
    }

    private void loadListingLocation(ChatRoom room) {
        if (room.isSellerDeleted() || (listingLocation != null && !listingLocation.trim().isEmpty())) return;
        new MarketplaceListingRepository().loadByIds(Collections.singletonList(room.getListingId()))
                .addOnSuccessListener(this, listings -> {
                    if (!started || isFinishing() || !sameCloudSession() || activeRoom == null
                            || activeRoom.isSellerDeleted() || listings.isEmpty()) return;
                    listingLocation = listings.get(0).getLocation();
                    showListingLocation(listingLocation);
                });
    }

    private void openPostDetails() {
        if (currentPost == null) return;
        if (activeRoom != null && activeRoom.isSellerDeleted()) {
            Toast.makeText(this, "Tin đăng đã xóa", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent detailIntent = new Intent(this, ProductDetailsActivity.class);
        detailIntent.putExtra("POST_ITEM", currentPost);
        startActivity(detailIntent);
    }

    private void showChatModerationMenu() {
        if (currentPost == null || isFinishing() || isDestroyed()) return;
        List<LoopiBottomSheets.ActionItem> items = new ArrayList<>();
        items.add(LoopiBottomSheets.ActionItem.nav(
                "Xem chi tiết bài đăng",
                "Mở lại thông tin và giá của tin đăng này",
                R.drawable.cs_ic_search,
                this::openPostDetails));
        items.add(LoopiBottomSheets.ActionItem.danger(
                "Báo cáo cuộc trò chuyện vi phạm",
                "Báo dấu hiệu lừa đảo, cọc ảo hoặc quấy rối",
                R.drawable.ic_inbox_shield,
                this::showReportConversationDialog));
        items.add(LoopiBottomSheets.ActionItem.danger(
                "Chặn " + sellerName,
                "Ẩn toàn bộ tin nhắn và bài đăng từ người này",
                R.drawable.cs_ic_close,
                this::confirmBlockUser));
        trackDialog(LoopiBottomSheets.showActions(
                this, "Tùy chọn cuộc trò chuyện", sellerName, items, "Đóng"));
    }

    private void showReportConversationDialog() {
        if (isFinishing() || isDestroyed()) return;
        String[] reasons = new String[]{
                "Yêu cầu chuyển khoản đặt cọc / tiền chuộc đáng ngờ",
                "Thông tin không đúng sự thật",
                "Ngôn từ quấy rối / Spam quảng cáo"
        };
        if (cloudConversation) {
            if (activeRoom == null) { showCloudError(null, this::connectCloudRoom); return; }
            trackDialog(LoopiBottomSheets.showReasons(
                    this,
                    "Báo cáo cuộc trò chuyện vi phạm",
                    "Chọn lý do để gửi tới đội ngũ kiểm duyệt Loopi",
                    reasons,
                    R.drawable.ic_inbox_shield,
                    true,
                    "Hủy",
                    which -> {
                        if (isFinishing() || isDestroyed() || activeRoom == null) return;
                        String chosen = reasons[which];
                        ChatUiState.hideCloudRoom(this, ownerScope, activeRoom.getRoomId(), chosen);
                        new AdminModerationRepository().submitChatRoomReport(activeRoom, chosen);
                        trackDialog(LoopiDialogs.builder(this).setTitle("Đã gửi báo cáo kiểm duyệt")
                                .setMessage("Loopi đã gửi báo cáo đến quản trị viên để xem xét và ẩn cuộc trò chuyện này khỏi hộp thư của bạn.")
                                .setPositiveButton("Đóng", (done, button) -> finish()).show());
                    }));
            return;
        }
        trackDialog(LoopiBottomSheets.showReasons(
                this,
                "Báo cáo vi phạm",
                "Chọn lý do phù hợp cho cuộc trò chuyện này",
                reasons,
                R.drawable.ic_inbox_shield,
                true,
                "Hủy",
                which -> {
                    if (isFinishing() || isDestroyed()) return;
                    UgcModerationStore.reportPost(this, currentPost, reasons[which]);
                    trackDialog(LoopiDialogs.builder(this)
                            .setTitle("Đã ghi nhận báo cáo")
                            .setMessage("Loopi đã ghi nhận báo cáo của bạn. Bạn có muốn chặn luôn "
                                    + sellerName + " để ẩn cuộc trò chuyện và các bài đăng từ người này không?")
                            .setPositiveButton("Chặn người dùng", (d2, w2) -> {
                                UgcModerationStore.blockUser(this, currentPost);
                                Toast.makeText(this, "Đã báo cáo và chặn " + sellerName, Toast.LENGTH_SHORT).show();
                                finish();
                            })
                            .setNegativeButton("Đóng", (d2, w2) ->
                                    Toast.makeText(this, "Đã ghi nhận báo cáo vi phạm", Toast.LENGTH_SHORT).show())
                            .show());
                }));
    }

    private void confirmBlockUser() {
        if (isFinishing() || isDestroyed()) return;
        if (cloudConversation) {
            if (activeRoom == null) { showCloudError(null, this::connectCloudRoom); return; }
            trackDialog(LoopiDialogs.destructive(this).setTitle("Chặn " + sellerName + "?")
                    .setMessage("Ẩn nội dung từ người này trên thiết bị. Bạn có thể bỏ chặn trong tab Cá nhân.")
                    .setPositiveButton("Chặn", (dialog, which) -> {
                        UgcModerationStore.blockUserUid(this, activeRoom.otherParticipantUid(currentUid), sellerName);
                        finish();
                    }).setNegativeButton("Hủy", null).show());
            return;
        }
        trackDialog(LoopiDialogs.destructive(this)
                .setTitle("Chặn " + sellerName + "?")
                .setMessage("Các bài đăng và cuộc trò chuyện từ " + sellerName
                        + " sẽ được ẩn khỏi bảng tin và hộp thư của bạn. Bạn có thể bỏ chặn bất cứ lúc nào trong tab Cá nhân.")
                .setPositiveButton("Chặn", (d, w) -> {
                    UgcModerationStore.blockUser(this, currentPost);
                    Toast.makeText(this, "Đã chặn " + sellerName, Toast.LENGTH_SHORT).show();
                    finish();
                })
                .setNegativeButton("Hủy", null)
                .show());
    }

    private static String subtitleForType(PostItem.PostType type) {
        if (type == PostItem.PostType.THAT_LAC) return "Báo tin đồ thất lạc";
        if (type == PostItem.PostType.NHAT_DUOC) return "Liên hệ nhận lại của rơi";
        if (type == PostItem.PostType.NHA_TRO) return "Trao đổi xem phòng & ở ghép";
        if (type == PostItem.PostType.TANG_DO) return "Trao đổi xin nhận đồ 0đ";
        return "Trao đổi mua bán đồ cũ";
    }

    private static String safetyTipForType(PostItem.PostType type) {
        if (type == PostItem.PostType.NHA_TRO) {
            return "An toàn thuê trọ: Chỉ chuyển khoản đặt cọc sau khi đã trực tiếp xem phòng thực tế.";
        }
        if (type == PostItem.PostType.THAT_LAC || type == PostItem.PostType.NHAT_DUOC) {
            return "An toàn nhận đồ: Hẹn gặp nơi công cộng để đối chiếu đặc điểm, không chuyển tiền chuộc trước.";
        }
        return "Giao dịch an toàn: Hẹn nơi công cộng và kiểm tra kỹ món đồ trước khi thanh toán.";
    }

    private void sendDraft() {
        String text = binding.etChatMessage.getText().toString().trim();
        if (text.isEmpty()) return;
        binding.btnSendChat.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        sendMessage(text);
        if (!cloudConversation) {
            binding.etChatMessage.setText("");
            ChatUiState.saveDraft(this, draftKey(), "");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (binding != null) state.putString("chat_draft", binding.etChatMessage.getText().toString());
        if (cloudConversation) state.putString("chat_owner_scope", ownerScope);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onPause() {
        if (binding != null && !"default_post".equals(postId)) {
            if (!cloudConversation || sameCloudSession()) {
                ChatUiState.saveDraft(this, draftKey(), binding.etChatMessage.getText().toString());
            }
        }
        super.onPause();
    }

    private void setupQuickChips(PostItem.PostType type) {
        String q1 = "Món này hiện vẫn còn chứ bạn?";
        String q2 = "Cho mình hẹn qua xem trực tiếp nhé";
        String q3 = "Có bớt thêm chút lộc không bạn?";

        if (type != null) {
            switch (type) {
                case THAT_LAC:
                    q1 = "Mình có thấy/nhặt được đồ giống mô tả!";
                    q2 = "Bạn đánh rơi vào khoảng mấy giờ vậy?";
                    q3 = "Hẹn gặp trực tiếp để đối chiếu nhận lại nhé";
                    break;
                case NHAT_DUOC:
                    q1 = "Bạn nhặt được ở đoạn nào vậy ạ?";
                    q2 = "Mình xin đọc đặc điểm để xác nhận nhé";
                    q3 = "Hẹn gặp trực tiếp mình xin nhận lại ạ!";
                    break;
                case NHA_TRO:
                    q1 = "Phòng này hiện còn trống không ạ?";
                    q2 = "Tiền điện nước & dịch vụ tính sao ạ?";
                    q3 = "Mình hẹn qua xem phòng trực tiếp được không?";
                    break;
                case TANG_DO:
                    q1 = "Món đồ này đã có ai xin nhận chưa ạ?";
                    q2 = "Khi nào tiện để mình qua xin nhận ạ?";
                    q3 = "Cảm ơn tấm lòng chia sẻ của bạn nhiều nhé!";
                    break;
                default:
                    break;
            }
        }

        final String text1 = q1;
        final String text2 = q2;
        final String text3 = q3;

        binding.chipQuickAskAvailable.setText(text1);
        binding.chipQuickAskLocation.setText(text2);
        binding.chipQuickAskPrice.setText(text3);

        binding.chipQuickAskAvailable.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage(text1);
        });
        binding.chipQuickAskLocation.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage(text2);
        });
        binding.chipQuickAskPrice.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            sendMessage(text3);
        });
    }

    private void sendMessage(String text) {
        if (cloudConversation) {
            if (!sameCloudSession()) { closeForSessionChange(); return; }
            if (roomReadOnly || activeRoom != null && !activeRoom.canSendMessages(currentUid)) {
                Toast.makeText(this, ChatRoom.READ_ONLY_NOTICE, Toast.LENGTH_SHORT).show();
                updateSendEnabled();
                return;
            }
            if (sendState.request != null) return;
            if (binding.etChatMessage.getText().toString().trim().isEmpty()) binding.etChatMessage.setText(text);
            if (currentRoomId == null || openingRoom) {
                ChatUiState.saveDraft(this, draftKey(), binding.etChatMessage.getText().toString());
                connectCloudRoom();
                return;
            }
            sendState.text = text;
            sendState.uid = currentUid;
            sendState.request = chatRepository.sendMessage(currentRoomId, text, currentUid, currentUserName);
            updateSendEnabled();
            observeSend();
            return;
        }
        List<ChatMessage> updated = MockDataRepository.sendChatMessage(postId, sellerName, text);
        ChatUiState.markRead(this, postId, updated);
        chatAdapter.updateMessages(updated);
        onMessagesUpdated(updated);
        scrollToLatestMessage(true);
    }

    private void scrollToLatestMessage(boolean smooth) {
        if (binding == null || chatAdapter == null) return;
        if (scrollToLatestRunnable != null) {
            binding.rvChatMessages.removeCallbacks(scrollToLatestRunnable);
        }
        scrollToLatestRunnable = () -> {
            if (binding == null || chatAdapter == null) return;
            int latest = chatAdapter.getItemCount() - 1;
            if (latest < 0) return;
            if (smooth) {
                binding.rvChatMessages.smoothScrollToPosition(latest);
            } else {
                binding.rvChatMessages.scrollToPosition(latest);
            }
        };
        binding.rvChatMessages.post(scrollToLatestRunnable);
    }

    private String draftKey() {
        if (!cloudConversation) return postId;
        String room = currentRoomId != null ? currentRoomId : ChatRoom.buildRoomId(postId, currentUid == null ? "" : currentUid);
        return ChatUiState.cloudKey(ownerScope, room);
    }

    private boolean sameCloudSession() { return !rejectedCloudState && currentUid != null && currentUid.equals(chatRepository.currentUid()); }

    private void updateSendEnabled() {
        if (binding == null) return;
        boolean writable = !cloudConversation || (activeRoom != null && activeRoom.canSendMessages(currentUid)
                && !roomReadOnly && currentRoomId != null && !openingRoom);
        binding.etChatMessage.setEnabled(writable);
        boolean quickEnabled = writable && (!cloudConversation || sendState == null || sendState.request == null);
        float chipAlpha = quickEnabled ? 1.0f : 0.5f;
        binding.chipQuickAskAvailable.setEnabled(quickEnabled);
        binding.chipQuickAskLocation.setEnabled(quickEnabled);
        binding.chipQuickAskPrice.setEnabled(quickEnabled);
        binding.chipQuickAskAvailable.setAlpha(chipAlpha);
        binding.chipQuickAskLocation.setAlpha(chipAlpha);
        binding.chipQuickAskPrice.setAlpha(chipAlpha);
        boolean canSend = !binding.etChatMessage.getText().toString().trim().isEmpty()
                && writable && (!cloudConversation || (sendState != null && sendState.request == null));
        binding.btnSendChat.setEnabled(canSend);
        binding.btnSendChat.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(
                this, canSend ? R.color.loopi_primary : R.color.fb_circle_btn)));
        binding.btnSendChat.setTextColor(ContextCompat.getColor(
                this, canSend ? R.color.white : R.color.fb_text_secondary));
        binding.btnSendChat.setAlpha(canSend ? 1.0f : 0.72f);
        if (cloudConversation) {
            binding.etChatMessage.setHint(roomReadOnly ? ChatRoom.READ_ONLY_NOTICE : "Nhắn tin cho người đăng.");
            binding.tvChatSellerStatus.setText(roomReadOnly ? ChatRoom.READ_ONLY_NOTICE : subtitleForType(currentPost.getPostType()));
            binding.btnCallFromChat.setVisibility(!roomReadOnly && !sellerPhone.isEmpty() ? View.VISIBLE : View.GONE);
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(binding.getRoot());
            boolean typing = insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
            binding.quickRepliesContainer.setVisibility(roomReadOnly || typing ? View.GONE : View.VISIBLE);
            if (roomReadOnly && binding.etChatMessage.hasFocus()) {
                binding.etChatMessage.clearFocus();
                InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(binding.etChatMessage.getWindowToken(), 0);
            }
        }
    }

    private void observeSend() {
        if (observingSend || sendState.request == null) return;
        observingSend = true;
        Task<Void> request = sendState.request;
        request.addOnCompleteListener(this, task -> {
            observingSend = false;
            if (!started || isFinishing() || isDestroyed() || binding == null
                    || sendState.request != request) return;
            if (!sameCloudSession() || !currentUid.equals(sendState.uid)) { closeForSessionChange(); return; }
            sendState.request = null;
            if (task.isSuccessful()) {
                if (binding.etChatMessage.getText().toString().trim().equals(sendState.text.trim())) {
                    binding.etChatMessage.setText("");
                }
                ChatUiState.saveDraft(this, draftKey(), binding.etChatMessage.getText().toString());
            } else {
                ChatUiState.saveDraft(this, draftKey(), binding.etChatMessage.getText().toString());
                if (task.getException() instanceof ChatRepository.ReadOnlyRoomException || roomReadOnly) {
                    roomReadOnly = true;
                    connectCloudRoom();
                } else {
                    showCloudError(task.getException(), this::sendDraft);
                }
            }
            updateSendEnabled();
        });
    }

    private Task<String> resolveBuyerDisplayName() {
        if (sendState != null && sendState.resolvedBuyerName != null
                && !sendState.resolvedBuyerName.isEmpty()) {
            currentUserName = sendState.resolvedBuyerName;
            return Tasks.forResult(currentUserName);
        }
        if (currentUserName != null && !currentUserName.isEmpty()
                && !"Người dùng".equals(currentUserName)) {
            if (sendState != null) sendState.resolvedBuyerName = currentUserName;
            return Tasks.forResult(currentUserName);
        }
        return new UserProfileRepository().load(currentUid).continueWith(task -> {
            if (task.isSuccessful() && task.getResult() != null) {
                UserProfile profile = task.getResult();
                String profileName = profile.getDisplayName() == null ? "" : profile.getDisplayName().trim();
                if (!profileName.isEmpty()) {
                    currentUserName = profileName;
                    if (sendState != null) sendState.resolvedBuyerName = profileName;
                    return profileName;
                }
            }
            return currentUserName;
        });
    }

    private void connectCloudRoom() {
        if (!started || openingRoom || !cloudConversation) return;
        if (!sameCloudSession()) { closeForSessionChange(); return; }
        openingRoom = true;
        updateSendEnabled();
        Task<ChatRoom> request = currentRoomId != null ? chatRepository.loadRoom(currentRoomId, currentUid)
                : resolveBuyerDisplayName().continueWithTask(nameTask -> {
                    if (!sameCloudSession()) {
                        return Tasks.forException(new SecurityException(
                                "Phiên đăng nhập đã thay đổi. Vui lòng mở lại cuộc trò chuyện."));
                    }
                    String buyerName = nameTask.isSuccessful() && nameTask.getResult() != null
                            && !nameTask.getResult().trim().isEmpty()
                            ? nameTask.getResult().trim() : currentUserName;
                    return chatRepository.getOrCreateRoom(currentPost, currentUid, buyerName);
                });
        request.addOnCompleteListener(this, task -> {
            openingRoom = false;
            if (!started || isFinishing() || isDestroyed()) return;
            if (!sameCloudSession()) { closeForSessionChange(); return; }
            if (!task.isSuccessful()) { showCloudError(task.getException(), this::connectCloudRoom); updateSendEnabled(); return; }
            ChatRoom room = task.getResult();
            if (!postId.equals(room.getListingId())) { closeForSessionChange(); return; }
            currentRoomId = room.getRoomId();
            applyCloudRoom(room);
            loadListingLocation(room);
            if (connectionError != null) connectionError.dismiss();
            if (roomRegistration != null) roomRegistration.remove();
            roomRegistration = chatRepository.listenRoom(currentRoomId, currentUid, new ChatRepository.OnRoomListener() {
                @Override public void onRoom(@NonNull ChatRoom updated) {
                    if (!started || isFinishing() || isDestroyed()) return;
                    if (!sameCloudSession()) { closeForSessionChange(); return; }
                    applyCloudRoom(updated);
                }
                @Override public void onError(@NonNull Exception error) {
                    if (started && !isFinishing() && !isDestroyed()) showCloudError(error, ChatDetailActivity.this::connectCloudRoom);
                }
            });
            if (messagesRegistration != null) messagesRegistration.remove();
            messagesRegistration = chatRepository.listenMessages(currentRoomId, currentUid, new ChatRepository.OnMessagesListener() {
                @Override public void onMessages(@NonNull List<ChatMessage> messages) {
                    if (!started || isFinishing() || isDestroyed()) return;
                    if (!sameCloudSession()) { closeForSessionChange(); return; }
                    int previousCount = chatAdapter.getItemCount();
                    chatAdapter.updateMessages(messages);
                    ChatUiState.markCloudRead(ChatDetailActivity.this, ownerScope, currentRoomId, messages);
                    onMessagesUpdated(messages);
                    scrollToLatestMessage(previousCount > 0 && messages.size() > previousCount);
                }
                @Override public void onError(@NonNull Exception error) {
                    if (started && !isFinishing() && !isDestroyed()) showCloudError(error, ChatDetailActivity.this::connectCloudRoom);
                }
            });
            updateSendEnabled();
        });
    }

    private void applyCloudRoom(ChatRoom room) {
        if (!postId.equals(room.getListingId()) || !room.canReadHistory(currentUid)) {
            closeForSessionChange();
            return;
        }
        if (roomReadOnly && room.canSendMessages(currentUid)) {
            updateSendEnabled();
            return;
        }
        activeRoom = room;
        roomReadOnly = roomReadOnly || !room.canSendMessages(currentUid);
        sellerName = room.otherParticipantName(currentUid);
        binding.tvChatSellerName.setText(sellerName);
        if (room.isSellerDeleted()) {
            binding.tvChatPostTitle.setText(room.getListingTitle());
            binding.tvChatPostPrice.setText("");
            binding.tvChatPostLocation.setVisibility(View.VISIBLE);
            binding.tvChatPostLocation.setText("Tin đăng không còn khả dụng");
            binding.cardPinnedPostSummary.setEnabled(false);
            Glide.with(this).clear(binding.ivChatPostThumb);
            binding.ivChatPostThumb.setImageResource(currentPost.getImageResId());
        }
        if (roomReadOnly && connectionError != null) connectionError.dismiss();
        chatAdapter.setOrderContext(isViewerSeller(), !roomReadOnly, orderActionListener);
        refreshOrderUi();
        if (!roomReadOnly && currentRoomId != null) {
            if (pendingOrderPayload != null && !pendingOrderPayload.trim().isEmpty()) {
                String payload = pendingOrderPayload;
                pendingOrderPayload = null;
                sendEncodedOrderPayload(payload);
            } else if (openOrderSheetOnReady) {
                openOrderSheetOnReady = false;
                openMakeOfferSheet();
            }
        }
        updateSendEnabled();
    }

    private boolean isOfferEligibleListing() {
        if (currentPost == null) return false;
        PostItem.PostType type = currentPost.getPostType();
        return type == PostItem.PostType.DO_CU || type == PostItem.PostType.TANG_DO;
    }

    private boolean isViewerSeller() {
        if (cloudConversation) {
            return activeRoom != null && currentUid != null && currentUid.equals(activeRoom.getSellerUid());
        }
        return currentPost != null && currentPost.isOwnedByCurrentUser();
    }

    private final ChatAdapter.OnOrderActionListener orderActionListener = new ChatAdapter.OnOrderActionListener() {
        @Override
        public void onAcceptOrder(@NonNull MarketplaceOrderEvent.OrderState state) {
            sendOrderTransition(MarketplaceOrderEvent.Action.ACCEPT, state);
            maybePromptMarkListingClosed(false);
        }

        @Override
        public void onDeclineOrder(@NonNull MarketplaceOrderEvent.OrderState state) {
            if (isFinishing() || isDestroyed()) return;
            trackDialog(LoopiDialogs.destructive(ChatDetailActivity.this)
                    .setTitle("Từ chối đề nghị đặt mua?")
                    .setMessage("Người mua có thể gửi đề nghị mới với mức giá khác.")
                    .setPositiveButton("Từ chối", (d, w) ->
                            sendOrderTransition(MarketplaceOrderEvent.Action.DECLINE, state))
                    .setNegativeButton("Quay lại", null)
                    .show());
        }

        @Override
        public void onCompleteOrder(@NonNull MarketplaceOrderEvent.OrderState state) {
            if (isFinishing() || isDestroyed()) return;
            trackDialog(LoopiDialogs.builder(ChatDetailActivity.this)
                    .setTitle("Xác nhận hoàn tất giao dịch?")
                    .setMessage("Đơn #" + state.orderId + " sẽ chuyển sang trạng thái Hoàn tất. Hai bên có thể đánh giá uy tín ngay sau đó.")
                    .setPositiveButton("Hoàn tất", (d, w) -> {
                        sendOrderTransition(MarketplaceOrderEvent.Action.COMPLETE, state);
                        if (isViewerSeller()) {
                            maybePromptMarkListingClosed(true);
                        }
                    })
                    .setNegativeButton("Để sau", null)
                    .show());
        }

        @Override
        public void onCancelOrder(@NonNull MarketplaceOrderEvent.OrderState state) {
            if (isFinishing() || isDestroyed()) return;
            String title = state.status == MarketplaceOrderEvent.Status.PENDING
                    ? "Hủy đề nghị đặt mua?" : "Hủy đơn hàng đã chốt?";
            trackDialog(LoopiDialogs.destructive(ChatDetailActivity.this)
                    .setTitle(title)
                    .setMessage("Trạng thái hủy sẽ được thông báo trong cuộc trò chuyện này.")
                    .setPositiveButton("Xác nhận hủy", (d, w) ->
                            sendOrderTransition(MarketplaceOrderEvent.Action.CANCEL, state))
                    .setNegativeButton("Quay lại", null)
                    .show());
        }

        @Override
        public void onRatePeer(@NonNull MarketplaceOrderEvent.OrderState state) {
            openPeerProfileForRating();
        }

        @Override
        public void onNewOffer() {
            openMakeOfferSheet();
        }
    };

    private void sendOrderTransition(@NonNull MarketplaceOrderEvent.Action action,
                                     @NonNull MarketplaceOrderEvent.OrderState state) {
        sendOrderEvent(new MarketplaceOrderEvent(
                action, state.orderId, state.priceText, state.deliveryMethod, state.address, ""));
    }

    private void openMakeOfferSheet() {
        if (binding == null || isFinishing() || isDestroyed()
                || currentPost == null || roomReadOnly || !isOfferEligibleListing()) return;
        if (isViewerSeller()) return;
        trackDialog(MarketplaceOrderBottomSheet.show(this, currentPost, this::sendOrderEvent));
    }

    private void sendOrderEvent(@NonNull MarketplaceOrderEvent event) {
        sendEncodedOrderPayload(MarketplaceOrderCodec.encode(event));
    }

    private void sendEncodedOrderPayload(@NonNull String payload) {
        if (payload.trim().isEmpty()) return;
        if (cloudConversation) {
            if (!sameCloudSession()) { closeForSessionChange(); return; }
            if (roomReadOnly || (activeRoom != null && !activeRoom.canSendMessages(currentUid))) {
                Toast.makeText(this, ChatRoom.READ_ONLY_NOTICE, Toast.LENGTH_SHORT).show();
                return;
            }
            if (currentRoomId == null || openingRoom || activeRoom == null) {
                pendingOrderPayload = payload;
                connectCloudRoom();
                return;
            }
            if (orderSendInFlight) return;
            orderSendInFlight = true;
            chatRepository.sendMessage(currentRoomId, payload, currentUid, currentUserName)
                    .addOnCompleteListener(this, task -> {
                        orderSendInFlight = false;
                        if (!started || isFinishing() || isDestroyed()) return;
                        if (!sameCloudSession()) { closeForSessionChange(); return; }
                        if (!task.isSuccessful()) {
                            showCloudError(task.getException(), () -> sendEncodedOrderPayload(payload));
                        }
                    });
            return;
        }
        List<ChatMessage> updated = MockDataRepository.sendChatMessage(postId, sellerName, payload);
        ChatUiState.markRead(this, postId, updated);
        chatAdapter.updateMessages(updated);
        onMessagesUpdated(updated);
        scrollToLatestMessage(true);
    }

    private void onMessagesUpdated(@NonNull List<ChatMessage> messages) {
        Map<String, MarketplaceOrderEvent.OrderState> states = MarketplaceOrderCodec.reduceOrders(messages);
        latestOrderState = MarketplaceOrderCodec.reduceLatestOrder(messages);
        syncOrdersToStore(states);
        refreshOrderUi();
    }

    private void syncOrdersToStore(@NonNull Map<String, MarketplaceOrderEvent.OrderState> states) {
        if (states.isEmpty() || currentPost == null) return;
        String storeUid = currentUid;
        if (storeUid == null || storeUid.trim().isEmpty()) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null) storeUid = user.getUid();
        }
        if (storeUid == null || storeUid.trim().isEmpty()) return;

        String photoUrl = !currentPost.getImageUris().isEmpty() ? currentPost.getImageUris().get(0) : "";
        String peerUid = activeRoom != null
                ? activeRoom.otherParticipantUid(storeUid)
                : (currentPost.getSellerUid() == null ? "" : currentPost.getSellerUid());
        P2pOrderRecord.Role role = isViewerSeller()
                ? P2pOrderRecord.Role.SELLER : P2pOrderRecord.Role.BUYER;

        for (MarketplaceOrderEvent.OrderState state : states.values()) {
            long ts = state.updatedAt > 0 ? state.updatedAt : System.currentTimeMillis();
            P2pOrderStore.upsert(this, storeUid, new P2pOrderRecord(
                    state.orderId,
                    currentRoomId == null ? "" : currentRoomId,
                    postId,
                    currentPost.getTitle(),
                    photoUrl,
                    currentPost.getImageResId(),
                    currentPost.getPostType(),
                    state.priceText,
                    state.deliveryMethod,
                    state.address,
                    state.note,
                    state.status,
                    role,
                    sellerName,
                    peerUid,
                    sellerPhone,
                    cloudConversation,
                    ts
            ));
        }
    }

    private void refreshOrderUi() {
        if (binding == null || currentPost == null) return;
        boolean seller = isViewerSeller();
        boolean eligible = isOfferEligibleListing() && !roomReadOnly
                && !(activeRoom != null && activeRoom.isSellerDeleted());
        boolean hasActiveOrder = latestOrderState != null && latestOrderState.status.isActive();

        boolean showMakeOfferPill = eligible && !seller && !hasActiveOrder;
        binding.btnChatMakeOffer.setVisibility(showMakeOfferPill ? View.VISIBLE : View.GONE);
        if (showMakeOfferPill) {
            binding.btnChatMakeOffer.setText(
                    currentPost.getPostType() == PostItem.PostType.TANG_DO ? "Xin nhận" : "Đặt mua");
        }

        if (latestOrderState == null || keyboardTyping) {
            binding.cardActiveOrderBanner.setVisibility(View.GONE);
            return;
        }

        binding.cardActiveOrderBanner.setVisibility(View.VISIBLE);
        ChatAdapter.applyStatusBadgeStyle(binding.tvBannerOrderStatus, latestOrderState.status);
        binding.tvBannerOrderCode.setText("#" + latestOrderState.orderId);
        String summary = latestOrderState.priceText.isEmpty()
                ? latestOrderState.deliveryMethod.getLabel()
                : latestOrderState.priceText + " · " + latestOrderState.deliveryMethod.getLabel();
        binding.tvBannerOrderSummary.setText(summary);

        final MarketplaceOrderEvent.OrderState state = latestOrderState;
        binding.btnBannerOrderAction.setVisibility(View.GONE);
        binding.btnBannerOrderAction.setOnClickListener(null);

        if (!roomReadOnly) {
            switch (state.status) {
                case PENDING:
                    if (seller) {
                        binding.btnBannerOrderAction.setText("Chốt đơn");
                        binding.btnBannerOrderAction.setVisibility(View.VISIBLE);
                        binding.btnBannerOrderAction.setOnClickListener(v -> {
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            orderActionListener.onAcceptOrder(state);
                        });
                    }
                    break;
                case ACCEPTED:
                    binding.btnBannerOrderAction.setText("Hoàn tất");
                    binding.btnBannerOrderAction.setVisibility(View.VISIBLE);
                    binding.btnBannerOrderAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onCompleteOrder(state);
                    });
                    break;
                case COMPLETED:
                    binding.btnBannerOrderAction.setText("Đánh giá");
                    binding.btnBannerOrderAction.setVisibility(View.VISIBLE);
                    binding.btnBannerOrderAction.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        orderActionListener.onRatePeer(state);
                    });
                    break;
                case DECLINED:
                case CANCELLED:
                    if (!seller && eligible) {
                        binding.btnBannerOrderAction.setText("Đặt lại");
                        binding.btnBannerOrderAction.setVisibility(View.VISIBLE);
                        binding.btnBannerOrderAction.setOnClickListener(v -> {
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            openMakeOfferSheet();
                        });
                    }
                    break;
            }
        }
    }

    private void openPeerProfileForRating() {
        String peerUid = activeRoom != null
                ? activeRoom.otherParticipantUid(currentUid)
                : (currentPost != null && currentPost.getSellerUid() != null ? currentPost.getSellerUid() : "");
        Intent intent = new Intent(this, UserProfileActivity.class);
        intent.putExtra("SELLER_NAME", sellerName);
        if (!sellerPhone.isEmpty()) intent.putExtra("SELLER_PHONE", sellerPhone);
        if (peerUid != null && !peerUid.trim().isEmpty()) intent.putExtra("SELLER_UID", peerUid.trim());
        startActivity(intent);
    }

    private void maybePromptMarkListingClosed(boolean completed) {
        if (!isViewerSeller() || currentPost == null || isFinishing() || isDestroyed()) return;
        String closedLabel = currentPost.getPostType() == PostItem.PostType.TANG_DO ? "Đã tặng" : "Đã bán";
        String title = completed
                ? "Đánh dấu tin \"" + closedLabel + "\"?"
                : "Bạn có muốn đóng tin đăng ngay không?";
        String msg = "Đánh dấu \"" + closedLabel + "\" giúp người khác biết món đồ đã có người nhận và tránh nhắn hỏi thêm.";
        trackDialog(LoopiDialogs.builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("Đánh dấu " + closedLabel, (d, w) -> {
                    if (cloudConversation) {
                        new MarketplaceListingRepository().updateStatus(postId, "SOLD")
                                .addOnSuccessListener(this, unused -> {
                                    if (!isFinishing() && !isDestroyed()) {
                                        Toast.makeText(ChatDetailActivity.this,
                                                "Đã cập nhật trạng thái tin: " + closedLabel, Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .addOnFailureListener(this, e -> {
                                    if (!isFinishing() && !isDestroyed()) {
                                        Toast.makeText(ChatDetailActivity.this,
                                                "Chưa thể cập nhật trạng thái tin lúc này.", Toast.LENGTH_SHORT).show();
                                    }
                                });
                    } else {
                        MockDataRepository.updatePostStatus(postId, closedLabel,
                                ContextCompat.getColor(this, R.color.fb_text_secondary));
                        Toast.makeText(this, "Đã cập nhật trạng thái tin: " + closedLabel, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Giữ nguyên tin", null)
                .show());
    }

    private void showCloudError(Exception error, Runnable retry) {
        if (binding == null || isFinishing() || isDestroyed()) return;
        if (connectionError != null) connectionError.dismiss();
        connectionError = Snackbar.make(binding.getRoot(), ChatRepository.errorMessage(error), Snackbar.LENGTH_INDEFINITE)
                .setAction("Thử lại", view -> retry.run());
        connectionError.show();
    }

    private void closeForSessionChange() {
        rejectedCloudState = true;
        if (binding != null) binding.getRoot().setVisibility(View.INVISIBLE);
        Toast.makeText(this, "Phiên đăng nhập đã thay đổi. Vui lòng mở lại cuộc trò chuyện.", Toast.LENGTH_LONG).show();
        finish();
    }

    private void trackDialog(@NonNull Dialog dialog) {
        if (activeDialog != null && activeDialog != dialog) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
        }
        activeDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (activeDialog == dialog) activeDialog = null;
        });
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private static PostItem readPostExtra(@NonNull Intent intent, @NonNull String key) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return intent.getSerializableExtra(key, PostItem.class);
        }
        Object raw = intent.getSerializableExtra(key);
        return raw instanceof PostItem ? (PostItem) raw : null;
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (cloudConversation && chatRepository != null && !rejectedCloudState) {
            sessionListener = auth -> { if (!sameCloudSession()) closeForSessionChange(); };
            FirebaseAuth.getInstance().addAuthStateListener(sessionListener);
            connectCloudRoom();
            observeSend();
        }
    }

    @Override protected void onStop() {
        started = false;
        openingRoom = false;
        observingSend = false;
        if (sessionListener != null) FirebaseAuth.getInstance().removeAuthStateListener(sessionListener);
        sessionListener = null;
        if (messagesRegistration != null) { messagesRegistration.remove(); messagesRegistration = null; }
        if (roomRegistration != null) { roomRegistration.remove(); roomRegistration = null; }
        if (connectionError != null) {
            connectionError.dismiss();
            connectionError = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (sessionListener != null) {
            FirebaseAuth.getInstance().removeAuthStateListener(sessionListener);
            sessionListener = null;
        }
        if (roomRegistration != null) { roomRegistration.remove(); roomRegistration = null; }
        if (messagesRegistration != null) {
            messagesRegistration.remove();
            messagesRegistration = null;
        }
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (connectionError != null) {
            connectionError.dismiss();
            connectionError = null;
        }
        if (binding != null) {
            binding.getRoot().removeCallbacks(openOfferSheetRunnable);
            if (scrollToLatestRunnable != null) {
                binding.rvChatMessages.removeCallbacks(scrollToLatestRunnable);
                scrollToLatestRunnable = null;
            }
            binding.etChatMessage.removeTextChangedListener(messageTextWatcher);
            binding.rvChatMessages.setAdapter(null);
            binding = null;
        }
        super.onDestroy();
    }
}
