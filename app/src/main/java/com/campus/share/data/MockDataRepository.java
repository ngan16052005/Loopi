package com.campus.share.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.campus.share.R;
import com.campus.share.model.Category;
import com.campus.share.model.ChatMessage;
import com.campus.share.model.ChatRoom;
import com.campus.share.model.PostItem;
import com.campus.share.utils.ListingText;
import com.campus.share.utils.MarketplaceOrderCodec;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MockDataRepository {

    private static final String PREF_NAME = "campus_share_data_prefs_v5";
    private static final String KEY_SCHEMA_VERSION = "key_schema_version_v5";
    private static final int CURRENT_VERSION = 5;
    private static final String KEY_LOST_LIST = "key_lost_list";
    private static final String KEY_SECOND_HAND_LIST = "key_second_hand_list";
    private static final String KEY_ROOM_LIST = "key_room_list";
    private static final String KEY_SAVED_IDS = "key_saved_ids";
    private static final String KEY_RECENT_IDS = "key_recent_ids";
    private static final String KEY_CHAT_MAP = "key_chat_map";
    private static final String KEY_SELLER_RATINGS = "key_seller_ratings";
    private static final String KEY_ALERT_KEYWORD = "key_alert_keyword";
    private static final String KEY_ALERT_AREA = "key_alert_area";

    private static final String KEY_USER_NAME = "key_user_name";
    private static final String KEY_USER_EMAIL = "key_user_email";
    private static final String KEY_USER_PHONE = "key_user_phone";
    private static final String KEY_USER_ADDRESS = "key_user_address";
    private static final String KEY_USER_CITY = "key_user_city";
    private static final String KEY_USER_AVATAR_URI = "key_user_avatar_uri";
    private static final String KEY_CHAT_POST_SNAPSHOTS = "key_chat_post_snapshots";
    private static final String KEY_GUEST_DEFAULTS_CLEANED = "key_guest_defaults_cleaned_v6";

    private static final int COLOR_FOUND = 0xFF2F80ED;
    private static final int COLOR_AVAILABLE = 0xFF27AE60;
    private static final int COLOR_LOST = 0xFFEB3030;
    private static final int COLOR_GIVEAWAY = 0xFFFF6B2C;
    private static final int COLOR_COMPLETED = 0xFF6A707C;

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi");
    private static final String[] SMART_PAIR_KEYWORDS = {
            "ví", "cccd", "căn cước", "chìa khóa", "smartkey",
            "mèo", "chó", "thẻ", "bằng lái", "balo", "điện thoại"
    };

    private static final Type POST_LIST_TYPE = new TypeToken<ArrayList<PostItem>>() {}.getType();
    private static final Type STRING_LIST_TYPE = new TypeToken<ArrayList<String>>() {}.getType();
    private static final Type CHAT_MAP_TYPE = new TypeToken<HashMap<String, List<ChatMessage>>>() {}.getType();
    private static final Type SNAPSHOT_MAP_TYPE = new TypeToken<HashMap<String, PostItem>>() {}.getType();
    private static final Type RATING_MAP_TYPE = new TypeToken<HashMap<String, Float>>() {}.getType();

    private static List<PostItem> lostAndFoundList;
    private static List<PostItem> secondHandList;
    private static List<PostItem> roomRentalList;
    private static Set<String> savedPostIds;
    private static Map<String, Set<String>> userSavedPostIds;
    private static List<String> recentlyViewedIds;
    private static Map<String, List<ChatMessage>> chatHistoryMap;
    private static Map<String, PostItem> chatPostSnapshotMap;
    private static Map<String, Float> sellerRatingsMap;
    private static SharedPreferences prefs;
    private static final Gson gson = new Gson();

    private static String pendingCategoryFilter = null;
    private static String pendingCityFilter = null;

    public static void init(Context context) {
        if (prefs == null && context != null) {
            prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        }
        // Legacy demo credentials are not accounts. Never migrate them into Firebase.
        if (prefs != null && (prefs.contains("key_user_password") || prefs.contains("key_user_password_demo"))) {
            prefs.edit().remove("key_user_password").remove("key_user_password_demo").apply();
        }
        ensureInitialized();
    }

    public static void setPendingCategoryFilter(String categoryName) {
        pendingCategoryFilter = categoryName;
    }

    public static String consumePendingCategoryFilter() {
        String val = pendingCategoryFilter;
        pendingCategoryFilter = null;
        return val;
    }

    public static void setPendingCityFilter(String city) {
        pendingCityFilter = city;
    }

    public static String getPendingCityFilter() {
        return pendingCityFilter;
    }

    private static void ensureInitialized() {
        if (lostAndFoundList != null) {
            return;
        }

        if (prefs != null && prefs.contains(KEY_LOST_LIST)
                && prefs.getInt(KEY_SCHEMA_VERSION, 0) == CURRENT_VERSION) {
            lostAndFoundList = gson.fromJson(prefs.getString(KEY_LOST_LIST, "[]"), POST_LIST_TYPE);
            secondHandList = gson.fromJson(prefs.getString(KEY_SECOND_HAND_LIST, "[]"), POST_LIST_TYPE);
            roomRentalList = gson.fromJson(prefs.getString(KEY_ROOM_LIST, "[]"), POST_LIST_TYPE);
            Set<String> storedSaved = prefs.getStringSet(KEY_SAVED_IDS, null);
            savedPostIds = storedSaved == null ? new HashSet<>() : new HashSet<>(storedSaved);
            userSavedPostIds = new HashMap<>();

            recentlyViewedIds = gson.fromJson(prefs.getString(KEY_RECENT_IDS, "[]"), STRING_LIST_TYPE);
            if (recentlyViewedIds == null) recentlyViewedIds = new ArrayList<>();

            chatHistoryMap = gson.fromJson(prefs.getString(KEY_CHAT_MAP, "{}"), CHAT_MAP_TYPE);
            if (chatHistoryMap == null) chatHistoryMap = new HashMap<>();

            chatPostSnapshotMap = gson.fromJson(prefs.getString(KEY_CHAT_POST_SNAPSHOTS, "{}"), SNAPSHOT_MAP_TYPE);
            if (chatPostSnapshotMap == null) chatPostSnapshotMap = new HashMap<>();

            sellerRatingsMap = gson.fromJson(prefs.getString(KEY_SELLER_RATINGS, "{}"), RATING_MAP_TYPE);
            if (sellerRatingsMap == null) sellerRatingsMap = new HashMap<>();

            if (lostAndFoundList != null && secondHandList != null && roomRentalList != null) {
                ensureSeededSmartPairAndChats();
                sanitizeLegacyGuestDefaults();
                return;
            }
        }

        seedDefaultData();
    }

    private static void sanitizeLegacyGuestDefaults() {
        if (prefs == null || prefs.getBoolean(KEY_GUEST_DEFAULTS_CLEANED, false)) {
            return;
        }
        for (PostItem p : lostAndFoundList) {
            if (p != null && "lf_1".equals(p.getId()) && !p.isCloudBacked()
                    && "Nguyễn Văn An".equals(p.getContactName())) {
                p.setOwnedByCurrentUser(false);
            }
        }
        for (PostItem p : secondHandList) {
            if (p != null && "sh_1".equals(p.getId()) && !p.isCloudBacked()
                    && "Anh Tuấn".equals(p.getContactName())) {
                p.setOwnedByCurrentUser(false);
            }
        }
        if (savedPostIds != null && savedPostIds.size() == 2
                && savedPostIds.contains("sh_1") && savedPostIds.contains("rm_1")) {
            savedPostIds.clear();
        }
        removeUntouchedSeededChat("sh_1", "Anh Tuấn");
        removeUntouchedSeededChat("rm_1", "Cô Hồng (Chủ nhà)");
        removeUntouchedSeededChat("lf_4", "Anh Khoa");

        SharedPreferences.Editor editor = prefs.edit();
        if ("Nguyễn Văn Ngân".equals(prefs.getString(KEY_USER_NAME, ""))) editor.remove(KEY_USER_NAME);
        if ("nguyenvanngan@campusshare.vn".equals(prefs.getString(KEY_USER_EMAIL, ""))) editor.remove(KEY_USER_EMAIL);
        if ("0987654321".equals(prefs.getString(KEY_USER_PHONE, ""))) editor.remove(KEY_USER_PHONE);
        if ("Số 144 Xuân Thủy, Cầu Giấy".equals(prefs.getString(KEY_USER_ADDRESS, ""))) editor.remove(KEY_USER_ADDRESS);
        if ("Hà Nội".equals(prefs.getString(KEY_USER_CITY, ""))) editor.remove(KEY_USER_CITY);
        editor.putBoolean(KEY_GUEST_DEFAULTS_CLEANED, true);
        editor.apply();
        saveToPrefs();
    }

    private static void removeUntouchedSeededChat(String postId, String seededSender) {
        if (chatHistoryMap == null) return;
        List<ChatMessage> msgs = chatHistoryMap.get(postId);
        if (msgs != null && msgs.size() == 1 && !msgs.get(0).isSentByMe()
                && seededSender.equals(msgs.get(0).getSenderName())) {
            chatHistoryMap.remove(postId);
        }
    }

    private static void ensureSeededSmartPairAndChats() {
        boolean hasLf4 = false;
        for (PostItem p : lostAndFoundList) {
            if (p != null && "lf_4".equals(p.getId())) {
                hasLf4 = true;
                break;
            }
        }
        if (!hasLf4) {
            lostAndFoundList.add(1, new PostItem(
                    "lf_4",
                    "Nhặt được ví da đen có CCCD tại Cầu Giấy",
                    "Mình vừa nhặt được 1 chiếc ví da màu đen trên đường Cầu Giấy, bên trong có CCCD và thẻ ngân hàng. Bạn nào đánh rơi liên hệ mình nhận lại nhé!",
                    "Miễn phí (0đ)", "",
                    "Cầu Giấy, Hà Nội", "10 phút trước",
                    "Nhặt được của rơi", COLOR_FOUND,
                    R.drawable.ic_post_wallet_found,
                    PostItem.PostType.NHAT_DUOC,
                    "0944556677", "Anh Khoa", false, new ArrayList<>(), 0.7f, true, 64
            ));
            savePostList(KEY_LOST_LIST, lostAndFoundList);
        }
        ensureSeededSecondHandCategories();
    }

    private static void ensureSeededSecondHandCategories() {
        if (secondHandList == null) return;
        Set<String> existingIds = new HashSet<>(secondHandList.size());
        for (PostItem item : secondHandList) {
            if (item != null && item.getId() != null) existingIds.add(item.getId());
        }
        boolean added = false;
        if (!existingIds.contains("sh_5")) {
            secondHandList.add(new PostItem(
                    "sh_5",
                    "Giày sneaker cổ cao size 41 ít đi",
                    "Giày giữ sạch, đế còn rất mới 95%, đi êm chân, phối đồ đi học hay dạo phố đều hợp.",
                    "650.000 đ", "950.000 đ",
                    "Cầu Giấy, Hà Nội", "3 giờ trước",
                    "Còn hàng", COLOR_AVAILABLE,
                    R.drawable.figma_asset_24,
                    PostItem.PostType.DO_CU,
                    "0934556677", "Quốc Bảo", false, new ArrayList<>(), 1.5f, false, 49
            ));
            added = true;
        }
        if (!existingIds.contains("sh_6")) {
            secondHandList.add(new PostItem(
                    "sh_6",
                    "Bàn làm việc gỗ sồi 1m2 kèm đèn học",
                    "Mặt bàn gỗ dày chống ẩm, chân sắt sơn tĩnh điện tháo lắp gọn, tặng kèm đèn bàn học ánh sáng vàng.",
                    "480.000 đ", "750.000 đ",
                    "Thanh Xuân, Hà Nội", "5 giờ trước",
                    "Còn hàng", COLOR_AVAILABLE,
                    R.drawable.ic_post_desk_lamp,
                    PostItem.PostType.DO_CU,
                    "0919887766", "Phương Thảo", false, new ArrayList<>(), 1.9f, false, 62
            ));
            added = true;
        }
        if (!existingIds.contains("sh_7")) {
            secondHandList.add(new PostItem(
                    "sh_7",
                    "Xe đạp thể thao Giant đi học còn tốt",
                    "Xe đạp khung hợp kim nhôm nhẹ, bộ đề 7 tốc độ chuyển mượt, phanh đĩa an toàn, phù hợp đi học quanh trường.",
                    "1.450.000 đ", "2.300.000 đ",
                    "Bình Thạnh, TP.HCM", "Hôm qua",
                    "Còn hàng", COLOR_AVAILABLE,
                    R.drawable.ic_post_bicycle,
                    PostItem.PostType.DO_CU,
                    "0972334455", "Hoàng Nam", false, new ArrayList<>(), 2.4f, false, 71
            ));
            added = true;
        }
        if (added) savePostList(KEY_SECOND_HAND_LIST, secondHandList);
    }

    private static void seedDefaultData() {
        chatHistoryMap = new HashMap<>();
        chatPostSnapshotMap = new HashMap<>();
        sellerRatingsMap = new HashMap<>();
        recentlyViewedIds = new ArrayList<>();

        lostAndFoundList = new ArrayList<>();
        lostAndFoundList.add(new PostItem(
                "lf_1",
                "Rơi ví có CCCD tên Nguyễn Văn An",
                "Làm rơi ví da màu đen tại đoạn đường Cầu Giấy, bên trong có CCCD, bằng lái xe máy và thẻ ngân hàng BIDV mang tên Nguyễn Văn An. Ai nhặt được cho xin chuộc lại và hậu tạ!",
                "Hậu tạ 500.000 đ", "",
                "Cầu Giấy, Hà Nội", "20 phút trước",
                "Cần tìm đồ thất lạc", COLOR_LOST,
                R.drawable.ic_post_wallet_id,
                PostItem.PostType.THAT_LAC,
                "0987654321", "Nguyễn Văn An", false, new ArrayList<>(), 0.6f, true, 128
        ));
        lostAndFoundList.add(new PostItem(
                "lf_4",
                "Nhặt được ví da đen có CCCD tại Cầu Giấy",
                "Mình vừa nhặt được 1 chiếc ví da màu đen trên đường Cầu Giấy, bên trong có CCCD và thẻ ngân hàng. Bạn nào đánh rơi liên hệ mình nhận lại nhé!",
                "Miễn phí (0đ)", "",
                "Cầu Giấy, Hà Nội", "10 phút trước",
                "Nhặt được của rơi", COLOR_FOUND,
                R.drawable.ic_post_wallet_id,
                PostItem.PostType.NHAT_DUOC,
                "0944556677", "Anh Khoa", false, new ArrayList<>(), 0.7f, true, 64
        ));
        lostAndFoundList.add(new PostItem(
                "lf_2",
                "Nhặt được chìa khóa Smartkey Honda",
                "Sáng nay mình nhặt được 1 chùm chìa khóa xe Vision màu đen trước cổng chợ Tân Bình. Ai đánh rơi liên hệ để nhận lại nhé.",
                "Miễn phí (0đ)", "",
                "Tân Bình, TP.HCM", "1 giờ trước",
                "Nhặt được của rơi", COLOR_FOUND,
                R.drawable.ic_post_smartkey,
                PostItem.PostType.NHAT_DUOC,
                "0912345678", "Trần Hữu Nam", false, new ArrayList<>(), 1.8f, false, 45
        ));
        lostAndFoundList.add(new PostItem(
                "lf_3",
                "Tìm mèo Anh lông ngắn màu xám đi lạc",
                "Bé mèo tên Miu, nặng khoảng 4kg, đeo vòng cổ đỏ đi lạc tối qua quanh khu vực Linh Đàm. Ai thấy bé xin liên hệ giúp gia đình!",
                "Hậu tạ 1.000.000 đ", "",
                "Hoàng Mai, Hà Nội", "3 giờ trước",
                "Cần tìm đồ thất lạc", COLOR_LOST,
                R.drawable.ic_post_cat_pet,
                PostItem.PostType.THAT_LAC,
                "0933221100", "Chị Mai", false, new ArrayList<>(), 2.7f, false, 82
        ));

        secondHandList = new ArrayList<>();
        secondHandList.add(new PostItem(
                "sh_1",
                "Máy ảnh Nikon D7200 kèm ống kính",
                "Máy giữ kỹ trong hộp chống ẩm, ngoại hình đẹp 96%, đầy đủ pin sạc, túi đeo và thẻ nhớ 64GB. Xem máy trực tiếp tại nhà.",
                "6.500.000 đ", "8.900.000 đ",
                "Đống Đa, Hà Nội", "Hôm nay",
                "Còn hàng", COLOR_AVAILABLE,
                R.drawable.figma_asset_17,
                PostItem.PostType.DO_CU,
                "0909123456", "Anh Tuấn", false, new ArrayList<>(), 0.8f, true, 156
        ));
        secondHandList.add(new PostItem(
                "sh_2",
                "Máy chơi game Sony PS4 Slim 1TB",
                "Bộ PS4 Slim 1TB kèm 2 tay cầm zin và 3 đĩa game bản quyền, máy chạy êm không lỗi lầm, bao test thoải mái.",
                "3.200.000 đ", "4.500.000 đ",
                "Bình Thạnh, TP.HCM", "2 giờ trước",
                "Còn hàng", COLOR_AVAILABLE,
                R.drawable.figma_asset_08,
                PostItem.PostType.DO_CU,
                "0988776655", "Minh Quân", false, new ArrayList<>(), 3.4f, false, 94
        ));
        secondHandList.add(new PostItem(
                "sh_3",
                "Điện thoại Realme 7 (6GB/64GB)",
                "Máy phụ ít dùng, pin 5000mAh cực trâu, màn hình 90Hz mượt mà, vân tay nhạy, kèm bộ sạc nhanh 30W theo máy.",
                "1.850.000 đ", "2.600.000 đ",
                "Thanh Xuân, Hà Nội", "4 giờ trước",
                "Còn hàng", COLOR_AVAILABLE,
                R.drawable.ic_post_smartphone,
                PostItem.PostType.DO_CU,
                "0977112233", "Huy Hoàng", false, new ArrayList<>(), 2.1f, false, 53
        ));
        secondHandList.add(new PostItem(
                "sh_4",
                "Tặng miễn phí bộ sách & truyện cũ",
                "Dọn nhà có 2 thùng sách kỹ năng, ngoại ngữ và văn học còn nguyên vẹn, tặng lại cho bạn nào cần đọc.",
                "Miễn phí (0đ)", "",
                "Quận 10, TP.HCM", "Vừa xong",
                "Miễn phí 0đ", COLOR_GIVEAWAY,
                R.drawable.ic_post_books,
                PostItem.PostType.TANG_DO,
                "0966554433", "Chị Lan", false, new ArrayList<>(), 0.5f, true, 112
        ));

        roomRentalList = new ArrayList<>();
        roomRentalList.add(new PostItem(
                "rm_1",
                "Phòng trọ khép kín 25m² có gác lửng",
                "Phòng mới xây có điều hòa, nóng lạnh, kệ bếp, ban công thoáng mát. Giờ giấc tự do không chung chủ, an ninh vân tay 24/7.",
                "2.600.000 đ/tháng", "",
                "Cầu Giấy, Hà Nội", "Hôm nay",
                "Còn phòng", COLOR_AVAILABLE,
                R.drawable.ic_post_room_rental,
                PostItem.PostType.NHA_TRO,
                "0983112233", "Cô Hồng (Chủ nhà)", false, new ArrayList<>(), 1.4f, true, 140
        ));
        roomRentalList.add(new PostItem(
                "rm_2",
                "Tìm 1 bạn nam ở ghép căn hộ 2PN",
                "Căn hộ 60m² đủ nội thất: tủ lạnh, máy giặt, sofa, điều hòa. Cần tìm 1 bạn nam gọn gàng lịch sự ở ghép share tiền phòng.",
                "1.500.000 đ/tháng", "",
                "Bình Thạnh, TP.HCM", "1 ngày trước",
                "Tìm ở ghép", COLOR_FOUND,
                R.drawable.ic_post_room_shared,
                PostItem.PostType.NHA_TRO,
                "0918223344", "Đức Minh", false, new ArrayList<>(), 4.2f, false, 67
        ));
        roomRentalList.add(new PostItem(
                "rm_3",
                "Chung cư mini full đồ gần Ngã Tư Sở",
                "Căn hộ mini 30m² tách bếp, đầy đủ nội thất chỉ việc xách vali vào ở. Tòa nhà có thang máy, hầm để xe rộng rãi.",
                "3.800.000 đ/tháng", "",
                "Thanh Xuân, Hà Nội", "2 ngày trước",
                "Còn phòng", COLOR_AVAILABLE,
                R.drawable.ic_post_room_studio,
                PostItem.PostType.NHA_TRO,
                "0936119988", "Anh Phong", false, new ArrayList<>(), 2.9f, false, 78
        ));

        savedPostIds = new HashSet<>();
        userSavedPostIds = new HashMap<>();

        ensureSeededSmartPairAndChats();
        if (prefs != null) prefs.edit().putBoolean(KEY_GUEST_DEFAULTS_CLEANED, true).apply();
        saveToPrefs();
    }

    private static void saveToPrefs() {
        if (prefs == null) return;
        prefs.edit()
                .putInt(KEY_SCHEMA_VERSION, CURRENT_VERSION)
                .putString(KEY_LOST_LIST, gson.toJson(lostAndFoundList))
                .putString(KEY_SECOND_HAND_LIST, gson.toJson(secondHandList))
                .putString(KEY_ROOM_LIST, gson.toJson(roomRentalList))
                .putStringSet(KEY_SAVED_IDS, new HashSet<>(savedPostIds))
                .putString(KEY_RECENT_IDS, gson.toJson(recentlyViewedIds))
                .putString(KEY_CHAT_MAP, gson.toJson(chatHistoryMap))
                .putString(KEY_CHAT_POST_SNAPSHOTS, gson.toJson(chatPostSnapshotMap == null ? Collections.emptyMap() : chatPostSnapshotMap))
                .putString(KEY_SELLER_RATINGS, gson.toJson(sellerRatingsMap))
                .apply();
    }

    private static void savePostList(String key, List<PostItem> list) {
        if (prefs == null) return;
        prefs.edit().putString(key, gson.toJson(list)).apply();
    }

    private static void saveChatHistory() {
        if (prefs == null) return;
        prefs.edit().putString(KEY_CHAT_MAP, gson.toJson(chatHistoryMap)).apply();
    }

    private static void saveChatSnapshots() {
        if (prefs == null) return;
        prefs.edit().putString(KEY_CHAT_POST_SNAPSHOTS,
                gson.toJson(chatPostSnapshotMap == null ? Collections.emptyMap() : chatPostSnapshotMap)).apply();
    }

    private static void saveSellerRatings() {
        if (prefs == null) return;
        prefs.edit().putString(KEY_SELLER_RATINGS, gson.toJson(sellerRatingsMap)).apply();
    }

    private static void saveRecentlyViewed() {
        if (prefs == null) return;
        prefs.edit().putString(KEY_RECENT_IDS, gson.toJson(recentlyViewedIds)).apply();
    }

    private static void saveGuestSavedIds() {
        if (prefs == null) return;
        prefs.edit().putStringSet(KEY_SAVED_IDS, new HashSet<>(savedPostIds)).apply();
    }

    private static String keyForList(List<PostItem> list) {
        if (list == lostAndFoundList) return KEY_LOST_LIST;
        if (list == roomRentalList) return KEY_ROOM_LIST;
        return KEY_SECOND_HAND_LIST;
    }

    public static List<Category> getCategories() {
        List<Category> list = new ArrayList<>();
        list.add(new Category("Điện tử", R.drawable.ic_cat_electronics));
        list.add(new Category("Sách vở", R.drawable.ic_cat_books));
        list.add(new Category("Gia dụng", R.drawable.ic_cat_sprout_appliance));
        list.add(new Category("Thời trang", R.drawable.ic_cat_fashion));
        list.add(new Category("Phương tiện", R.drawable.ic_cat_vehicle));
        list.add(new Category("Phòng trọ", R.drawable.ic_cat_homegoods));
        list.add(new Category("Thất lạc", R.drawable.ic_cat_sprout_lostfound));
        list.add(new Category("Tặng 0đ", R.drawable.ic_cat_misc));
        return list;
    }

    public static List<PostItem> getLostAndFoundPosts() {
        ensureInitialized();
        List<PostItem> visible = new ArrayList<>();
        addVisiblePosts(visible, lostAndFoundList, currentFirebaseUid());
        return visible;
    }

    public static List<PostItem> getSecondHandPosts() {
        ensureInitialized();
        List<PostItem> visible = new ArrayList<>();
        addVisiblePosts(visible, secondHandList, currentFirebaseUid());
        return visible;
    }

    public static List<PostItem> getRoomRentalPosts() {
        ensureInitialized();
        List<PostItem> visible = new ArrayList<>();
        addVisiblePosts(visible, roomRentalList, currentFirebaseUid());
        return visible;
    }

    public static List<PostItem> getAllPosts() {
        ensureInitialized();
        List<PostItem> all = new ArrayList<>();
        String currentUid = currentFirebaseUid();
        addVisiblePosts(all, secondHandList, currentUid);
        addVisiblePosts(all, lostAndFoundList, currentUid);
        addVisiblePosts(all, roomRentalList, currentUid);
        return all;
    }

    private static void addVisiblePosts(List<PostItem> destination, List<PostItem> source,
                                        String currentUid) {
        for (PostItem post : source) {
            if (isVisibleLocalPost(post, currentUid)) {
                destination.add(post);
            }
        }
    }

    static boolean isVisibleLocalPost(PostItem post, String currentUid) {
        return post != null && (!post.isCloudBacked()
                || (currentUid != null && currentUid.equals(post.getSellerUid())));
    }

    private static String currentFirebaseUid() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user == null ? null : user.getUid();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    public static PostItem findPostById(String postId) {
        ensureInitialized();
        return findVisiblePostById(postId, currentFirebaseUid());
    }

    private static PostItem findVisiblePostById(String postId, String currentUid) {
        if (postId == null) return null;
        PostItem found = findVisibleInList(secondHandList, postId, currentUid);
        if (found != null) return found;
        found = findVisibleInList(lostAndFoundList, postId, currentUid);
        if (found != null) return found;
        return findVisibleInList(roomRentalList, postId, currentUid);
    }

    private static PostItem findVisibleInList(List<PostItem> source, String postId, String currentUid) {
        for (PostItem item : source) {
            if (isVisibleLocalPost(item, currentUid) && postId.equals(item.getId())) {
                return item;
            }
        }
        return null;
    }

    public static List<PostItem> getMyPosts() {
        ensureInitialized();
        List<PostItem> mine = new ArrayList<>();
        String currentUid = currentFirebaseUid();
        addOwnedPosts(mine, secondHandList, currentUid);
        addOwnedPosts(mine, lostAndFoundList, currentUid);
        addOwnedPosts(mine, roomRentalList, currentUid);
        return mine;
    }

    private static void addOwnedPosts(List<PostItem> destination, List<PostItem> source, String currentUid) {
        for (PostItem item : source) {
            if (isVisibleLocalPost(item, currentUid) && isOwnedBySession(item, currentUid)) {
                destination.add(item);
            }
        }
    }

    static boolean isOwnedBySession(PostItem post, String currentUid) {
        if (post == null) return false;
        if (currentUid != null && !currentUid.isEmpty()) {
            return post.isCloudBacked() && isVisibleLocalPost(post, currentUid);
        }
        return !post.isCloudBacked() && post.isOwnedByCurrentUser();
    }

    // --- GIAI ĐOẠN 11: TRUNG TÂM HỘP THƯ (CHAT INBOX) ---
    public static void rememberConversationPost(PostItem post) {
        ensureInitialized();
        if (post == null || post.getId() == null || post.getId().isEmpty()) return;
        if (chatPostSnapshotMap == null) chatPostSnapshotMap = new HashMap<>();
        chatPostSnapshotMap.put(post.getId(), post);
        saveChatSnapshots();
    }

    public static void syncCloudChatRoom(ChatRoom room, String currentUid) {
        ensureInitialized();
        if (room == null) return;
        String postId = room.getListingId();
        PostItem post = findVisiblePostById(postId, currentUid);
        if (post == null && chatPostSnapshotMap != null) {
            post = chatPostSnapshotMap.get(postId);
        }
        if (post == null) {
            int placeholderRes = R.drawable.ic_cat_secondhand;
            if (room.getPostType() == PostItem.PostType.THAT_LAC || room.getPostType() == PostItem.PostType.NHAT_DUOC) {
                placeholderRes = R.drawable.ic_cat_lostfound;
            } else if (room.getPostType() == PostItem.PostType.NHA_TRO) {
                placeholderRes = R.drawable.ic_cat_roomrental;
            } else if (room.getPostType() == PostItem.PostType.TANG_DO) {
                placeholderRes = R.drawable.ic_cat_giveaway;
            }

            List<String> images = room.getListingPhotoUrl().isEmpty()
                    ? Collections.emptyList() : Collections.singletonList(room.getListingPhotoUrl());

            post = new PostItem(
                    postId,
                    room.getListingTitle(),
                    "",
                    room.getListingPrice(),
                    "",
                    "",
                    "Vừa xong",
                    "Đang giao dịch",
                    0xFF2E7D32,
                    placeholderRes,
                    room.getPostType(),
                    "",
                    room.otherParticipantName(currentUid),
                    false,
                    images,
                    1.0f
            );
            post.markCloudBacked(room.getSellerUid());
        }
        rememberConversationPost(post);

        if (!room.getLastMessage().isEmpty()) {
            boolean sentByMe = currentUid != null && currentUid.equals(room.getLastSenderUid());
            String sender = sentByMe ? "Tôi" : room.otherParticipantName(currentUid);
            ChatMessage msg = new ChatMessage(sender, room.getLastMessage(),
                    ChatMessage.formatTime(room.getLastMessageTime()), sentByMe);
            if (chatHistoryMap == null) chatHistoryMap = new HashMap<>();
            List<ChatMessage> list = chatHistoryMap.get(postId);
            if (list == null) {
                list = new ArrayList<>();
                chatHistoryMap.put(postId, list);
            }
            if (list.isEmpty() || !list.get(list.size() - 1).getMessage().equals(room.getLastMessage())) {
                list.add(msg);
                saveChatHistory();
            }
        }
    }

    public static List<PostItem> getActiveConversationPosts() {
        ensureInitialized();
        List<PostItem> result = new ArrayList<>();
        if (chatHistoryMap != null) {
            String currentUid = currentFirebaseUid();
            for (Map.Entry<String, List<ChatMessage>> entry : chatHistoryMap.entrySet()) {
                List<ChatMessage> msgs = entry.getValue();
                if (msgs != null && !msgs.isEmpty()) {
                    String postId = entry.getKey();
                    PostItem post = findVisiblePostById(postId, currentUid);
                    if (post == null && chatPostSnapshotMap != null) {
                        post = chatPostSnapshotMap.get(postId);
                    }
                    if (post != null && !post.isCloudBacked()) {
                        result.add(post);
                    }
                }
            }
        }
        return result;
    }

    public static ChatMessage getLastChatMessage(String postId) {
        ensureInitialized();
        if (chatHistoryMap != null && postId != null) {
            List<ChatMessage> list = chatHistoryMap.get(postId);
            if (list != null && !list.isEmpty()) {
                return list.get(list.size() - 1);
            }
        }
        return new ChatMessage("Hệ thống", "Bấm để bắt đầu trò chuyện", "Vừa xong", false);
    }

    public static void deleteConversation(String postId) {
        ensureInitialized();
        boolean chatRemoved = chatHistoryMap != null && chatHistoryMap.remove(postId) != null;
        boolean snapshotRemoved = chatPostSnapshotMap != null && chatPostSnapshotMap.remove(postId) != null;
        if ((chatRemoved || snapshotRemoved) && prefs != null) {
            SharedPreferences.Editor editor = prefs.edit();
            if (chatRemoved) editor.putString(KEY_CHAT_MAP, gson.toJson(chatHistoryMap));
            if (snapshotRemoved) editor.putString(KEY_CHAT_POST_SNAPSHOTS, gson.toJson(chatPostSnapshotMap));
            editor.apply();
        }
    }

    // Moves a listing locally without fabricating additional view counts.
    public static void boostPostToTop(String postId) {
        ensureInitialized();
        if (postId == null) return;
        if (boostInList(lostAndFoundList, postId)) {
            savePostList(KEY_LOST_LIST, lostAndFoundList);
        } else if (boostInList(secondHandList, postId)) {
            savePostList(KEY_SECOND_HAND_LIST, secondHandList);
        } else if (boostInList(roomRentalList, postId)) {
            savePostList(KEY_ROOM_LIST, roomRentalList);
        }
    }

    private static boolean boostInList(List<PostItem> list, String postId) {
        for (int i = 0; i < list.size(); i++) {
            PostItem p = list.get(i);
            if (p != null && postId.equals(p.getId())) {
                p.setTimeAgo("Vừa xong (Đã đẩy tin)");
                p.setVipPost(true);
                list.remove(i);
                list.add(0, p);
                return true;
            }
        }
        return false;
    }

    public static void recordPostView(String postId) {
        ensureInitialized();
        if (postId == null) return;
        String modifiedListKey = null;
        List<PostItem> modifiedList = null;
        if (incrementViewInList(lostAndFoundList, postId)) {
            modifiedListKey = KEY_LOST_LIST;
            modifiedList = lostAndFoundList;
        } else if (incrementViewInList(secondHandList, postId)) {
            modifiedListKey = KEY_SECOND_HAND_LIST;
            modifiedList = secondHandList;
        } else if (incrementViewInList(roomRentalList, postId)) {
            modifiedListKey = KEY_ROOM_LIST;
            modifiedList = roomRentalList;
        }
        if (recentlyViewedIds == null) recentlyViewedIds = new ArrayList<>();
        recentlyViewedIds.remove(postId);
        recentlyViewedIds.add(0, postId);
        if (recentlyViewedIds.size() > 20) {
            recentlyViewedIds.remove(recentlyViewedIds.size() - 1);
        }
        if (prefs != null) {
            SharedPreferences.Editor editor = prefs.edit()
                    .putString(KEY_RECENT_IDS, gson.toJson(recentlyViewedIds));
            if (modifiedListKey != null) {
                editor.putString(modifiedListKey, gson.toJson(modifiedList));
            }
            editor.apply();
        }
    }

    private static boolean incrementViewInList(List<PostItem> list, String postId) {
        for (PostItem p : list) {
            if (p != null && postId.equals(p.getId())) {
                p.incrementViewCount();
                return true;
            }
        }
        return false;
    }

    // --- GIAI ĐOẠN 13: VỪA XEM GẦN ĐÂY (RECENTLY VIEWED) ---
    public static List<PostItem> getRecentlyViewedPosts() {
        ensureInitialized();
        List<PostItem> recent = new ArrayList<>();
        if (recentlyViewedIds != null) {
            String currentUid = currentFirebaseUid();
            for (String id : recentlyViewedIds) {
                PostItem item = findVisiblePostById(id, currentUid);
                if (item != null) {
                    recent.add(item);
                }
            }
        }
        return recent;
    }

    public static void clearRecentlyViewed() {
        ensureInitialized();
        if (recentlyViewedIds != null && !recentlyViewedIds.isEmpty()) {
            recentlyViewedIds.clear();
            saveRecentlyViewed();
        }
    }

    // --- GIAI ĐOẠN 14: ĐỐI CHIẾU ĐỒ THẤT LẠC THÔNG MINH 2 CHIỀU ---
    public static PostItem findSmartCounterpartPost(PostItem current) {
        ensureInitialized();
        if (current == null) return null;
        PostItem.PostType type = current.getPostType();
        if (type != PostItem.PostType.THAT_LAC && type != PostItem.PostType.NHAT_DUOC) {
            return null;
        }
        PostItem.PostType targetType = (type == PostItem.PostType.THAT_LAC)
                ? PostItem.PostType.NHAT_DUOC
                : PostItem.PostType.THAT_LAC;

        String currentText = (safeText(current.getTitle()) + " " + safeText(current.getDescription())).toLowerCase(Locale.ROOT);
        String currentLoc = safeText(current.getLocation()).toLowerCase(Locale.ROOT);

        PostItem bestMatch = null;
        int bestScore = 0;

        for (PostItem candidate : lostAndFoundList) {
            if (candidate == null || (current.getId() != null && current.getId().equals(candidate.getId()))) continue;
            if (candidate.getPostType() != targetType) continue;

            int score = 0;
            String candText = (safeText(candidate.getTitle()) + " " + safeText(candidate.getDescription())).toLowerCase(Locale.ROOT);
            String candLoc = safeText(candidate.getLocation()).toLowerCase(Locale.ROOT);

            for (String kw : SMART_PAIR_KEYWORDS) {
                if (currentText.contains(kw) && candText.contains(kw)) {
                    score += 3;
                }
            }

            if (currentLoc.equals(candLoc)
                    || (currentLoc.contains("cầu giấy") && candLoc.contains("cầu giấy"))
                    || (currentLoc.contains("hà nội") && candLoc.contains("hà nội"))
                    || (currentLoc.contains("tp.hcm") && candLoc.contains("tp.hcm"))) {
                score += 2;
            }

            if (score > bestScore) {
                bestScore = score;
                bestMatch = candidate;
            }
        }
        return bestScore >= 2 ? bestMatch : null;
    }

    private static String safeText(String value) {
        return value == null ? "" : value;
    }

    // --- GIAI ĐOẠN 15: QUẢN LÝ TÀI KHOẢN, PHIÊN ĐĂNG NHẬP & BẢO MẬT ---
    public static String getUserName() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_NAME, "") : "";
    }

    public static String getUserEmail() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_EMAIL, "") : "";
    }

    public static String getUserPhone() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_PHONE, "") : "";
    }

    public static String getUserAddress() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_ADDRESS, "") : "";
    }

    public static String getUserCity() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_CITY, "") : "";
    }

    public static String getUserAvatarUri() {
        ensureInitialized();
        return prefs != null ? prefs.getString(KEY_USER_AVATAR_URI, "") : "";
    }

    public static void saveUserProfile(String name, String email, String phone,
                                       String address, String city, String avatarUri) {
        if (prefs == null) return;
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_USER_NAME, name)
                .putString(KEY_USER_EMAIL, email)
                .putString(KEY_USER_PHONE, phone)
                .putString(KEY_USER_ADDRESS, address)
                .putString(KEY_USER_CITY, city);
        if (avatarUri != null && !avatarUri.isEmpty()) {
            editor.putString(KEY_USER_AVATAR_URI, avatarUri);
        }
        editor.apply();
    }

    public static List<PostItem> getPostsBySeller(String sellerName, String sellerPhone) {
        ensureInitialized();
        List<PostItem> result = new ArrayList<>();
        String currentUid = currentFirebaseUid();
        addPostsBySeller(result, secondHandList, currentUid, sellerName, sellerPhone);
        addPostsBySeller(result, lostAndFoundList, currentUid, sellerName, sellerPhone);
        addPostsBySeller(result, roomRentalList, currentUid, sellerName, sellerPhone);
        return result;
    }

    private static void addPostsBySeller(List<PostItem> destination, List<PostItem> source,
                                         String currentUid, String sellerName, String sellerPhone) {
        for (PostItem item : source) {
            if (!isVisibleLocalPost(item, currentUid)) continue;
            if ((sellerName != null && sellerName.equalsIgnoreCase(item.getContactName()))
                    || (sellerPhone != null && sellerPhone.equals(item.getContactPhone()))) {
                destination.add(item);
            }
        }
    }

    public static boolean hasSellerRating(String sellerName) {
        ensureInitialized();
        return sellerRatingsMap != null && sellerRatingsMap.containsKey(sellerName);
    }

    public static float getSellerRating(String sellerName) {
        ensureInitialized();
        if (sellerRatingsMap != null) {
            Float r = sellerRatingsMap.get(sellerName);
            if (r != null) return r;
        }
        return 4.9f;
    }

    public static void saveSellerRating(String sellerName, float rating) {
        ensureInitialized();
        if (sellerRatingsMap == null) sellerRatingsMap = new HashMap<>();
        sellerRatingsMap.put(sellerName, rating);
        saveSellerRatings();
    }

    public static List<ChatMessage> getChatMessages(String postId, String sellerName, String postTitle) {
        ensureInitialized();
        if (chatHistoryMap == null) chatHistoryMap = new HashMap<>();
        List<ChatMessage> history = chatHistoryMap.get(postId);
        if (history == null || history.isEmpty()) {
            history = new ArrayList<>();
            history.add(new ChatMessage(
                    sellerName,
                    "Chào bạn! Tin đăng \"" + postTitle + "\" hiện vẫn đang còn hiệu lực. Bạn cần trao đổi thêm thông tin gì cứ nhắn mình nhé!",
                    "Vừa xong",
                    false
            ));
            chatHistoryMap.put(postId, history);
            saveChatHistory();
        }
        return new ArrayList<>(history);
    }

    public static List<ChatMessage> sendChatMessage(String postId, String sellerName, String text) {
        ensureInitialized();
        if (chatHistoryMap == null) chatHistoryMap = new HashMap<>();
        List<ChatMessage> history = chatHistoryMap.get(postId);
        if (history == null) {
            history = new ArrayList<>();
        }
        String now = ChatMessage.formatTime(System.currentTimeMillis());
        history.add(new ChatMessage("Tôi", text, now, true));

        if (MarketplaceOrderCodec.isOrderMessage(text)) {
            chatHistoryMap.put(postId, history);
            saveChatHistory();
            return new ArrayList<>(history);
        }

        PostItem post = findPostById(postId);
        if (post == null && chatPostSnapshotMap != null) post = chatPostSnapshotMap.get(postId);
        PostItem.PostType type = post != null ? post.getPostType() : PostItem.PostType.DO_CU;
        String autoReply;
        String lower = safeText(text).toLowerCase(VIETNAMESE);
        if (type == PostItem.PostType.THAT_LAC) {
            autoReply = "Cảm ơn bạn rất nhiều! Bạn cho mình xin đặc điểm hoặc hẹn gặp ở nơi công cộng gần đó để mình qua đối chiếu ngay nhé!";
        } else if (type == PostItem.PostType.NHAT_DUOC) {
            autoReply = "Bạn nhắn giúp mình đặc điểm bên trong hoặc tên trên giấy tờ nhé, khớp thông tin mình hẹn gửi trả tận tay ạ!";
        } else if (type == PostItem.PostType.NHA_TRO) {
            autoReply = "Phòng hiện vẫn còn bạn nhé! Điện nước giá dân, giờ giấc tự do. Bạn qua xem trực tiếp lúc nào nhắn trước mình 15 phút nha.";
        } else if (type == PostItem.PostType.TANG_DO) {
            autoReply = "Món đồ vẫn còn nhé, bạn ghé qua khu vực trên bài đăng lúc nào tiện báo trước để mình gửi tặng nha!";
        } else if (lower.contains("địa chỉ") || lower.contains("ở đâu") || lower.contains("xem")) {
            autoReply = "Mình ở ngay khu vực đã ghi trên bài đăng nhé, bạn qua lúc nào báo trước mình 15 phút là được!";
        } else if (lower.contains("giá") || lower.contains("bớt") || lower.contains("fix")) {
            autoReply = "Mình có bớt chút lộc xăng xe cho bạn nhiệt tình qua lấy trực tiếp nhé!";
        } else {
            autoReply = "Cảm ơn bạn đã nhắn tin! Mình đã nhận được thông tin, bạn có thể gọi trực tiếp hoặc hẹn giờ qua nhé.";
        }
        history.add(new ChatMessage(sellerName, autoReply, now, false));
        chatHistoryMap.put(postId, history);
        saveChatHistory();
        return new ArrayList<>(history);
    }

    public static String getAlertKeyword() {
        ensureInitialized();
        if (prefs == null) return "";
        return prefs.getString(KEY_ALERT_KEYWORD, "");
    }

    public static String getAlertArea() {
        ensureInitialized();
        if (prefs == null) return "Toàn Quốc";
        return prefs.getString(KEY_ALERT_AREA, "Toàn Quốc");
    }

    public static void saveAlertSettings(String keyword, String area) {
        if (prefs == null) return;
        prefs.edit()
                .putString(KEY_ALERT_KEYWORD, keyword)
                .putString(KEY_ALERT_AREA, area)
                .apply();
    }

    public static boolean matchesAlert(PostItem post) {
        if (post == null) return false;
        String kw = getAlertKeyword().trim().toLowerCase(Locale.ROOT);
        String area = getAlertArea().trim().toLowerCase(Locale.ROOT);
        if (kw.isEmpty()) return false;
        String content = (safeText(post.getTitle()) + " " + safeText(post.getDescription())).toLowerCase(Locale.ROOT);
        String location = safeText(post.getLocation()).toLowerCase(Locale.ROOT);
        boolean kwMatch = content.contains(kw);
        boolean areaMatch = area.isEmpty()
                || area.equals("toàn quốc")
                || location.contains(area)
                || area.contains(location);
        return kwMatch && areaMatch;
    }

    public static void addPost(PostItem newPost) {
        ensureInitialized();
        if (newPost == null) return;
        newPost.setOwnedByCurrentUser(true);
        List<PostItem> target = listForType(newPost.getPostType());
        target.add(0, newPost);
        savePostList(keyForList(target), target);
    }

    public static void updatePostStatus(String postId, String newStatusTag, int newColor) {
        ensureInitialized();
        if (postId == null) return;
        if (updateStatusInList(lostAndFoundList, postId, newStatusTag, newColor)) {
            savePostList(KEY_LOST_LIST, lostAndFoundList);
        } else if (updateStatusInList(secondHandList, postId, newStatusTag, newColor)) {
            savePostList(KEY_SECOND_HAND_LIST, secondHandList);
        } else if (updateStatusInList(roomRentalList, postId, newStatusTag, newColor)) {
            savePostList(KEY_ROOM_LIST, roomRentalList);
        }
    }

    private static boolean updateStatusInList(List<PostItem> list, String postId,
                                              String newStatusTag, int newColor) {
        for (PostItem p : list) {
            if (p != null && postId.equals(p.getId())) {
                p.setStatus(newStatusTag, newColor);
                return true;
            }
        }
        return false;
    }

    public static boolean updateOwnedPost(String postId, String title, String description,
                                          String price, String location, PostItem.PostType postType,
                                          String contactPhone, String contactName, int imageResId,
                                          List<String> imageUris) {
        ensureInitialized();
        List<PostItem> source = findContainingList(postId);
        if (source == null) return false;
        PostItem post = findInList(source, postId);
        if (post == null || !post.isOwnedByCurrentUser()) return false;

        PostItem.PostType previousType = post.getPostType();
        boolean wasCompleted = ListingText.normalize(post.getStatusTag()).startsWith("da ");
        String oldPrice = previousType == postType ? post.getOldPrice() : "";
        post.updateListing(title, description, price, oldPrice, location, postType,
                contactPhone, contactName, imageResId, imageUris);
        post.setTimeAgo("Vừa cập nhật");
        if (previousType != postType) {
            source.remove(post);
            List<PostItem> destination = listForType(postType);
            destination.add(0, post);
            post.setStatus(wasCompleted ? completedStatus(postType) : activeStatus(postType),
                    wasCompleted ? COLOR_COMPLETED : activeStatusColor(postType));
            if (prefs != null) {
                SharedPreferences.Editor editor = prefs.edit()
                        .putString(keyForList(source), gson.toJson(source));
                if (destination != source) {
                    editor.putString(keyForList(destination), gson.toJson(destination));
                }
                editor.apply();
            }
        } else {
            savePostList(keyForList(source), source);
        }
        return true;
    }

    private static PostItem findInList(List<PostItem> list, String postId) {
        if (postId == null) return null;
        for (PostItem post : list) if (post != null && postId.equals(post.getId())) return post;
        return null;
    }

    private static List<PostItem> findContainingList(String postId) {
        if (findInList(lostAndFoundList, postId) != null) return lostAndFoundList;
        if (findInList(secondHandList, postId) != null) return secondHandList;
        if (findInList(roomRentalList, postId) != null) return roomRentalList;
        return null;
    }

    private static List<PostItem> listForType(PostItem.PostType type) {
        if (type == PostItem.PostType.THAT_LAC || type == PostItem.PostType.NHAT_DUOC) return lostAndFoundList;
        if (type == PostItem.PostType.NHA_TRO) return roomRentalList;
        return secondHandList;
    }

    private static String activeStatus(PostItem.PostType type) {
        switch (type) {
            case THAT_LAC: return "Cần tìm đồ thất lạc";
            case NHAT_DUOC: return "Nhặt được của rơi";
            case NHA_TRO: return "Còn phòng";
            case TANG_DO: return "Miễn phí 0đ";
            case DO_CU:
            default: return "Còn hàng";
        }
    }

    private static int activeStatusColor(PostItem.PostType type) {
        switch (type) {
            case THAT_LAC: return COLOR_LOST;
            case NHAT_DUOC: return COLOR_FOUND;
            case TANG_DO: return COLOR_GIVEAWAY;
            case NHA_TRO:
            case DO_CU:
            default: return COLOR_AVAILABLE;
        }
    }

    private static String completedStatus(PostItem.PostType type) {
        switch (type) {
            case THAT_LAC:
            case NHAT_DUOC: return "Đã tìm thấy";
            case NHA_TRO: return "Đã cho thuê";
            case TANG_DO: return "Đã tặng xong";
            case DO_CU:
            default: return "Đã bán / Đã pass";
        }
    }

    public static void deletePost(String postId) {
        ensureInitialized();
        if (postId == null) return;
        boolean removedLost = removeById(lostAndFoundList, postId);
        boolean removedSecond = removeById(secondHandList, postId);
        boolean removedRoom = removeById(roomRentalList, postId);
        boolean removedSaved = savedPostIds.remove(postId);
        String uid = currentFirebaseUid();
        if (uid != null && !uid.isEmpty()) {
            Set<String> userSet = activeSavedPostIds();
            if (userSet.remove(postId)) persistActiveSavedPostIds();
        }
        boolean removedRecent = recentlyViewedIds != null && recentlyViewedIds.remove(postId);
        if (prefs != null && (removedLost || removedSecond || removedRoom || removedSaved || removedRecent)) {
            SharedPreferences.Editor editor = prefs.edit();
            if (removedLost) editor.putString(KEY_LOST_LIST, gson.toJson(lostAndFoundList));
            if (removedSecond) editor.putString(KEY_SECOND_HAND_LIST, gson.toJson(secondHandList));
            if (removedRoom) editor.putString(KEY_ROOM_LIST, gson.toJson(roomRentalList));
            if (removedSaved) editor.putStringSet(KEY_SAVED_IDS, new HashSet<>(savedPostIds));
            if (removedRecent) editor.putString(KEY_RECENT_IDS, gson.toJson(recentlyViewedIds));
            editor.apply();
        }
    }

    private static boolean removeById(List<PostItem> list, String id) {
        Iterator<PostItem> it = list.iterator();
        while (it.hasNext()) {
            PostItem next = it.next();
            if (next != null && id.equals(next.getId())) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    private static Set<String> activeSavedPostIds() {
        ensureInitialized();
        String uid = currentFirebaseUid();
        if (uid == null || uid.isEmpty()) {
            return savedPostIds;
        }
        if (userSavedPostIds == null) userSavedPostIds = new HashMap<>();
        Set<String> set = userSavedPostIds.get(uid);
        if (set == null) {
            Set<String> stored = prefs != null ? prefs.getStringSet(KEY_SAVED_IDS + "_" + uid, null) : null;
            set = stored == null ? new HashSet<>() : new HashSet<>(stored);
            userSavedPostIds.put(uid, set);
        }
        return set;
    }

    private static void persistActiveSavedPostIds() {
        String uid = currentFirebaseUid();
        if (uid == null || uid.isEmpty()) {
            saveGuestSavedIds();
            return;
        }
        if (prefs != null && userSavedPostIds != null) {
            Set<String> set = userSavedPostIds.get(uid);
            if (set != null) {
                prefs.edit().putStringSet(KEY_SAVED_IDS + "_" + uid, new HashSet<>(set)).apply();
            }
        }
    }

    public static List<PostItem> getSavedPosts() {
        ensureInitialized();
        Set<String> activeIds = activeSavedPostIds();
        if (activeIds.isEmpty()) return new ArrayList<>();
        String uid = currentFirebaseUid();
        boolean signedIn = uid != null && !uid.isEmpty();
        List<PostItem> saved = new ArrayList<>();
        addSavedPosts(saved, secondHandList, uid, signedIn, activeIds);
        addSavedPosts(saved, lostAndFoundList, uid, signedIn, activeIds);
        addSavedPosts(saved, roomRentalList, uid, signedIn, activeIds);
        return saved;
    }

    private static void addSavedPosts(List<PostItem> destination, List<PostItem> source,
                                      String currentUid, boolean signedIn, Set<String> activeIds) {
        for (PostItem item : source) {
            if (!isVisibleLocalPost(item, currentUid)) continue;
            if (signedIn && !item.isCloudBacked()) continue;
            if (activeIds.contains(item.getId())) {
                destination.add(item);
            }
        }
    }

    public static List<String> getSavedPostIds() {
        ensureInitialized();
        return new ArrayList<>(activeSavedPostIds());
    }

    public static boolean isPostSaved(String postId) {
        ensureInitialized();
        return postId != null && activeSavedPostIds().contains(postId);
    }

    public static boolean toggleSavedPost(PostItem post) {
        ensureInitialized();
        if (post == null || post.getId() == null) return false;
        Set<String> activeIds = activeSavedPostIds();
        boolean result;
        if (activeIds.contains(post.getId())) {
            activeIds.remove(post.getId());
            result = false;
        } else {
            activeIds.add(post.getId());
            result = true;
        }
        persistActiveSavedPostIds();
        return result;
    }
}
