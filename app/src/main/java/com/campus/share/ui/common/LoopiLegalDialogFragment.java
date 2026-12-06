package com.campus.share.ui.common;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.text.HtmlCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import com.campus.share.R;
import com.campus.share.databinding.DialogLegalPolicyBinding;
import com.campus.share.utils.UiSupport;

/**
 * In-app Terms of Use, Privacy Policy, and Community Safety viewer for Loopi.
 * Survives configuration changes and keeps form state on the underlying screen intact.
 */
public final class LoopiLegalDialogFragment extends DialogFragment {

    public static final String TAG = "loopi_legal_policy";
    public static final int TAB_TERMS = 0;
    public static final int TAB_PRIVACY = 1;
    public static final int TAB_SAFETY = 2;

    private static final String ARG_INITIAL_TAB = "initial_tab";
    private static final String STATE_SELECTED_TAB = "selected_tab";

    private static final String TERMS_HTML =
            "<b>1. Chợ cộng đồng Loopi</b><br/>"
                    + "Loopi là nền tảng kết nối cộng đồng để mua bán đồ cũ, chia sẻ đồ miễn phí, "
                    + "tìm đồ thất lạc và tìm phòng trọ trực tiếp giữa người dùng với nhau.<br/><br/>"
                    + "<b>2. Trách nhiệm về bài đăng</b><br/>"
                    + "• Người đăng cam kết cung cấp hình ảnh thật, mô tả trung thực về tình trạng, mức giá "
                    + "(hoặc ghi rõ 0đ / Miễn phí đối với đồ tặng) và khu vực giao dịch.<br/>"
                    + "• Không đăng hàng cấm, hàng giả, giấy tờ trái phép, nội dung vi phạm pháp luật hoặc tin rác.<br/><br/>"
                    + "<b>3. Giao dịch an toàn giữa cá nhân</b><br/>"
                    + "• Loopi không thu phí trung gian và không giữ hộ tiền hàng.<br/>"
                    + "• Người mua và người bán chủ động trao đổi, ưu tiên gặp trực tiếp tại nơi công cộng "
                    + "và kiểm tra kỹ món đồ trước khi nhận.<br/><br/>"
                    + "<b>4. Báo cáo &amp; Bảo vệ cộng đồng</b><br/>"
                    + "• Bạn có thể dùng nút Báo cáo bài đăng trên từng tin nếu phát hiện thông tin sai sự thật hoặc dấu hiệu lừa đảo.<br/>"
                    + "• Chủ tài khoản có trách nhiệm bảo mật mật khẩu đăng nhập và xác minh địa chỉ email chính chủ.";

    private static final String PRIVACY_HTML =
            "<b>1. Dữ liệu được thu thập &amp; Mục đích</b><br/>"
                    + "• <b>Tài khoản đăng nhập (Firebase Auth):</b> Địa chỉ email và trạng thái xác minh dùng để đăng nhập, khôi phục mật khẩu và bảo vệ quyền sở hữu bài đăng.<br/>"
                    + "• <b>Hồ sơ liên hệ riêng tư:</b> Tên hiển thị, số điện thoại, email liên hệ và khu vực bạn tự nhập chỉ hiển thị cho chính bạn quản lý và điền nhanh khi đăng tin.<br/>"
                    + "• <b>Bài đăng công khai:</b> Tiêu đề, mô tả, giá, khu vực, tên người đăng và ảnh sản phẩm (lưu trữ qua đám mây) được hiển thị công khai trên chợ Loopi.<br/>"
                    + "• <b>Trò chuyện riêng tư:</b> Tin nhắn được đồng bộ qua Firestore; chỉ thành viên của phòng được đọc lịch sử còn được phép truy cập.<br/><br/>"
                    + "<b>2. Dữ liệu lưu cục bộ trên thiết bị</b><br/>"
                    + "• Danh sách tin đã lưu, trạng thái đã đọc/ẩn và bản nháp trò chuyện, cảnh báo tìm kiếm, bản nháp đăng tin và ảnh đại diện được lưu cục bộ trên thiết bị của bạn.<br/><br/>"
                    + "<b>3. Quyền truy cập thiết bị</b><br/>"
                    + "• Loopi chỉ mở trình chọn ảnh khi bạn chủ động tải ảnh bài đăng hoặc đổi ảnh đại diện, và mở trình quay số (ACTION_DIAL) khi bạn bấm Gọi điện.<br/><br/>"
                    + "<b>4. Quản lý &amp; Xóa tài khoản</b><br/>"
                    + "• Bạn có thể chỉnh sửa hồ sơ hoặc đóng/xóa bài đăng bất cứ lúc nào trong tab <b>Cá nhân → Tin của tôi</b>.<br/>"
                    + "• Để <b>xóa tài khoản vĩnh viễn</b> ngay trong ứng dụng, hãy mở <b>Cá nhân → Đăng nhập &amp; bảo mật → Xóa tài khoản vĩnh viễn</b> và xác nhận mật khẩu hiện tại.<br/>"
                    + "• Luồng xóa dọn hồ sơ, tin đăng, ảnh và tin nhắn do tài khoản gửi trong hệ thống hiện tại, trước khi xóa tài khoản đăng nhập. Nếu gián đoạn, hãy mở lại mục Xóa tài khoản và xác thực để tiếp tục; dữ liệu đã xóa không thể khôi phục.<br/>"
                    + "• Tin nhắn do người khác gửi được giữ trong lịch sử của họ; tên của tài khoản đã xóa được ẩn danh. Một số mã kỹ thuật được giữ để bảo vệ quyền truy cập và đối soát.<br/>"
                    + "• Dữ liệu từ hệ thống cũ chưa xác định được chủ sở hữu hoặc lượt tải ảnh chưa rõ kết quả cần được hỗ trợ kiểm tra riêng.";

