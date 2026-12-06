package com.campus.share.ui.common;

import android.content.Context;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.campus.share.R;
import com.campus.share.databinding.SheetFbMakeOfferBinding;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.MarketplaceOrderEvent.Action;
import com.campus.share.model.MarketplaceOrderEvent.DeliveryMethod;
import com.campus.share.model.PostItem;
import com.campus.share.utils.MarketplaceOrderCodec;
import com.campus.share.utils.VietnamLocations;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.textfield.TextInputLayout;

import java.util.regex.Pattern;

/**
 * Facebook Marketplace-style P2P "Đặt mua / Đề xuất giá" BottomSheet.
 */
public final class MarketplaceOrderBottomSheet {

    private static final Pattern NUMERIC_PRICE_PATTERN = Pattern.compile("[0-9\\s.,]+");

    public interface OnOrderSubmitted {
        void onSubmit(@NonNull MarketplaceOrderEvent event);
    }

    private MarketplaceOrderBottomSheet() {}

    @NonNull
    public static BottomSheetDialog show(@NonNull Context context,
                                         @NonNull PostItem post,
                                         @NonNull OnOrderSubmitted listener) {
        SheetFbMakeOfferBinding binding = SheetFbMakeOfferBinding.inflate(LayoutInflater.from(context));
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        boolean isGiveaway = post.getPostType() == PostItem.PostType.TANG_DO;

        binding.tvOfferSheetTitle.setText(isGiveaway ? "Xin nhận đồ 0đ" : "Đặt mua / Đề xuất giá");
        binding.tvOfferSheetSubtitle.setText(isGiveaway
                ? "Gửi yêu cầu xin nhận trực tiếp tới người tặng trong phòng chat"
                : "Gửi đề nghị đặt mua để người bán xác nhận chốt đơn trong phòng chat");
        binding.btnSubmitOffer.setText(isGiveaway ? "Gửi yêu cầu xin nhận" : "Gửi đơn đặt mua");

        binding.tvOfferPostTitle.setText(post.getTitle());
        String formattedBasePrice = PostAdapter.formatCardPrice(post);
        binding.tvOfferListedPrice.setText(isGiveaway ? "Miễn phí (0đ)" : "Giá đăng: " + formattedBasePrice);
        String seller = post.getContactName() == null || post.getContactName().trim().isEmpty()
                ? "Người đăng tin" : post.getContactName().trim();
        binding.tvOfferSellerName.setText((isGiveaway ? "Người tặng: " : "Người bán: ") + seller);

        if (!post.getImageUris().isEmpty()) {
            Glide.with(context)
                    .load(Uri.parse(post.getImageUris().get(0)))
                    .placeholder(post.getImageResId())
                    .error(post.getImageResId())
                    .centerCrop()
                    .into(binding.ivOfferThumb);
        } else {
            binding.ivOfferThumb.setImageResource(post.getImageResId());
        }

        // Price section & Facebook Marketplace quick-offer pills
        long numericBasePrice = MarketplaceOrderCodec.parsePriceVnd(post.getPrice());
        if (isGiveaway) {
            binding.cardOfferPriceSection.setVisibility(View.GONE);
        } else {
            binding.cardOfferPriceSection.setVisibility(View.VISIBLE);
            binding.etOfferPrice.setText(formattedBasePrice);
            if (numericBasePrice > 0) {
                long minus5 = MarketplaceOrderCodec.discountedVnd(numericBasePrice, 5);
                long minus10 = MarketplaceOrderCodec.discountedVnd(numericBasePrice, 10);
                String fullText = MarketplaceOrderCodec.formatVnd(numericBasePrice);
                String minus5Text = MarketplaceOrderCodec.formatVnd(minus5);
                String minus10Text = MarketplaceOrderCodec.formatVnd(minus10);
                binding.chipOfferFull.setText("Nguyên giá");
                binding.chipOfferMinus5.setText("-5%");
                binding.chipOfferMinus10.setText("-10%");
                binding.layoutQuickOfferChips.setVisibility(View.VISIBLE);

                TextView[] priceChips = {binding.chipOfferFull, binding.chipOfferMinus5, binding.chipOfferMinus10};
                String[] chipPrices = {fullText, minus5Text, minus10Text};
                selectQuickChip(context, priceChips, 0);
                for (int i = 0; i < priceChips.length; i++) {
                    final int idx = i;
                    priceChips[i].setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        selectQuickChip(context, priceChips, idx);
                        binding.etOfferPrice.setText(chipPrices[idx]);
                        binding.etOfferPrice.setSelection(chipPrices[idx].length());
                        binding.inputOfferPrice.setError(null);
                    });
                }
            } else {
                binding.layoutQuickOfferChips.setVisibility(View.GONE);
            }
        }

        // Delivery method toggle
        final DeliveryMethod[] selectedMethod = {DeliveryMethod.DIRECT_MEETUP};
        final int whiteColor = ContextCompat.getColor(context, R.color.white);
        final int primaryTextColor = ContextCompat.getColor(context, R.color.fb_text_primary);
        Runnable renderDeliveryChips = () -> {
            boolean meetup = selectedMethod[0] == DeliveryMethod.DIRECT_MEETUP;
            binding.chipDeliveryMeetup.setBackgroundResource(
                    meetup ? R.drawable.bg_fb_flow_room_pill_active : R.drawable.bg_fb_flow_room_pill_inactive);
            binding.chipDeliveryMeetup.setTextColor(meetup ? whiteColor : primaryTextColor);
            binding.chipDeliveryCod.setBackgroundResource(
                    !meetup ? R.drawable.bg_fb_flow_room_pill_active : R.drawable.bg_fb_flow_room_pill_inactive);
            binding.chipDeliveryCod.setTextColor(!meetup ? whiteColor : primaryTextColor);
        };
        renderDeliveryChips.run();

        binding.chipDeliveryMeetup.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            selectedMethod[0] = DeliveryMethod.DIRECT_MEETUP;
            renderDeliveryChips.run();
        });
        binding.chipDeliveryCod.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            selectedMethod[0] = DeliveryMethod.LOCAL_COD;
            renderDeliveryChips.run();
        });

        // Pre-fill default area from listing
        String defaultArea = post.getLocation() == null ? "" : post.getLocation().trim();
        binding.etOfferAddress.setText(defaultArea);
        binding.inputOfferAddress.setEndIconOnClickListener(v -> {
            hideKeyboard(context, binding.etOfferAddress);
            String cur = binding.etOfferAddress.getText() == null ? "" : binding.etOfferAddress.getText().toString();
            VietnamLocations.showSearchableLocationDialog(
                    context,
                    "Chọn khu vực nhận hàng",
                    false,
                    cur,
                    picked -> {
                        if (!dialog.isShowing()) return;
                        binding.etOfferAddress.setText(picked);
                        binding.etOfferAddress.setSelection(picked.length());
                        binding.inputOfferAddress.setError(null);
                    });
        });

        binding.etOfferPrice.addTextChangedListener(clearErrorWatcher(binding.inputOfferPrice));
        binding.etOfferAddress.addTextChangedListener(clearErrorWatcher(binding.inputOfferAddress));
        binding.etOfferNote.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(context, v);
                v.clearFocus();
                return true;
            }
            return false;
        });

        binding.btnCloseOfferSheet.setOnClickListener(v -> dialog.dismiss());
        binding.btnSubmitOffer.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            String offerPrice = isGiveaway
                    ? "Miễn phí (0đ)"
                    : (binding.etOfferPrice.getText() == null ? "" : binding.etOfferPrice.getText().toString().trim());
            if (!isGiveaway && offerPrice.isEmpty()) {
                binding.inputOfferPrice.setError("Vui lòng nhập mức giá bạn muốn đặt mua");
                binding.etOfferPrice.requestFocus();
                return;
            }
            if (!isGiveaway) {
                long parsed = MarketplaceOrderCodec.parsePriceVnd(offerPrice);
                if (parsed > 0 && NUMERIC_PRICE_PATTERN.matcher(offerPrice).matches()) {
                    offerPrice = MarketplaceOrderCodec.formatVnd(parsed);
                }
            }
            String address = binding.etOfferAddress.getText() == null
                    ? "" : binding.etOfferAddress.getText().toString().trim();
            if (address.isEmpty()) {
                binding.inputOfferAddress.setError("Vui lòng nhập khu vực gặp hoặc nhận đồ");
                binding.etOfferAddress.requestFocus();
                return;
            }
            String note = binding.etOfferNote.getText() == null
                    ? "" : binding.etOfferNote.getText().toString().trim();

            hideKeyboard(context, v);
            MarketplaceOrderEvent orderEvent = new MarketplaceOrderEvent(
                    Action.PROPOSE,
                    MarketplaceOrderCodec.generateOrderId(),
                    offerPrice,
                    selectedMethod[0],
                    address,
                    note
            );
            dialog.dismiss();
            listener.onSubmit(orderEvent);
        });

        dialog.setContentView(binding.getRoot());
        LoopiBottomSheets.configureExpanded(dialog);
        dialog.show();
        return dialog;
    }

    private static void selectQuickChip(@NonNull Context context, @NonNull TextView[] chips, int selectedIndex) {
        int activeColor = ContextCompat.getColor(context, R.color.loopi_primary);
        int idleColor = ContextCompat.getColor(context, R.color.fb_text_primary);
        for (int i = 0; i < chips.length; i++) {
            boolean active = i == selectedIndex;
            chips[i].setSelected(active);
            chips[i].setTextColor(active ? activeColor : idleColor);
        }
    }

    private static TextWatcher clearErrorWatcher(@NonNull TextInputLayout layout) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                layout.setError(null);
            }
        };
    }

    private static void hideKeyboard(@NonNull Context context, @NonNull View view) {
        InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }
}
