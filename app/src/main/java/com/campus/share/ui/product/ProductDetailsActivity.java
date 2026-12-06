package com.campus.share.ui.product;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.SparseIntArray;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.auth.FirebaseAuthGateway;
import com.campus.share.ui.auth.LoginActivity;
import com.campus.share.ui.common.LoopiBottomSheets;
import com.campus.share.ui.common.LoopiDialogs;
import com.campus.share.ui.groups.GroupDetailActivity;
import com.campus.share.data.AdminModerationRepository;
import com.campus.share.data.MarketplaceListingRepository;
import com.campus.share.data.MockDataRepository;
import com.campus.share.data.PublicProfileRepository;
import com.campus.share.data.SocialCommunityRepository;
import com.campus.share.data.UgcModerationStore;
import com.campus.share.data.UserProfileRepository;
import com.campus.share.databinding.ActivityProductDetailsBinding;
import com.campus.share.databinding.SheetPostActionsBinding;
import com.campus.share.model.PostComment;
import com.campus.share.model.PostItem;
import com.campus.share.model.PublicProfile;
import com.campus.share.model.UserProfile;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.common.MarketplaceOrderBottomSheet;
import com.campus.share.ui.common.PostAdapter;
import com.campus.share.ui.post.CreatePostActivity;
import com.campus.share.ui.profile.UserProfileActivity;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.MarketplaceOrderCodec;
import com.campus.share.utils.UiSupport;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class ProductDetailsActivity extends AppCompatActivity {

    public static final String EXTRA_FOCUS_COMMENTS = "FOCUS_COMMENTS";

    private static final int COLOR_STATUS_CLOSED_FG = 0xFF57677D;
    private static final int COLOR_STATUS_CLOSED_BG = 0xFFEDF1F6;
    private static final int COLOR_STATUS_LOST_FG = 0xFFA34621;
    private static final int COLOR_STATUS_LOST_BG = 0xFFFFF0E8;
    private static final int COLOR_STATUS_FOUND_FG = 0xFF245A8D;
    private static final int COLOR_STATUS_FOUND_BG = 0xFFEAF4FF;
    private static final int COLOR_STATUS_GIVEAWAY_FG = 0xFF176A56;
    private static final int COLOR_STATUS_GIVEAWAY_BG = 0xFFE6F4ED;
    private static final int COLOR_STATUS_EXCHANGE_FG = 0xFF5E35B1;
    private static final int COLOR_STATUS_EXCHANGE_BG = 0xFFF3E8FF;
    private static final int COLOR_BADGE_RATING_BG = 0xFFFFF4DB;
    private static final int COLOR_BADGE_RATING_FG = 0xFF9A6700;

    private ActivityProductDetailsBinding binding;
    private PostItem currentPost;
    private String contactPhone = "0987654321";
    private String contactName = "Nguyễn Văn An";
    private String locationQuery = "Cầu Giấy, Hà Nội";
    private int currentPhotoIdx = 0;
    private PostAdapter similarAdapter;
    private PostCommentAdapter commentAdapter;
    private SocialCommunityRepository socialRepository;
    private ListenerRegistration commentsRegistration;
    private BottomSheetDialog postActionsDialog;
    private Dialog activeDialog;
    private final SparseIntArray illustrationCornerColors = new SparseIntArray();
    private final Runnable focusCommentsRunnable = () -> scrollToCommentsSection(true);
    private final Runnable scrollAfterCommentRunnable = () -> scrollToCommentsSection(false);
    private final Runnable focusCommentInputRunnable = () -> {
        if (binding == null || isFinishing() || isDestroyed()) return;
        binding.etPostCommentInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(binding.etPostCommentInput, InputMethodManager.SHOW_IMPLICIT);
        }
    };
    private final TextWatcher commentTextWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            updateCommentComposerState();
        }
        @Override public void afterTextChanged(Editable s) {}
    };
    private boolean isPlatformAdminViewer;
    private boolean isGroupAdminViewer;
    private boolean commentSubmitting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityProductDetailsBinding.inflate(getLayoutInflater());
        binding.productPhotoFrame.setClipToOutline(true);
        setContentView(binding.getRoot());

        float density = getResources().getDisplayMetrics().density;
        int toolbarSidePad = Math.round(8 * density);
        int bottomSidePad = Math.round(12 * density);
        int bottomVertPad = Math.round(10 * density);
        int scrollBottomPad = Math.round(24 * density);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.detailToolbar.setPadding(toolbarSidePad, insets.top, toolbarSidePad, 0);
            if (binding.detailBottomBar.getVisibility() == View.VISIBLE) {
                binding.detailBottomBar.setPadding(bottomSidePad, bottomVertPad,
                        bottomSidePad, insets.bottom + bottomVertPad);
                binding.detailScrollContent.setPadding(0, 0, 0, scrollBottomPad);
            } else {
                binding.detailScrollContent.setPadding(0, 0, 0, insets.bottom + scrollBottomPad);
            }
            return windowInsets;
        });

        MockDataRepository.init(this);
        currentPost = readPostExtra(getIntent(), "POST_ITEM");
        if (currentPost == null) {
            trackDialog(LoopiDialogs.builder(this).setTitle("Không tìm thấy tin đăng")
                    .setMessage("Tin đăng không còn khả dụng. Vui lòng quay lại và chọn tin khác.")
                    .setPositiveButton("Quay lại", (dialog, which) -> finish())
                    .setOnCancelListener(dialog -> finish()).show());
            return;
        }
        if (savedInstanceState != null) currentPhotoIdx = savedInstanceState.getInt("photo_index", 0);
        int photoHeight = Math.max(280, Math.min(300,
                Math.round(getResources().getConfiguration().screenWidthDp * 0.72f)));
        binding.productPhotoFrame.getLayoutParams().height = Math.round(photoHeight * density);
        if (currentPost != null) {
            MockDataRepository.recordPostView(currentPost.getId());
            currentPost.incrementViewCount();

            renderMainPhoto(currentPhotoIdx);
            binding.tvProductDetailTitle.setText(currentPost.getTitle());
            String subtitle = "Khu vực: " + currentPost.getLocation();
            if (!currentPost.isCloudBacked()) {
                subtitle += String.format(Locale.getDefault(), " • Cách bạn %.1f km",
                        currentPost.getDistanceKm());
            }
            binding.tvProductDetailSubtitle.setText(subtitle);
            binding.tvDetailPrice.setText(PostAdapter.formatCardPrice(currentPost));

            if (currentPost.getOldPrice() != null && !currentPost.getOldPrice().isEmpty()) {
                binding.tvDetailOldPrice.setVisibility(View.VISIBLE);
                binding.tvDetailOldPrice.setText(currentPost.getOldPrice());
                binding.tvDetailOldPrice.setPaintFlags(
                        binding.tvDetailOldPrice.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            } else {
                binding.tvDetailOldPrice.setVisibility(View.GONE);
            }

            binding.tvDetailDescription.setText(currentPost.getDescription());
            renderStatus();
            applyPillarContextLabels();
            binding.tvPostTimeBadge.setText(
                    currentPost.getTimeAgo() + " • " + currentPost.getViewCount() + " lượt xem");

            contactName = currentPost.getContactName();
            contactPhone = currentPost.getContactPhone();
            locationQuery = currentPost.getLocation();

            binding.tvContactPersonLabel.setText(contactName);
            renderSellerAvatar();
            renderSellerBadge();
            updateContactActions();

            // Giai đoạn 14: Kiểm tra đối chiếu Đồ Thất Lạc thông minh 2 chiều (chỉ áp dụng nội bộ cùng nguồn)
            PostItem smartMatch = currentPost.isCloudBacked()
                    ? null : MockDataRepository.findSmartCounterpartPost(currentPost);
            if (smartMatch != null) {
                bindSmartMatchBanner(smartMatch);
            } else {
                binding.cardSmartMatchBanner.setVisibility(View.GONE);
            }

            updateSaveButtonState();
        }

        binding.btnBackProduct.setOnClickListener(v -> finish());
        binding.btnTopCart.setOnClickListener(v -> toggleSavePost());
        binding.btnSharePost.setOnClickListener(v -> shareCurrentPost());
        binding.btnDetailMore.setOnClickListener(v -> showPostActionsSheet());

        // Chuyển ảnh tiếp theo trên Slider (hỗ trợ cả danh sách ảnh thật từ máy và vuốt ngang kiểu Facebook Marketplace)
        binding.btnNextImage.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            renderMainPhoto(currentPhotoIdx + 1);
        });
        binding.btnPreviousImage.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            renderMainPhoto(currentPhotoIdx - 1);
        });
        setupGallerySwipeGesture();

        // 1. Nút Gọi điện trực tiếp (Intent.ACTION_DIAL)
        binding.btnGoToCart.setOnClickListener(v -> {
            Intent dialIntent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + contactPhone));
            try { startActivity(dialIntent); } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Thiết bị chưa có ứng dụng gọi điện. Số liên hệ: " + contactPhone, Toast.LENGTH_LONG).show();
            }
        });

        // 2. Nút Nhắn tin: Yêu cầu đăng nhập trước khi nhắn tin trực tiếp với người đăng
        binding.btnBuyNow.setOnClickListener(v -> {
            if (!LoopiDialogs.requireSignIn(this,
                    "Đăng nhập để nhắn tin",
                    "Đăng nhập tài khoản Loopi để trò chuyện trực tiếp với người đăng tin.")) {
                return;
            }
            String uid = currentFirebaseUid();
            if (currentPost != null && currentPost.isCloudBacked() && uid.equals(currentPost.getSellerUid())) {
                updateContactActions();
                return;
            }
            Intent chatIntent = new Intent(this, ChatDetailActivity.class);
            if (currentPost != null) {
                chatIntent.putExtra("POST_ITEM", currentPost);
            }
            startActivity(chatIntent);
        });

        // 2b. Nút Đặt mua / Xin nhận (luồng chốt đơn P2P kiểu Facebook Marketplace)
        binding.btnMakeOffer.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (currentPost == null) return;
            boolean isGiveaway = currentPost.getPostType() == PostItem.PostType.TANG_DO;
            if (!LoopiDialogs.requireSignIn(this,
                    isGiveaway ? "Đăng nhập để xin nhận" : "Đăng nhập để đặt mua",
                    isGiveaway
                            ? "Đăng nhập tài khoản Loopi để gửi yêu cầu xin nhận và hẹn giao trực tiếp với người tặng."
                            : "Đăng nhập tài khoản Loopi để gửi đề nghị đặt mua và theo dõi đơn hàng cùng người bán.")) {
                return;
            }
            String uid = currentFirebaseUid();
            if (currentPost.isCloudBacked() && uid.equals(currentPost.getSellerUid())) {
                updateContactActions();
                return;
            }
            trackDialog(MarketplaceOrderBottomSheet.show(this, currentPost, event -> {
                Intent chatIntent = new Intent(this, ChatDetailActivity.class);
                chatIntent.putExtra("POST_ITEM", currentPost);
                chatIntent.putExtra(ChatDetailActivity.EXTRA_PENDING_ORDER_PAYLOAD,
                        MarketplaceOrderCodec.encode(event));
                startActivity(chatIntent);
            }));
        });

        // 3. Bấm vào thẻ Người đăng -> Mở Tường cá nhân công khai
        binding.cardSellerContactBanner.setOnClickListener(v -> openSellerWall());

        // 4. Bấm vào dòng khu vực -> Mở bản đồ vị trí
        binding.layoutDetailLocationRow.setOnClickListener(v -> openLocationMap());

        // Danh sách tin tương tự 2 cột
        binding.rvSimilarProducts.setLayoutManager(new GridLayoutManager(this, UiSupport.listingColumns(this)));
        List<PostItem> similar = new ArrayList<>();
        if (!currentPost.isCloudBacked()) {
            for (PostItem post : MockDataRepository.getAllPosts()) {
                if (!post.getId().equals(currentPost.getId())
                        && post.getPostType() == currentPost.getPostType()
                        && !UgcModerationStore.isPostHidden(this, post)) {
                    similar.add(post);
                }
            }
        }
        binding.tvSimilarCount.setText(currentPost.isCloudBacked()
                ? "Đang tải tin đăng liên quan…"
                : (similar.isEmpty() ? "Chưa có tin khác trong chuyên mục này." : similar.size() + " tin đăng liên quan"));
        similarAdapter = new PostAdapter(
                similar,
                post -> {
                    Intent intent = new Intent(this, ProductDetailsActivity.class);
                    intent.putExtra("POST_ITEM", post);
                    startActivity(intent);
                });
        binding.rvSimilarProducts.setAdapter(similarAdapter);
        if (currentPost.isCloudBacked()) {
            loadCloudSimilarAndSmartMatch();
        }
        setupSocialLikesAndComments();
    }

    private void setupSocialLikesAndComments() {
        socialRepository = new SocialCommunityRepository();
        if (currentPost.hasGroup()) {
            binding.tvDetailGroupBadge.setVisibility(View.VISIBLE);
            binding.tvDetailGroupBadge.setText(currentPost.getGroupName());
            binding.tvDetailGroupBadge.setOnClickListener(v ->
                    openGroupDetail(currentPost.getGroupId(), currentPost.getGroupName()));
        } else {
            binding.tvDetailGroupBadge.setVisibility(View.GONE);
        }

        renderLikeButton();
        if (currentPost.isCloudBacked()) {
            socialRepository.loadLikedPostIds(Collections.singletonList(currentPost))
                    .addOnSuccessListener(this, liked -> {
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        currentPost.setLikedByMe(liked.contains(currentPost.getId()));
                        renderLikeButton();
                    });
        }

        binding.btnDetailLike.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            if (currentPost.isCloudBacked() && currentFirebaseUid().isEmpty()) {
                promptSignInForSocial("Đăng nhập để thả tim",
                        "Hãy đăng nhập tài khoản Loopi để thả tim bài viết.");
                return;
            }
            socialRepository.toggleLike(currentPost).addOnSuccessListener(this, updated -> {
                if (binding != null && !isFinishing() && !isDestroyed()) renderLikeButton();
            });
        });

        commentAdapter = new PostCommentAdapter(new PostCommentAdapter.Listener() {
            @Override
            public void onOpenAuthor(PostComment comment) {
                Intent intent = new Intent(ProductDetailsActivity.this, UserProfileActivity.class);
                intent.putExtra("SELLER_NAME", comment.getAuthorName());
                intent.putExtra("SELLER_UID", comment.getAuthorUid());
                startActivity(intent);
            }

            @Override
            public void onDeleteComment(PostComment comment) {
                if (isFinishing() || isDestroyed()) return;
                trackDialog(LoopiDialogs.destructive(ProductDetailsActivity.this)
                        .setTitle("Xóa bình luận?")
                        .setMessage("Bình luận này sẽ bị xóa khỏi bài viết.")
                        .setPositiveButton("Xóa", (d, w) ->
                                socialRepository.deleteComment(currentPost.getId(), comment.getId())
                                        .addOnFailureListener(ProductDetailsActivity.this, err -> {
                                            if (!isFinishing() && !isDestroyed()) {
                                                Toast.makeText(ProductDetailsActivity.this,
                                                        "Không thể xóa bình luận.", Toast.LENGTH_SHORT).show();
                                            }
                                        }))
                        .setNegativeButton("Hủy", null)
                        .show());
            }

            @Override
            public void onReportComment(PostComment comment) {
                showReportCommentDialog(comment);
            }
        });
        binding.rvPostComments.setLayoutManager(new LinearLayoutManager(this));
        binding.rvPostComments.setAdapter(commentAdapter);
        refreshCommentViewerRole();
        renderCommentsLockState();

        if (currentPost.isCloudBacked()) {
            binding.dividerBeforeComments.setVisibility(View.VISIBLE);
            commentsRegistration = socialRepository.listenComments(currentPost.getId(), comments -> {
                if (binding == null || isFinishing() || isDestroyed()) return;
                currentPost.setCommentCount(comments.size());
                commentAdapter.submitList(comments);
                binding.tvDetailCommentsHeader.setText("Bình luận (" + comments.size() + ")");
                binding.tvEmptyCommentsHint.setVisibility(comments.isEmpty() ? View.VISIBLE : View.GONE);
            });
            socialRepository.loadListingCommentsLocked(currentPost.getId())
                    .addOnSuccessListener(this, locked -> {
                        if (binding == null || currentPost == null || isFinishing() || isDestroyed()) return;
                        currentPost.setCommentsLocked(Boolean.TRUE.equals(locked));
                        renderCommentsLockState();
                    });
        } else {
            binding.cardSocialEngagement.setVisibility(View.GONE);
            binding.dividerBeforeComments.setVisibility(View.GONE);
        }

        binding.btnToggleCommentsLock.setOnClickListener(v -> toggleCommentsLock());
        binding.btnSendPostComment.setOnClickListener(v -> submitNewComment());
        binding.etPostCommentInput.addTextChangedListener(commentTextWatcher);
        binding.etPostCommentInput.setOnEditorActionListener((v, actionId, ev) -> {
            boolean enterKey = ev != null
                    && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && ev.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEND
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || enterKey) {
                submitNewComment();
                return true;
            }
            return false;
        });
        updateCommentComposerState();

        if (getIntent().getBooleanExtra(EXTRA_FOCUS_COMMENTS, false) && currentPost.isCloudBacked()) {
            binding.detailScroll.postDelayed(focusCommentsRunnable, 220);
        }
    }

    private boolean isPostOwnerViewer() {
        String uid = currentFirebaseUid();
        return currentPost != null && !uid.isEmpty() && uid.equals(currentPost.getSellerUid());
    }

    private boolean canModerateComments() {
        return isPostOwnerViewer() || isGroupAdminViewer || isPlatformAdminViewer;
    }

    private void applyCommentViewerPermissions() {
        String uid = currentFirebaseUid();
        if (commentAdapter != null) {
            commentAdapter.setViewerContext(uid, canModerateComments());
        }
        renderCommentsLockState();
    }

    private void renderCommentsLockState() {
        if (binding == null || currentPost == null) return;
        boolean locked = currentPost.isCommentsLocked();
        boolean canManageLock = currentPost.isCloudBacked() && (isPostOwnerViewer() || isGroupAdminViewer);
        binding.btnToggleCommentsLock.setVisibility(canManageLock ? View.VISIBLE : View.GONE);
        binding.btnToggleCommentsLock.setText(locked ? "Mở khóa BL" : "Khóa BL");
        binding.tvCommentsLockedNotice.setVisibility(locked ? View.VISIBLE : View.GONE);
        binding.layoutCommentInputRow.setVisibility(locked ? View.GONE : View.VISIBLE);
        updateCommentComposerState();
    }

    private void toggleCommentsLock() {
        if (currentPost == null || !currentPost.isCloudBacked()) return;
        if (!isPostOwnerViewer() && !isGroupAdminViewer) return;
        boolean nextLocked = !currentPost.isCommentsLocked();
        String title = nextLocked ? "Khóa bình luận bài viết?" : "Mở lại bình luận?";
        String msg = nextLocked
                ? "Mọi người vẫn xem được bình luận cũ nhưng không thể viết bình luận mới."
                : "Thành viên có thể tiếp tục đặt câu hỏi hoặc bình luận công khai.";
        trackDialog(LoopiDialogs.builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton("Hủy", null)
                .setPositiveButton(nextLocked ? "Khóa" : "Mở lại", (d, w) -> {
                    if (binding == null) return;
                    binding.btnToggleCommentsLock.setEnabled(false);
                    socialRepository.setCommentsLocked(currentPost.getId(), nextLocked)
                            .addOnSuccessListener(this, updated -> {
                                if (binding == null || currentPost == null || isFinishing() || isDestroyed()) return;
                                binding.btnToggleCommentsLock.setEnabled(true);
                                currentPost.setCommentsLocked(Boolean.TRUE.equals(updated));
                                renderCommentsLockState();
                                Toast.makeText(this,
                                        Boolean.TRUE.equals(updated)
                                                ? "Đã khóa bình luận cho bài viết."
                                                : "Đã mở lại bình luận.",
                                        Toast.LENGTH_SHORT).show();
                            })
                            .addOnFailureListener(this, err -> {
                                if (binding == null || isFinishing() || isDestroyed()) return;
                                binding.btnToggleCommentsLock.setEnabled(true);
                                Toast.makeText(this,
                                        "Không thể thay đổi trạng thái bình luận.",
                                        Toast.LENGTH_SHORT).show();
                            });
                })
                .show());
    }

    private void refreshCommentViewerRole() {
        if (commentAdapter == null) return;
        String uid = currentFirebaseUid();
        applyCommentViewerPermissions();
        if (!uid.isEmpty()) {
            new AdminModerationRepository().isCurrentUserAdmin(false)
                    .addOnSuccessListener(this, isAdmin -> {
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        isPlatformAdminViewer = Boolean.TRUE.equals(isAdmin);
                        applyCommentViewerPermissions();
                    });
            if (currentPost != null && currentPost.hasGroup()) {
                socialRepository.loadGroupOwnerUid(currentPost.getGroupId())
                        .addOnSuccessListener(this, ownerUid -> {
                            if (binding == null || isFinishing() || isDestroyed()) return;
                            isGroupAdminViewer = ownerUid != null && !ownerUid.isEmpty() && uid.equals(ownerUid);
                            applyCommentViewerPermissions();
                        });
            }
        }
    }

    private void renderLikeButton() {
        if (binding == null || currentPost == null) return;
        boolean liked = currentPost.isLikedByMe();
        binding.btnDetailLike.setSelected(liked);
        binding.ivDetailLikeIcon.setImageResource(liked ? R.drawable.cs_ic_heart_filled : R.drawable.cs_ic_heart);
        int color = getColor(liked ? R.color.loopi_primary : R.color.fb_text_secondary);
        binding.ivDetailLikeIcon.setColorFilter(color);
        binding.tvDetailLikeLabel.setTextColor(color);
        binding.tvDetailLikeLabel.setText((liked ? "Đã thích" : "Thích") + " (" + currentPost.getLikeCount() + ")");
    }

    private void updateCommentComposerState() {
        if (binding == null || currentPost == null) return;
        boolean signedIn = !currentFirebaseUid().isEmpty();
        boolean locked = currentPost.isCommentsLocked();
        CharSequence rawText = binding.etPostCommentInput.getText();
        boolean hasText = rawText != null && !rawText.toString().trim().isEmpty();

        if (!signedIn) {
            binding.etPostCommentInput.setFocusable(false);
            binding.etPostCommentInput.setFocusableInTouchMode(false);
            binding.etPostCommentInput.setCursorVisible(false);
            binding.etPostCommentInput.setHint("Đăng nhập để viết bình luận…");
            binding.etPostCommentInput.setOnClickListener(v ->
                    promptSignInForSocial("Đăng nhập để bình luận",
                            "Hãy đăng nhập tài khoản Loopi để bình luận công khai dưới bài viết."));
            binding.btnSendPostComment.setEnabled(!locked);
            binding.btnSendPostComment.setSelected(false);
            binding.btnSendPostComment.setAlpha(0.75f);
            ImageViewCompat.setImageTintList(binding.btnSendPostComment,
                    ColorStateList.valueOf(getColor(R.color.fb_text_secondary)));
        } else {
            binding.etPostCommentInput.setFocusable(true);
            binding.etPostCommentInput.setFocusableInTouchMode(true);
            binding.etPostCommentInput.setCursorVisible(true);
            binding.etPostCommentInput.setHint("Viết bình luận công khai…");
            binding.etPostCommentInput.setOnClickListener(null);
            boolean canSend = !locked && !commentSubmitting && hasText;
            binding.btnSendPostComment.setEnabled(canSend);
            binding.btnSendPostComment.setSelected(canSend);
            binding.btnSendPostComment.setAlpha(canSend ? 1.0f : 0.75f);
            ImageViewCompat.setImageTintList(binding.btnSendPostComment,
                    ColorStateList.valueOf(getColor(canSend ? R.color.white : R.color.fb_text_secondary)));
        }
    }

    private void scrollToCommentsSection(boolean focusInput) {
        if (binding == null || currentPost == null || !currentPost.isCloudBacked()
                || isFinishing() || isDestroyed()) return;
        if (binding.cardSocialEngagement.getVisibility() != View.VISIBLE) return;
        binding.detailScroll.post(() -> {
            if (binding == null || isFinishing() || isDestroyed()) return;
            float density = getResources().getDisplayMetrics().density;
            int cardTop = Math.max(0, binding.cardSocialEngagement.getTop() - Math.round(8 * density));
            int cardBottom = binding.cardSocialEngagement.getBottom();
            int viewportHeight = binding.detailScroll.getHeight();
            int targetY = (viewportHeight > 0 && (cardBottom - cardTop) > viewportHeight)
                    ? Math.max(cardTop, cardBottom - viewportHeight + Math.round(16 * density))
                    : cardTop;
            binding.detailScroll.smoothScrollTo(0, targetY);
            if (focusInput && !currentPost.isCommentsLocked()
                    && !currentFirebaseUid().isEmpty()
                    && binding.layoutCommentInputRow.getVisibility() == View.VISIBLE) {
                binding.etPostCommentInput.removeCallbacks(focusCommentInputRunnable);
                binding.etPostCommentInput.postDelayed(focusCommentInputRunnable, 160);
            }
        });
    }

    private void hideCommentKeyboard() {
        if (binding == null) return;
        binding.etPostCommentInput.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etPostCommentInput.getWindowToken(), 0);
        }
    }

    private void submitNewComment() {
        if (currentPost == null || !currentPost.isCloudBacked()) return;
        if (currentPost.isCommentsLocked()) {
            Toast.makeText(this, "Bình luận đã bị khóa cho bài viết này.", Toast.LENGTH_SHORT).show();
            return;
        }
        String uid = currentFirebaseUid();
        if (uid.isEmpty()) {
            promptSignInForSocial("Đăng nhập để bình luận",
                    "Hãy đăng nhập tài khoản Loopi để bình luận công khai dưới bài viết.");
            return;
        }
        if (commentSubmitting) return;
        String text = binding.etPostCommentInput.getText().toString().trim();
        if (text.isEmpty()) return;
        binding.btnSendPostComment.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        commentSubmitting = true;
        updateCommentComposerState();
        new UserProfileRepository().load(uid).addOnCompleteListener(this, profTask -> {
            if (binding == null || isFinishing() || isDestroyed()) {
                commentSubmitting = false;
                return;
            }
            UserProfile p = profTask.isSuccessful() ? profTask.getResult() : null;
            FirebaseUser u = new FirebaseAuthGateway(this).getCurrentUser();
            String author = p != null && !p.getDisplayName().trim().isEmpty()
                    ? p.getDisplayName().trim()
                    : (u != null && u.getDisplayName() != null && !u.getDisplayName().trim().isEmpty()
                            ? u.getDisplayName().trim() : "Thành viên Loopi");
            socialRepository.addComment(currentPost.getId(), author, text)
                    .addOnSuccessListener(this, ignored -> {
                        commentSubmitting = false;
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        binding.etPostCommentInput.setText("");
                        hideCommentKeyboard();
                        updateCommentComposerState();
                        binding.detailScroll.removeCallbacks(scrollAfterCommentRunnable);
                        binding.detailScroll.postDelayed(scrollAfterCommentRunnable, 160);
                    })
                    .addOnFailureListener(this, err -> {
                        commentSubmitting = false;
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        updateCommentComposerState();
                        String msg = (err instanceof IllegalArgumentException
                                && err.getMessage() != null && !err.getMessage().trim().isEmpty())
                                ? err.getMessage().trim()
                                : "Chưa thể gửi bình luận. Vui lòng thử lại.";
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    });
        });
    }

    private void promptSignInForSocial(String title, String message) {
        if (isFinishing() || isDestroyed()) return;
        trackDialog(LoopiDialogs.builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Đăng nhập", (d, w) ->
                        startActivity(new Intent(this, LoginActivity.class)))
                .setNegativeButton("Để sau", null)
                .show());
    }

    private void loadCloudSimilarAndSmartMatch() {
        new MarketplaceListingRepository().loadActiveListings(false)
                .addOnSuccessListener(this, remote -> {
                    if (binding == null || currentPost == null || isFinishing() || isDestroyed()) return;
                    List<PostItem> similar = new ArrayList<>();
                    PostItem counterpart = null;
                    boolean wantCounterpart = currentPost.getPostType() == PostItem.PostType.THAT_LAC
                            || currentPost.getPostType() == PostItem.PostType.NHAT_DUOC;
                    PostItem.PostType opposite = currentPost.getPostType() == PostItem.PostType.THAT_LAC
                            ? PostItem.PostType.NHAT_DUOC : PostItem.PostType.THAT_LAC;
                    for (PostItem post : remote) {
                        if (post == null || post.getId().equals(currentPost.getId())
                                || !post.isGroupApprovedForPublicFeed()
                                || UgcModerationStore.isPostHidden(this, post)) continue;
                        if (post.getPostType() == currentPost.getPostType()
                                || (wantCounterpart && post.getPostType() == opposite)) {
                            similar.add(post);
                        }
                        if (wantCounterpart && counterpart == null && post.getPostType() == opposite) {
                            counterpart = post;
                        }
                    }
                    similarAdapter.updateList(similar);
                    binding.tvSimilarCount.setText(similar.isEmpty()
                            ? "Chưa có tin khác trong chuyên mục này."
                            : similar.size() + " tin đăng liên quan");
                    if (counterpart != null) {
                        bindSmartMatchBanner(counterpart);
                    }
                })
                .addOnFailureListener(this, ignored -> {
                    if (binding == null || isFinishing() || isDestroyed()) return;
                    binding.tvSimilarCount.setText("Chưa có tin khác trong chuyên mục này.");
                });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupGallerySwipeGesture() {
        float density = getResources().getDisplayMetrics().density;
        int swipeThresholdPx = Math.round(44 * density);
        int swipeVelocityPx = Math.round(280 * density);
        int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();

        GestureDetector gestureDetector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        return true;
                    }

                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2,
                                           float velocityX, float velocityY) {
                        if (e1 == null || e2 == null || currentPost == null) return false;
                        List<String> uris = currentPost.getImageUris();
                        if (uris == null || uris.size() <= 1) return false;
                        float diffX = e2.getX() - e1.getX();
                        float diffY = e2.getY() - e1.getY();
                        if (Math.abs(diffX) > Math.abs(diffY)
                                && Math.abs(diffX) > swipeThresholdPx
                                && Math.abs(velocityX) > swipeVelocityPx) {
                            binding.ivMainProduct.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            renderMainPhoto(diffX < 0 ? currentPhotoIdx + 1 : currentPhotoIdx - 1);
                            return true;
                        }
                        return false;
                    }
                });

        final float[] downPoint = new float[2];
        final boolean[] draggingHorizontally = new boolean[1];
        binding.ivMainProduct.setOnTouchListener((v, event) -> {
            List<String> uris = currentPost == null ? null : currentPost.getImageUris();
            if (uris == null || uris.size() <= 1) return false;

            boolean handledByFling = gestureDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downPoint[0] = event.getX();
                    downPoint[1] = event.getY();
                    draggingHorizontally[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getX() - downPoint[0];
                    float dy = event.getY() - downPoint[1];
                    if (!draggingHorizontally[0]
                            && Math.abs(dx) > touchSlop
                            && Math.abs(dx) > Math.abs(dy)) {
                        draggingHorizontally[0] = true;
                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    }
                    return draggingHorizontally[0] || handledByFling;
                }
                case MotionEvent.ACTION_UP: {
                    if (v.getParent() != null) {
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (!handledByFling && draggingHorizontally[0]) {
                        float dx = event.getX() - downPoint[0];
                        if (Math.abs(dx) > swipeThresholdPx) {
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                            renderMainPhoto(dx < 0 ? currentPhotoIdx + 1 : currentPhotoIdx - 1);
                            draggingHorizontally[0] = false;
                            return true;
                        }
                    }
                    draggingHorizontally[0] = false;
                    return handledByFling;
                }
                case MotionEvent.ACTION_CANCEL:
                    if (v.getParent() != null) {
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    draggingHorizontally[0] = false;
                    return false;
                default:
                    return handledByFling;
            }
        });
    }

    private void renderMainPhoto(int index) {
        if (currentPost == null) return;
        List<String> uris = currentPost.getImageUris();
        int count = uris == null || uris.isEmpty() ? 1 : uris.size();
        int pos = Math.floorMod(index, count);
        currentPhotoIdx = pos;
        String positionLabel = (pos + 1) + " / " + count;
        int galleryControlsVisibility = count > 1 ? View.VISIBLE : View.GONE;
        binding.tvPhotoCounter.setText(positionLabel);
        binding.tvPhotoCounter.setVisibility(galleryControlsVisibility);
        binding.viewPhotoBottomScrim.setVisibility(galleryControlsVisibility);
        binding.layoutPhotoDots.setVisibility(galleryControlsVisibility);
        binding.btnNextImage.setVisibility(galleryControlsVisibility);
        binding.btnPreviousImage.setVisibility(galleryControlsVisibility);
        if (count > 1) {
            renderPhotoIndicatorDots(pos, count);
        } else {
            binding.layoutPhotoDots.removeAllViews();
        }
        binding.ivMainProduct.setContentDescription(
                (count > 1 ? "Ảnh " + positionLabel : "Ảnh") + ": " + currentPost.getTitle());
        if (uris != null && !uris.isEmpty()) {
            binding.ivMainProduct.setBackgroundResource(R.color.fb_surface_gray);
            binding.ivMainProduct.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Glide.with(this).load(Uri.parse(uris.get(pos)))
                    .placeholder(currentPost.getImageResId()).error(currentPost.getImageResId())
                    .centerCrop().into(binding.ivMainProduct);
        } else {
            int resId = currentPost.getImageResId();
            binding.ivMainProduct.setScaleType(ImageView.ScaleType.FIT_CENTER);
            binding.ivMainProduct.setBackgroundColor(sampleIllustrationCornerColor(resId));
            binding.ivMainProduct.setImageResource(resId);
        }
    }

    private void renderPhotoIndicatorDots(int activeIndex, int totalCount) {
        if (binding == null) return;
        binding.layoutPhotoDots.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int visibleDots = Math.min(totalCount, 8);
        int activeDot = totalCount <= 8
                ? activeIndex
                : Math.min(visibleDots - 1, Math.round((activeIndex * (visibleDots - 1f)) / (totalCount - 1f)));
        int dotHeight = Math.round(6 * density);
        int activeWidth = Math.round(18 * density);
        int inactiveWidth = Math.round(6 * density);
        int marginH = Math.round(3 * density);

        for (int i = 0; i < visibleDots; i++) {
            View dot = new View(this);
            boolean active = (i == activeDot);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    active ? activeWidth : inactiveWidth, dotHeight);
            params.setMargins(marginH, 0, marginH, 0);
            dot.setLayoutParams(params);
            dot.setBackgroundResource(active
                    ? R.drawable.bg_fb_detail_dot_active
                    : R.drawable.bg_fb_detail_dot_inactive);
            if (totalCount <= 8) {
                final int targetIdx = i;
                dot.setOnClickListener(v -> {
                    if (currentPhotoIdx != targetIdx) {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        renderMainPhoto(targetIdx);
                    }
                });
            }
            binding.layoutPhotoDots.addView(dot);
        }
    }

    private int sampleIllustrationCornerColor(int resId) {
        int fallback = getColor(R.color.fb_surface_gray);
        if (resId == 0) return fallback;
        int cachedIndex = illustrationCornerColors.indexOfKey(resId);
        if (cachedIndex >= 0) return illustrationCornerColors.valueAt(cachedIndex);
        Drawable drawable = AppCompatResources.getDrawable(this, resId);
        if (drawable == null) return fallback;
        Drawable copy = drawable.mutate();
        Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            copy.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            copy.draw(canvas);
            int sampled = ColorUtils.compositeColors(bitmap.getPixel(0, 0), fallback);
            illustrationCornerColors.put(resId, sampled);
            return sampled;
        } finally {
            bitmap.recycle();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("photo_index", currentPhotoIdx);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null && currentPost != null) {
            updateSaveButtonState();
            binding.tvContactPersonLabel.setText(contactName);
            renderSellerAvatar();
            renderSellerBadge();
            updateContactActions();
            refreshCommentViewerRole();
            updateCommentComposerState();
            if (similarAdapter != null && similarAdapter.getItemCount() > 0) {
                similarAdapter.notifyItemRangeChanged(0, similarAdapter.getItemCount(), Boolean.TRUE);
            }
        }
    }

    private String currentFirebaseUid() {
        FirebaseUser user = new FirebaseAuthGateway(this).getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private static boolean isListingClosed(PostItem post) {
        if (post == null) return true;
        String normalized = ListingText.normalize(post.getStatusTag());
        return normalized.contains("da ") || normalized.contains("dong");
    }

    private void updateContactActions() {
        if (binding == null || currentPost == null) return;
        String currentUid = currentFirebaseUid();
        String sellerUid = currentPost.getSellerUid() == null ? "" : currentPost.getSellerUid().trim();
        boolean ownedByViewer = currentPost.isOwnedByCurrentUser()
                || (!currentUid.isEmpty() && currentUid.equals(sellerUid));
        boolean hasPublicPhone = !currentPost.isCloudBacked()
                && contactPhone != null && !contactPhone.trim().isEmpty();

        if (currentPost.isCloudBacked()) {
            binding.tvContactPhoneDisplay.setVisibility(View.VISIBLE);
            binding.tvContactPhoneDisplay.setText("Xem trang cá nhân & các bài đã đăng");
            binding.ivSellerChevron.setVisibility(View.VISIBLE);
            binding.cardSellerContactBanner.setClickable(true);
            binding.cardSellerContactBanner.setFocusable(true);
        } else {
            binding.tvContactPhoneDisplay.setVisibility(hasPublicPhone ? View.VISIBLE : View.GONE);
            if (hasPublicPhone) {
                binding.tvContactPhoneDisplay.setText("Liên hệ: " + contactPhone);
            }
            binding.ivSellerChevron.setVisibility(View.VISIBLE);
            binding.cardSellerContactBanner.setClickable(true);
            binding.cardSellerContactBanner.setFocusable(true);
        }

        boolean canCall = hasPublicPhone;
        boolean canChat = currentPost.isCloudBacked()
                ? (!sellerUid.isEmpty() && !ownedByViewer && !isListingClosed(currentPost))
                : true;
        PostItem.PostType postType = currentPost.getPostType();
        boolean canMakeOffer = canChat
                && !ownedByViewer
                && !isListingClosed(currentPost)
                && (postType == PostItem.PostType.DO_CU || postType == PostItem.PostType.TANG_DO);

        binding.btnGoToCart.setVisibility(canCall ? View.VISIBLE : View.GONE);
        binding.spaceBottomBarGap.setVisibility(canCall && (canChat || canMakeOffer) ? View.VISIBLE : View.GONE);
        binding.btnBuyNow.setVisibility(canChat ? View.VISIBLE : View.GONE);
        binding.spaceMakeOfferGap.setVisibility(canChat && canMakeOffer ? View.VISIBLE : View.GONE);
        binding.btnMakeOffer.setVisibility(canMakeOffer ? View.VISIBLE : View.GONE);
        if (canMakeOffer) {
            binding.btnMakeOffer.setText(postType == PostItem.PostType.TANG_DO ? "Xin nhận" : "Đặt mua");
            binding.btnBuyNow.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.loopi_mist)));
            binding.btnBuyNow.setTextColor(
                    ContextCompat.getColor(this, R.color.loopi_primary));
        } else {
            binding.btnBuyNow.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.loopi_primary)));
            binding.btnBuyNow.setTextColor(
                    ContextCompat.getColor(this, R.color.white));
        }
        boolean showBottomBar = canCall || canChat || canMakeOffer;
        binding.detailBottomBar.setVisibility(showBottomBar ? View.VISIBLE : View.GONE);
        binding.detailBottomDivider.setVisibility(showBottomBar ? View.VISIBLE : View.GONE);
        ViewCompat.requestApplyInsets(binding.getRoot());
    }

    private void toggleSavePost() {
        if (currentPost == null) return;
        if (binding != null) {
            binding.btnTopCart.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        if (!LoopiDialogs.requireSignIn(this,
                "Đăng nhập để lưu tin",
                "Hãy đăng nhập tài khoản Loopi để lưu bài đăng vào mục Yêu thích.")) {
            return;
        }
        boolean saved = MockDataRepository.toggleSavedPost(currentPost);
        updateSaveButtonState();
        Toast.makeText(this,
                saved ? "Đã lưu vào danh sách Tin lưu!" : "Đã bỏ lưu bài đăng",
                Toast.LENGTH_SHORT).show();
    }

    private void updateSaveButtonState() {
        if (currentPost == null) return;
        boolean isSaved = LoopiDialogs.isSignedIn(this) && MockDataRepository.isPostSaved(currentPost.getId());
        binding.tvSavePostBtnLabel.setText(isSaved ? "Đã lưu tin" : "Lưu tin này");
        binding.btnTopCart.setSelected(isSaved);
        binding.btnTopCart.setImageResource(isSaved ? R.drawable.cs_ic_heart_filled : R.drawable.cs_ic_heart);
        ImageViewCompat.setImageTintList(binding.btnTopCart,
                ColorStateList.valueOf(getColor(isSaved ? R.color.loopi_primary : R.color.fb_text_primary)));
        binding.btnTopCart.setContentDescription(isSaved ? "Bỏ lưu tin đăng" : "Lưu tin đăng");
    }

    private void renderStatus() {
        String status = currentPost.getStatusTag();
        String normalized = ListingText.normalize(status);
        int foreground = getColor(R.color.loopi_primary);
        int background = getColor(R.color.loopi_background);
        if (normalized.contains("da ") || normalized.contains("dong")) {
            foreground = COLOR_STATUS_CLOSED_FG;
            background = COLOR_STATUS_CLOSED_BG;
        } else if (currentPost.getPostType() == PostItem.PostType.THAT_LAC) {
            foreground = COLOR_STATUS_LOST_FG;
            background = COLOR_STATUS_LOST_BG;
        } else if (currentPost.getPostType() == PostItem.PostType.NHAT_DUOC
                || "Tìm ở ghép".equals(status)) {
            foreground = COLOR_STATUS_FOUND_FG;
            background = COLOR_STATUS_FOUND_BG;
        } else if (currentPost.getPostType() == PostItem.PostType.TANG_DO) {
            foreground = COLOR_STATUS_GIVEAWAY_FG;
            background = COLOR_STATUS_GIVEAWAY_BG;
        } else if (currentPost.getPostType() == PostItem.PostType.TRAO_DOI) {
            foreground = COLOR_STATUS_EXCHANGE_FG;
            background = COLOR_STATUS_EXCHANGE_BG;
        }
        boolean isLostOrFound = currentPost.getPostType() == PostItem.PostType.THAT_LAC
                || currentPost.getPostType() == PostItem.PostType.NHAT_DUOC;
        binding.tvSelectedSizeLabel.setText((!isLostOrFound && currentPost.isVipPost() ? "Nổi bật · " : "") + status);
        binding.tvSelectedSizeLabel.setTextColor(foreground);
        binding.tvSelectedSizeLabel.setBackgroundTintList(ColorStateList.valueOf(background));
    }

    private void renderSellerAvatar() {
        String text = ListingText.initials(contactName);
        if (text.isEmpty()) {
            binding.tvSellerAvatarInitials.setVisibility(View.GONE);
            binding.ivSellerAvatarFallback.setVisibility(View.VISIBLE);
        } else {
            binding.tvSellerAvatarInitials.setText(text);
            binding.tvSellerAvatarInitials.setVisibility(View.VISIBLE);
            binding.ivSellerAvatarFallback.setVisibility(View.GONE);
        }
        String sellerUid = currentPost != null && currentPost.isCloudBacked()
                ? currentPost.getSellerUid() : "";
        if (sellerUid != null && !sellerUid.trim().isEmpty()) {
            binding.ivSellerAvatarFallback.setVisibility(View.GONE);
            PublicProfileRepository.bindAvatar(
                    this, sellerUid, contactName,
                    binding.ivSellerAvatarPhoto, binding.tvSellerAvatarInitials);
        } else {
            binding.ivSellerAvatarPhoto.setVisibility(View.GONE);
        }
    }

    private void renderSellerBadge() {
        if (binding == null || currentPost == null) return;
        applySellerProfileBadge(null);
        String sellerUid = currentPost.isCloudBacked() ? currentPost.getSellerUid() : "";
        if (sellerUid != null && !sellerUid.trim().isEmpty()) {
            PublicProfile cached = PublicProfileRepository.peekCached(sellerUid);
            if (cached != null) {
                applySellerProfileBadge(cached);
            }
            PublicProfileRepository.load(sellerUid, false)
                    .addOnSuccessListener(this, profile -> {
                        if (binding == null || isFinishing() || isDestroyed()) return;
                        applySellerProfileBadge(profile);
                    });
        }
    }

    private void applySellerProfileBadge(PublicProfile profile) {
        if (binding == null) return;
        binding.layoutSellerBadgePill.setVisibility(View.VISIBLE);
        if (profile != null && profile.getRatingCount() > 0) {
            binding.layoutSellerBadgePill.setBackgroundTintList(
                    ColorStateList.valueOf(COLOR_BADGE_RATING_BG));
            binding.ivSellerBadgeIcon.setImageResource(R.drawable.ic_star_gold);
            ImageViewCompat.setImageTintList(binding.ivSellerBadgeIcon, null);
            binding.tvSellerBadgeText.setText(String.format(Locale.getDefault(),
                    "%.1f (%d)", profile.getAverageRating(), profile.getRatingCount()));
            binding.tvSellerBadgeText.setTextColor(COLOR_BADGE_RATING_FG);
        } else {
            binding.layoutSellerBadgePill.setBackgroundTintList(
                    ColorStateList.valueOf(getColor(R.color.loopi_mist)));
            binding.ivSellerBadgeIcon.setImageResource(R.drawable.ic_form_check);
            ImageViewCompat.setImageTintList(binding.ivSellerBadgeIcon,
                    ColorStateList.valueOf(getColor(R.color.loopi_primary)));
            binding.tvSellerBadgeText.setText("Xác thực");
            binding.tvSellerBadgeText.setTextColor(getColor(R.color.loopi_primary));
        }
    }

    private void applyPillarContextLabels() {
        PostItem.PostType type = currentPost.getPostType();
        if (type == PostItem.PostType.THAT_LAC) {
            binding.tvDetailToolbarTitle.setText("Tin tìm đồ thất lạc");
            binding.tvSellerRoleLabel.setText("Người đăng tìm");
            binding.btnBuyNow.setText("Báo tin / Nhắn tin");
            binding.tvSimilarHeading.setText("Tin thất lạc khác");
        } else if (type == PostItem.PostType.NHAT_DUOC) {
            binding.tvDetailToolbarTitle.setText("Tin nhặt được của rơi");
            binding.tvSellerRoleLabel.setText("Người nhặt được");
            binding.btnBuyNow.setText("Nhắn xin nhận lại");
            binding.tvSimilarHeading.setText("Tin của rơi khác");
        } else if (type == PostItem.PostType.NHA_TRO) {
            binding.tvDetailToolbarTitle.setText("Chi tiết phòng trọ");
            binding.tvSellerRoleLabel.setText("Người cho thuê / Ở ghép");
            binding.btnBuyNow.setText("Nhắn hỏi phòng");
            binding.tvSimilarHeading.setText("Phòng trọ liên quan");
        } else if (type == PostItem.PostType.TANG_DO) {
            binding.tvDetailToolbarTitle.setText("Chi tiết đồ tặng 0đ");
            binding.tvSellerRoleLabel.setText("Người tặng");
            binding.btnBuyNow.setText("Nhắn xin nhận");
            binding.tvSimilarHeading.setText("Đồ tặng 0đ khác");
        } else if (type == PostItem.PostType.TRAO_DOI) {
            binding.tvDetailToolbarTitle.setText("Chi tiết giao lưu đổi đồ");
            binding.tvSellerRoleLabel.setText("Người giao lưu");
            binding.btnBuyNow.setText("Nhắn đề nghị đổi đồ");
            binding.tvSimilarHeading.setText("Bài viết tương tự");
        } else {
            binding.tvDetailToolbarTitle.setText("Chi tiết đồ cũ");
            binding.tvSellerRoleLabel.setText("Người bán");
            binding.btnBuyNow.setText("Nhắn hỏi mua");
            binding.tvSimilarHeading.setText("Đồ cũ tương tự");
        }
    }

    private boolean isOwnedByCurrentViewer() {
        if (currentPost == null) return false;
        String currentUid = currentFirebaseUid();
        String sellerUid = currentPost.getSellerUid() == null ? "" : currentPost.getSellerUid().trim();
        return currentPost.isOwnedByCurrentUser() || (!currentUid.isEmpty() && currentUid.equals(sellerUid));
    }

    private boolean isPlatformAdminViewerForPost() {
        String viewerUid = currentFirebaseUid();
        return currentPost != null && currentPost.isCloudBacked()
                && (isPlatformAdminViewer || AdminModerationRepository.peekCachedIsAdmin(viewerUid));
    }

    private void shareCurrentPost() {
        if (currentPost == null) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        String shareText = currentPost.getTitle() + "\n"
                + PostAdapter.formatCardPrice(currentPost) + "\n" + currentPost.getLocation();
        if (!currentPost.isCloudBacked() && !contactPhone.isEmpty()) {
            shareText += "\nLiên hệ: " + contactPhone;
        }
        share.putExtra(Intent.EXTRA_TEXT, shareText);
        startActivity(Intent.createChooser(share, "Chia sẻ tin đăng"));
    }

    private void openSellerWall() {
        if (currentPost == null) return;
        Intent profileIntent = new Intent(this, UserProfileActivity.class);
        profileIntent.putExtra("SELLER_NAME", contactName);
        if (currentPost.isCloudBacked()) {
            if (currentPost.getSellerUid() == null || currentPost.getSellerUid().trim().isEmpty()) return;
            profileIntent.putExtra("SELLER_UID", currentPost.getSellerUid());
        } else {
            profileIntent.putExtra("SELLER_PHONE", contactPhone);
        }
        startActivity(profileIntent);
    }

    private void openLocationMap() {
        Uri geoUri = Uri.parse("geo:0,0?q=" + Uri.encode(locationQuery));
        Intent mapIntent = new Intent(Intent.ACTION_VIEW, geoUri);
        try {
            startActivity(mapIntent);
        } catch (Exception e) {
            Toast.makeText(this, "Vị trí bài đăng: " + locationQuery, Toast.LENGTH_SHORT).show();
        }
    }

    private void showPostActionsSheet() {
        if (currentPost == null || isFinishing() || isDestroyed()) return;
        if (postActionsDialog != null && postActionsDialog.isShowing()) return;

        SheetPostActionsBinding sheet = SheetPostActionsBinding.inflate(getLayoutInflater());
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        postActionsDialog = dialog;
        sheet.getRoot().setClipToOutline(true);
        ViewCompat.setAccessibilityHeading(sheet.tvPostActionsHeader, true);
        dialog.setContentView(sheet.getRoot());
        LoopiBottomSheets.configureExpanded(dialog);

        boolean signedIn = LoopiDialogs.isSignedIn(this);
        boolean saved = signedIn && MockDataRepository.isPostSaved(currentPost.getId());
        boolean ownedByViewer = isOwnedByCurrentViewer();
        boolean isAdmin = isPlatformAdminViewerForPost();
        String safeAuthor = (contactName == null || contactName.trim().isEmpty())
                ? "người đăng" : contactName.trim();

        sheet.ivPostActionSaveIcon.setImageResource(
                saved ? R.drawable.cs_ic_bookmark_filled : R.drawable.cs_ic_bookmark);
        sheet.tvPostActionSaveTitle.setText(saved ? "Bỏ lưu bài viết" : "Lưu bài viết");
        sheet.tvPostActionSaveHint.setText(saved
                ? "Gỡ khỏi danh sách Tin đã lưu của bạn"
                : "Lưu lại để xem sau trong danh sách Tin đã lưu");
        sheet.tvPostActionProfileTitle.setText("Xem trang cá nhân " + safeAuthor);
        sheet.tvPostActionMapHint.setText(locationQuery == null || locationQuery.trim().isEmpty()
                ? "Xem khu vực giao dịch" : locationQuery);

        if (currentPost.hasGroup()) {
            sheet.dividerPostActionGroup.setVisibility(View.VISIBLE);
            sheet.btnPostActionGroup.setVisibility(View.VISIBLE);
            sheet.tvPostActionGroupTitle.setText("Vào nhóm " + currentPost.getGroupName());
        } else {
            sheet.dividerPostActionGroup.setVisibility(View.GONE);
            sheet.btnPostActionGroup.setVisibility(View.GONE);
        }

        boolean canEdit = ownedByViewer
                && !MarketplaceListingRepository.TAG_REMOVED_VIOLATION.equals(currentPost.getStatusTag());
        sheet.dividerPostActionEdit.setVisibility(canEdit ? View.VISIBLE : View.GONE);
        sheet.btnPostActionEdit.setVisibility(canEdit ? View.VISIBLE : View.GONE);

        boolean showHideAndBlock = !ownedByViewer;
        sheet.btnPostActionHide.setVisibility(showHideAndBlock ? View.VISIBLE : View.GONE);
        sheet.dividerPostActionBlock.setVisibility(showHideAndBlock ? View.VISIBLE : View.GONE);
        sheet.btnPostActionBlock.setVisibility(showHideAndBlock ? View.VISIBLE : View.GONE);
        sheet.tvPostActionBlockTitle.setText("Chặn " + safeAuthor);
        boolean showReport = !ownedByViewer || isAdmin;
        sheet.dividerPostActionReport.setVisibility(showHideAndBlock && showReport ? View.VISIBLE : View.GONE);
        sheet.btnPostActionReport.setVisibility(showReport ? View.VISIBLE : View.GONE);
        boolean showModerationCard = showHideAndBlock || showReport;
        sheet.dividerPostModeration.setVisibility(showModerationCard ? View.VISIBLE : View.GONE);
        sheet.cardPostModeration.setVisibility(showModerationCard ? View.VISIBLE : View.GONE);
        if (isAdmin) {
            sheet.tvPostActionReportTitle.setText("Kiểm duyệt / Báo cáo bài đăng");
            sheet.tvPostActionReportHint.setText("Gỡ bài vi phạm ngay hoặc gửi báo cáo kiểm duyệt");
        }

        sheet.btnClosePostActions.setOnClickListener(v -> dialog.dismiss());
        sheet.btnPostActionSave.setOnClickListener(v -> {
            dialog.dismiss();
            toggleSavePost();
        });
        sheet.btnPostActionShare.setOnClickListener(v -> {
            dialog.dismiss();
            shareCurrentPost();
        });
        sheet.btnPostActionProfile.setOnClickListener(v -> {
            dialog.dismiss();
            openSellerWall();
        });
        sheet.btnPostActionGroup.setOnClickListener(v -> {
            dialog.dismiss();
            openGroupDetail(currentPost.getGroupId(), currentPost.getGroupName());
        });
        sheet.btnPostActionMap.setOnClickListener(v -> {
            dialog.dismiss();
            openLocationMap();
        });
        sheet.btnPostActionEdit.setOnClickListener(v -> {
            dialog.dismiss();
            startActivity(new Intent(this, CreatePostActivity.class)
                    .putExtra("EDIT_POST_ID", currentPost.getId())
                    .putExtra("EDIT_POST_ITEM", currentPost));
        });
        sheet.btnPostActionHide.setOnClickListener(v -> {
            dialog.dismiss();
            UgcModerationStore.hidePost(this, currentPost);
            Toast.makeText(this, "Đã ẩn bài viết khỏi bảng tin", Toast.LENGTH_SHORT).show();
            finish();
        });
        sheet.btnPostActionBlock.setOnClickListener(v -> {
            dialog.dismiss();
            trackDialog(LoopiDialogs.destructive(this)
                    .setTitle("Chặn " + safeAuthor + "?")
                    .setMessage("Các bài viết và tin nhắn từ tài khoản này sẽ bị ẩn khỏi Loopi của bạn.")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Chặn", (d2, w2) -> {
                        UgcModerationStore.blockUser(this, currentPost);
                        Toast.makeText(this, "Đã chặn " + safeAuthor, Toast.LENGTH_SHORT).show();
                        finish();
                    })
                    .show());
        });
        sheet.btnPostActionReport.setOnClickListener(v -> {
            dialog.dismiss();
            showReportPostDialog();
        });

        dialog.setOnDismissListener(ignored -> {
            if (postActionsDialog == dialog) postActionsDialog = null;
        });
        dialog.show();
        View sheetSurface = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheetSurface != null) sheetSurface.setBackgroundColor(Color.TRANSPARENT);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    private void showReportCommentDialog(PostComment comment) {
        if (comment == null || isFinishing() || isDestroyed()) return;
        String[] reasons = new String[] {
                "Ngôn từ thiếu chuẩn mực / Xúc phạm",
                "Spam / Quảng cáo không liên quan",
                "Thông tin sai sự thật / Lừa đảo",
                "Nội dung không phù hợp cộng đồng"
        };
        trackDialog(LoopiBottomSheets.showReasons(
                this,
                "Báo cáo bình luận",
                "Chọn lý do phù hợp cho bình luận của " + comment.getAuthorName(),
                reasons,
                R.drawable.ic_inbox_shield,
                true,
                "Hủy",
                which -> Toast.makeText(
                        this,
                        "Đã ghi nhận báo cáo bình luận. Loopi sẽ xem xét sớm.",
                        Toast.LENGTH_SHORT
                ).show()));
    }

    private void showReportPostDialog() {
        if (currentPost == null || isFinishing() || isDestroyed()) return;
        boolean isAdmin = isPlatformAdminViewerForPost();
        List<String> reasonList = new ArrayList<>();
        if (isAdmin) {
            reasonList.add("Gỡ bài vi phạm ngay (Quản trị viên hệ thống)");
        }
        reasonList.add("Thông tin hoặc hình ảnh không đúng sự thật");
        reasonList.add("Tin đăng đã giao dịch xong nhưng chưa đóng");
        reasonList.add("Yêu cầu chuyển khoản đặt cọc đáng ngờ");
        reasonList.add("Tin đăng trùng lặp / Spam quảng cáo");
        String[] reasons = reasonList.toArray(new String[0]);
        trackDialog(LoopiBottomSheets.showReasons(
                this,
                isAdmin ? "Kiểm duyệt / Báo cáo bài đăng" : "Báo cáo bài đăng vi phạm",
                "Chọn lý do phù hợp để Loopi xem xét và bảo vệ cộng đồng",
                reasons,
                R.drawable.ic_inbox_shield,
                true,
                "Hủy",
                which -> {
                    if (isFinishing() || isDestroyed()) return;
                    String chosenReason = reasons[which];
                    if (isAdmin && which == 0) {
                        new AdminModerationRepository().removeListing(currentPost.getId(), null)
                                .addOnSuccessListener(this, ignored -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    Toast.makeText(this, "Đã gỡ bài đăng khỏi hệ thống", Toast.LENGTH_SHORT).show();
                                    finish();
                                })
                                .addOnFailureListener(this, err -> {
                                    if (!isFinishing() && !isDestroyed()) {
                                        Toast.makeText(this, "Không thể gỡ bài đăng lúc này.", Toast.LENGTH_SHORT).show();
                                    }
                                });
                        return;
                    }
                    UgcModerationStore.reportPost(this, currentPost, chosenReason);
                    new AdminModerationRepository().submitListingReport(currentPost, chosenReason);
                    trackDialog(LoopiDialogs.builder(this)
                            .setTitle("Đã ghi nhận báo cáo")
                            .setMessage("Loopi đã ghi nhận lý do \"" + chosenReason
                                    + "\" và ẩn bài đăng này khỏi bảng tin của bạn. Bạn có muốn chặn luôn các tin đăng và tin nhắn từ "
                                    + contactName + " không?")
                            .setPositiveButton("Chặn người đăng", (d2, w2) -> {
                                UgcModerationStore.blockUser(this, currentPost);
                                Toast.makeText(this, "Đã báo cáo và chặn " + contactName, Toast.LENGTH_SHORT).show();
                                finish();
                            })
                            .setNegativeButton("Chỉ ẩn bài này", (d2, w2) -> {
                                Toast.makeText(this, "Đã ẩn bài đăng đã báo cáo", Toast.LENGTH_SHORT).show();
                                finish();
                            })
                            .setCancelable(false)
                            .show());
                }));
    }

    private void bindSmartMatchBanner(@NonNull PostItem match) {
        if (binding == null || currentPost == null) return;
        binding.cardSmartMatchBanner.setVisibility(View.VISIBLE);
        boolean isFinding = currentPost.getPostType() == PostItem.PostType.THAT_LAC;
        binding.tvSmartMatchHeader.setText(isFinding
                ? "Có tin nhặt được đồ có thể liên quan"
                : "Có người đang tìm món đồ tương tự");
        binding.tvSmartMatchSubtitle.setText(
                "\"" + match.getTitle() + "\" tại " + match.getLocation());
        binding.cardSmartMatchBanner.setOnClickListener(v -> {
            Intent matchIntent = new Intent(this, ProductDetailsActivity.class);
            matchIntent.putExtra("POST_ITEM", match);
            startActivity(matchIntent);
        });
    }

    private void openGroupDetail(@NonNull String groupId, @NonNull String groupName) {
        Intent groupIntent = new Intent(this, GroupDetailActivity.class);
        groupIntent.putExtra(GroupDetailActivity.EXTRA_GROUP_ID, groupId);
        groupIntent.putExtra(GroupDetailActivity.EXTRA_GROUP_NAME, groupName);
        startActivity(groupIntent);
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

    @Override
    protected void onDestroy() {
        if (postActionsDialog != null) {
            postActionsDialog.setOnDismissListener(null);
            postActionsDialog.dismiss();
            postActionsDialog = null;
        }
        if (activeDialog != null) {
            activeDialog.setOnDismissListener(null);
            activeDialog.dismiss();
            activeDialog = null;
        }
        if (commentsRegistration != null) {
            commentsRegistration.remove();
            commentsRegistration = null;
        }
        if (binding != null) {
            binding.detailScroll.removeCallbacks(focusCommentsRunnable);
            binding.detailScroll.removeCallbacks(scrollAfterCommentRunnable);
            binding.etPostCommentInput.removeCallbacks(focusCommentInputRunnable);
            binding.etPostCommentInput.removeTextChangedListener(commentTextWatcher);
            binding.rvSimilarProducts.setAdapter(null);
            binding.rvPostComments.setAdapter(null);
            binding = null;
        }
        super.onDestroy();
    }
}
