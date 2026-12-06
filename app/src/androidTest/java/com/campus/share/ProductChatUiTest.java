package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.campus.share.data.MockDataRepository;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.product.ProductDetailsActivity;
import com.campus.share.ui.profile.UserProfileActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ProductChatUiTest {
    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    private PostItem product(String id) {
        instrumentation.runOnMainSync(() -> MockDataRepository.init(context));
        return new PostItem(id, "Máy chơi game Sony PS4 Slim 1TB", "Máy còn tốt, kèm tay cầm. Có thể hẹn xem trực tiếp.",
                "3.200.000 đ", "4.500.000 đ", "Bình Thạnh, TP.HCM", "Hôm nay", "Còn hàng", 0xFF2E7D32,
                R.drawable.figma_asset_08, PostItem.PostType.DO_CU, "0900000000", "Người đăng kiểm thử", false,
                new ArrayList<>(Arrays.asList("android.resource://com.campus.share/" + R.drawable.figma_asset_08,
                        "android.resource://com.campus.share/" + R.drawable.figma_asset_17)), 1.2f, false, 1);
    }

    @Test
    public void galleryKeepsPositionAndSellerProfileOpens() throws Exception {
        PostItem item = product("ui_gallery_test");
        Activity detail = FeatureUiTestSupport.open(new Intent(context, ProductDetailsActivity.class).putExtra("POST_ITEM", item));
        Activity seller = null;
        try {
            onView(withId(R.id.btnNextImage)).perform(click());
            assertEquals("2 / 2", ((TextView) detail.findViewById(R.id.tvPhotoCounter)).getText().toString());
            detail = FeatureUiTestSupport.recreate(detail);
            assertEquals("2 / 2", ((TextView) detail.findViewById(R.id.tvPhotoCounter)).getText().toString());
            onView(withId(R.id.btnPreviousImage)).perform(click());
            assertEquals("1 / 2", ((TextView) detail.findViewById(R.id.tvPhotoCounter)).getText().toString());
            FeatureUiTestSupport.capture("product-details");
            onView(withId(R.id.cardSellerContactBanner)).perform(scrollTo());
            Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(UserProfileActivity.class.getName(), null, false);
            onView(withId(R.id.cardSellerContactBanner)).perform(click());
            seller = instrumentation.waitForMonitorWithTimeout(monitor, 5000);
            instrumentation.removeMonitor(monitor);
            assertNotNull(seller);
            instrumentation.waitForIdleSync();
            assertEquals(item.getContactName(), ((TextView) seller.findViewById(R.id.tvSellerProfileName)).getText().toString());
            FeatureUiTestSupport.capture("seller-profile");
        } finally {
            FeatureUiTestSupport.close(seller);
            FeatureUiTestSupport.close(detail);
        }
    }

    @Test
    public void chatDraftSurvivesRecreationAndComposerStaysAboveKeyboard() throws Exception {
        PostItem item = product("ui_chat_test");
        Map<String, ?> originalUi = context.getSharedPreferences("loopi_chat_ui", Context.MODE_PRIVATE).getAll();
        Activity chat = FeatureUiTestSupport.open(new Intent(context, ChatDetailActivity.class).putExtra("POST_ITEM", item));
        try {
            Activity first = chat;
            instrumentation.runOnMainSync(() -> ((EditText) first.findViewById(R.id.etChatMessage)).setText("  "));
            assertFalse(chat.findViewById(R.id.btnSendChat).isEnabled());
            instrumentation.runOnMainSync(() -> ((EditText) first.findViewById(R.id.etChatMessage)).setText("Mình muốn hẹn xem món đồ."));
            assertTrue(chat.findViewById(R.id.btnSendChat).isEnabled());
            FeatureUiTestSupport.capture("chat-detail");
            chat = FeatureUiTestSupport.recreate(chat);
            assertEquals("Mình muốn hẹn xem món đồ.", ((EditText) chat.findViewById(R.id.etChatMessage)).getText().toString());
            onView(withId(R.id.etChatMessage)).perform(click());
            long deadline = SystemClock.uptimeMillis() + 4000;
            WindowInsetsCompat insets;
            do {
                instrumentation.waitForIdleSync();
                insets = ViewCompat.getRootWindowInsets(chat.getWindow().getDecorView());
                if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) break;
                SystemClock.sleep(100);
            } while (SystemClock.uptimeMillis() < deadline);
            assertNotNull(insets);
            assertTrue("Keyboard must open", insets.isVisible(WindowInsetsCompat.Type.ime()));
            onView(withId(R.id.btnSendChat)).check(matches(isDisplayed()));
            assertEquals(View.GONE, chat.findViewById(R.id.cardPinnedPostSummary).getVisibility());
            FeatureUiTestSupport.capture("chat-keyboard");
            int messageCount = ((RecyclerView) chat.findViewById(R.id.rvChatMessages)).getAdapter().getItemCount();
            onView(withId(R.id.btnSendChat)).perform(click());
            instrumentation.waitForIdleSync();
            assertEquals("", ((EditText) chat.findViewById(R.id.etChatMessage)).getText().toString());
            assertFalse(chat.findViewById(R.id.btnSendChat).isEnabled());
            assertTrue(((RecyclerView) chat.findViewById(R.id.rvChatMessages)).getAdapter().getItemCount() > messageCount);
        } finally {
            FeatureUiTestSupport.close(chat);
            instrumentation.runOnMainSync(() -> MockDataRepository.deleteConversation(item.getId()));
            FeatureUiTestSupport.restorePreferences("loopi_chat_ui", originalUi);
        }
    }
}
