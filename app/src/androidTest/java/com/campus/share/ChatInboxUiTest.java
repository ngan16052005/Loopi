package com.campus.share;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.runner.lifecycle.ActivityLifecycleCallback;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.campus.share.data.MockDataRepository;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.PostItem;
import com.campus.share.ui.chat.ChatDetailActivity;
import com.campus.share.ui.chat.ChatInboxActivity;
import com.campus.share.ui.chat.ConversationAdapter;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ChatInboxUiTest {
    private static final String TEST_POST_ID = "ui_inbox_test";
    private static final String ROOM_POST_ID = "ui_inbox_room_test";
    private static final String GIFT_POST_ID = "ui_inbox_gift_test";
    private static final String TEST_TITLE = "Đèn bàn kiểm thử hộp thư Loopi";
    private static final String TEST_SELLER = "Người đăng kiểm thử hộp thư";
    private static final String TEST_DRAFT = "Mình muốn hẹn xem món đồ vào chiều mai.";
    private static final String FIXTURE_QUERY = "kiem thu hop thu loopi";
    private static final String ITEM_QUERY = "den ban kiem thu hop thu loopi";

    private final Instrumentation instrumentation = FeatureUiTestSupport.instrumentation();
    private final Context context = FeatureUiTestSupport.context();

    @Test
    public void guestInboxHidesFakeConversationsAndPromptsSignIn() throws Exception {
        org.junit.Assume.assumeTrue("Guest inbox test requires guest session",
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() == null);
        Activity main = null;
        Activity inbox = null;
        try {
            instrumentation.runOnMainSync(() -> MockDataRepository.init(context));

            main = FeatureUiTestSupport.open(new Intent(context, MainActivity.class).putExtra("OPEN_TAB", 3));
            assertEquals("Guest Messenger nav badge must be hidden",
                    View.GONE, main.findViewById(R.id.viewChatBadgeNav).getVisibility());
            assertEquals("Guest inbox must hide old demo banner notice",
                    View.GONE, main.findViewById(R.id.tvGuestInboxNotice).getVisibility());
            assertEquals("Guest inbox must show sign-in required empty state",
                    View.VISIBLE, main.findViewById(R.id.layoutEmptyInbox).getVisibility());
            assertEquals("Đăng nhập để nhắn tin",
                    ((TextView) main.findViewById(R.id.tvEmptyInboxTitle)).getText().toString());
            assertEquals("Đăng nhập ngay",
                    ((TextView) main.findViewById(R.id.btnResetInboxFilter)).getText().toString());
            assertEquals(View.VISIBLE, main.findViewById(R.id.btnResetInboxFilter).getVisibility());
            FeatureUiTestSupport.capture("inbox-tab-layout");
            FeatureUiTestSupport.close(main);
            main = null;

            inbox = FeatureUiTestSupport.open(ChatInboxActivity.class);
            assertEquals(View.VISIBLE, inbox.findViewById(R.id.layoutEmptyInbox).getVisibility());
            assertEquals(View.VISIBLE, inbox.findViewById(R.id.btnResetInboxFilter).getVisibility());
            assertEquals("Đăng nhập ngay",
                    ((TextView) inbox.findViewById(R.id.btnResetInboxFilter)).getText().toString());
            FeatureUiTestSupport.capture("inbox-layout");
        } finally {
            FeatureUiTestSupport.close(inbox);
            FeatureUiTestSupport.close(main);
        }
    }

    private void closeAndAwaitResume(Activity closing, Activity returning) throws InterruptedException {
        ActivityLifecycleMonitor lifecycle = ActivityLifecycleMonitorRegistry.getInstance();
        CountDownLatch resumed = new CountDownLatch(1);
        ActivityLifecycleCallback callback = (activity, stage) -> {
            if (activity == returning && stage == Stage.RESUMED) resumed.countDown();
        };
        instrumentation.runOnMainSync(() -> lifecycle.addLifecycleCallback(callback));
        try {
            FeatureUiTestSupport.close(closing);
            instrumentation.runOnMainSync(() -> {
                if (lifecycle.getLifecycleStageOf(returning) == Stage.RESUMED) resumed.countDown();
            });
            assertTrue("The original inbox must resume after closing the conversation",
                    resumed.await(5, TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();
        } finally {
            instrumentation.runOnMainSync(() -> lifecycle.removeLifecycleCallback(callback));
        }
    }

    private void verifyInboxTab(int minimumConversations, int expectedUnread) throws Exception {
        Activity main = FeatureUiTestSupport.open(
                new Intent(context, MainActivity.class).putExtra("OPEN_TAB", 3));
        try {
            assertTrue("The inbox tab should show the fixture conversations",
                    conversationCount(main) >= minimumConversations);
            assertTrue("The existing Tin nhắn navigation item must be selected",
                    main.findViewById(R.id.tabSearch).isSelected());
            assertEquals("The main inbox must display the Facebook top navigation bar", View.VISIBLE,
                    main.findViewById(R.id.topIconTabRow).getVisibility());
            assertEquals("The main inbox tab should not show a standalone back action", View.GONE,
                    main.findViewById(R.id.btnBackInbox).getVisibility());
            assertUnreadBadge(main, expectedUnread);
            firstConversation(main);
            instrumentation.runOnMainSync(() -> {
                View list = main.findViewById(R.id.rvInboxConversations);
                View topNavigation = main.findViewById(R.id.topShellContainer);
                int[] listLocation = new int[2];
                int[] navigationLocation = new int[2];
                list.getLocationOnScreen(listLocation);
                topNavigation.getLocationOnScreen(navigationLocation);
                assertTrue("Conversation rows must start cleanly below the top navigation bar",
                        navigationLocation[1] + topNavigation.getHeight() <= listLocation[1]);
            });
            FeatureUiTestSupport.capture("inbox-tab-layout");
        } finally {
            FeatureUiTestSupport.close(main);
        }
    }

    private PostItem fixture(String id, String title, String seller, PostItem.PostType type,
                             String price, int imageResId) {
        return new PostItem(id, title, "Tin kiểm thử giao diện hộp thư trên thiết bị.", price, "",
                "Quận 3, TP.HCM", "Vừa xong", "Còn hàng", 0xFF2E7D32, imageResId, type,
                "0900000000", seller, false, new ArrayList<>(), 1.0f, false, 1);
    }

    private void setSearch(Activity inbox, String query) {
        instrumentation.runOnMainSync(() -> ((EditText) inbox.findViewById(R.id.etSearchInbox)).setText(query));
        instrumentation.waitForIdleSync();
    }

    private void chooseListingType(int buttonId) {
        onView(withId(R.id.btnInboxOptions)).perform(click());
        onView(withId(buttonId)).perform(click());
        instrumentation.waitForIdleSync();
    }

    private int conversationCount(Activity inbox) {
        RecyclerView recycler = inbox.findViewById(R.id.rvInboxConversations);
        return conversationAdapter(recycler.getAdapter()).getItemCount();
    }

    private ConversationAdapter conversationAdapter(RecyclerView.Adapter<?> adapter) {
        if (adapter instanceof ConversationAdapter) return (ConversationAdapter) adapter;
        assertTrue("The list should contain conversations and an optional safety footer", adapter instanceof ConcatAdapter);
        for (RecyclerView.Adapter<?> child : ((ConcatAdapter) adapter).getAdapters()) {
            if (child instanceof ConversationAdapter) return (ConversationAdapter) child;
        }
        throw new AssertionError("No ConversationAdapter found in the inbox");
    }

    private View firstConversation(Activity inbox) {
        RecyclerView recycler = inbox.findViewById(R.id.rvInboxConversations);
        instrumentation.runOnMainSync(() -> recycler.scrollToPosition(0));
        instrumentation.waitForIdleSync();
        RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(0);
        assertNotNull("The filtered conversation should be laid out", holder);
        assertTrue("The first row must be a conversation rather than the footer",
                holder.getBindingAdapter() instanceof ConversationAdapter);
        return holder.itemView;
    }

    private int unreadConversationCount(SharedPreferences preferences) {
        AtomicInteger unread = new AtomicInteger();
        instrumentation.runOnMainSync(() -> {
            for (PostItem post : MockDataRepository.getActiveConversationPosts()) {
                int received = 0;
                for (ChatMessage message : MockDataRepository.getChatMessages(post.getId(), post.getContactName(), post.getTitle())) {
                    if (!message.isSentByMe()) received++;
                }
                if (received > preferences.getInt("seen_" + post.getId(), 0)) unread.incrementAndGet();
            }
        });
        return unread.get();
    }

    private void assertUnreadBadge(Activity inbox, int expected) {
        TextView badge = inbox.findViewById(R.id.tvInboxCountBadge);
        assertNotNull(badge);
        assertEquals("The tab badge should count all unread conversations regardless of search/filter", expected > 99 ? "99+" : String.valueOf(expected),
                badge.getText().toString());
        assertEquals(expected == 0 ? View.GONE : View.VISIBLE, badge.getVisibility());
    }
}