    private static final String SAFETY_HTML =
            "<b>1. Nguyên tắc gặp mặt trực tiếp</b><br/>"
                    + "• Luôn ưu tiên gặp trực tiếp tại nơi công cộng, đông người, đủ ánh sáng (cổng trường, thư viện, quán cà phê) và đi cùng bạn bè với món đồ giá trị cao.<br/><br/>"
                    + "<b>2. Không chuyển cọc trước khi kiểm tra</b><br/>"
                    + "• Loopi là chợ cộng đồng kết nối trực tiếp, không giữ hộ tiền hàng.<br/>"
                    + "• Kiểm tra kỹ ngoại hình, chức năng, phụ kiện của đồ cũ hoặc xem phòng trọ trực tiếp trước khi thanh toán.<br/><br/>"
                    + "<b>3. Giữ trao đổi trong hộp thư Loopi</b><br/>"
                    + "• Trò chuyện ngay trong ứng dụng giúp bạn lưu giữ lịch sử thỏa thuận rõ ràng về tình trạng món đồ và mức giá.<br/>"
                    + "• Tuyệt đối không cung cấp mã OTP, mật khẩu ngân hàng hay nhấp vào liên kết lạ.<br/><br/>"
                    + "<b>4. Báo cáo &amp; Chặn người vi phạm</b><br/>"
                    + "• Nếu phát hiện tin giả mạo, lừa đảo hoặc hành vi quấy rối, hãy chạm nút <b>⋮ → Báo cáo bài đăng</b> hoặc chặn ngay trong phòng chat để đội ngũ kiểm duyệt xử lý.";

    private DialogLegalPolicyBinding binding;
    private int selectedTab = TAB_TERMS;

    public static void show(@NonNull FragmentManager fragmentManager, int initialTab) {
        if (fragmentManager.isStateSaved() || fragmentManager.findFragmentByTag(TAG) != null) {
            return;
        }
        LoopiLegalDialogFragment fragment = new LoopiLegalDialogFragment();
        Bundle args = new Bundle();
        int safeTab = (initialTab == TAB_PRIVACY || initialTab == TAB_SAFETY) ? initialTab : TAB_TERMS;
        args.putInt(ARG_INITIAL_TAB, safeTab);
        fragment.setArguments(args);
        fragment.show(fragmentManager, TAG);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(STATE_SELECTED_TAB, TAB_TERMS);
        } else if (getArguments() != null) {
            selectedTab = getArguments().getInt(ARG_INITIAL_TAB, TAB_TERMS);
        }

        Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        binding = DialogLegalPolicyBinding.inflate(LayoutInflater.from(requireContext()));
        UiSupport.clipToOutline(
                binding.getRoot(),
                binding.chipLegalTerms,
                binding.chipLegalPrivacy,
                binding.chipLegalSafety,
                binding.scrollLegalContent);
        dialog.setContentView(binding.getRoot());

        binding.chipLegalTerms.setOnClickListener(v -> selectTab(TAB_TERMS));
        binding.chipLegalPrivacy.setOnClickListener(v -> selectTab(TAB_PRIVACY));
        binding.chipLegalSafety.setOnClickListener(v -> selectTab(TAB_SAFETY));
        binding.btnCloseLegalDialog.setOnClickListener(v -> dismiss());

        renderSelectedTab();
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null && binding != null) {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), Math.round(460 * dm.density));
            int minScrollPx = Math.round(160 * dm.density);
            int maxScrollPx = Math.round(320 * dm.density);
            int targetScrollPx = Math.max(minScrollPx, Math.min(maxScrollPx, Math.round(dm.heightPixels * 0.42f)));
            ViewGroup.LayoutParams scrollLp = binding.scrollLegalContent.getLayoutParams();
            scrollLp.height = targetScrollPx;
            binding.scrollLegalContent.setLayoutParams(scrollLp);

            getDialog().getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            getDialog().getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_SELECTED_TAB, selectedTab);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void selectTab(int tab) {
        if (selectedTab == tab) return;
        selectedTab = tab;
        renderSelectedTab();
        if (binding != null) {
            binding.scrollLegalContent.scrollTo(0, 0);
        }
    }

    private void renderSelectedTab() {
        if (binding == null) return;
        styleTab(binding.chipLegalTerms, selectedTab == TAB_TERMS);
        styleTab(binding.chipLegalPrivacy, selectedTab == TAB_PRIVACY);
        styleTab(binding.chipLegalSafety, selectedTab == TAB_SAFETY);

        String html;
        if (selectedTab == TAB_PRIVACY) {
            html = PRIVACY_HTML;
        } else if (selectedTab == TAB_SAFETY) {
            html = SAFETY_HTML;
        } else {
            html = TERMS_HTML;
        }
        binding.tvLegalBody.setText(HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT));
    }

    private void styleTab(@NonNull TextView chip, boolean active) {
        chip.setSelected(active);
        chip.setBackgroundResource(active
                ? R.drawable.bg_fb_onboard_tab_active
                : R.drawable.bg_fb_onboard_tab_inactive);
        chip.setTextColor(ContextCompat.getColor(requireContext(),
                active ? R.color.white : R.color.fb_text_secondary));
        chip.setTypeface(chip.getTypeface(), active ? Typeface.BOLD : Typeface.NORMAL);
    }
}
