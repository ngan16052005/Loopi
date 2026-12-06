package com.campus.share.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layer-1 Facebook-style automated content filter (pure-Java, diacritic-aware):
 * <ul>
 *   <li><b>BLOCK</b>: Prohibited goods, explicit content, gambling, or suspicious shortened/phishing URLs.</li>
 *   <li><b>HOLD_FOR_REVIEW</b>: Prepayment/deposit-scam patterns or repetitive commercial spam, held in
 *       {@code PENDING_REVIEW} for Admin approval before entering public feeds.</li>
 * </ul>
 */
public final class ContentModerationFilter {

    public enum Action {
        ALLOW,
        HOLD_FOR_REVIEW,
        BLOCK
    }

    public static final class FilterVerdict {
        @NonNull public final Action action;
        @NonNull public final String reason;
        @NonNull public final String matchedRule;

        public FilterVerdict(@NonNull Action action,
                             @NonNull String reason,
                             @NonNull String matchedRule) {
            this.action = action;
            this.reason = reason;
            this.matchedRule = matchedRule;
        }

        public boolean isBlocked() {
            return action == Action.BLOCK;
        }

        public boolean needsAdminReview() {
            return action == Action.HOLD_FOR_REVIEW;
        }
    }

    private static final String PREFS_SPAM_GUARD = "loopi_publish_spam_guard";
    private static final String KEY_LAST_TITLE = "last_title";
    private static final String KEY_LAST_AT = "last_at";
    private static final long DUPLICATE_COOLDOWN_MS = 5 * 60 * 1000L;

    private static final List<String> HARD_BLOCK_PHRASES = Arrays.asList(
            "ma tuy", "heroin", "can sa", "thuoc lac", "co my", "hang da", "keo ke",
            "sung dan", "sung hoi", "sung luc", "bom xang", "kiem nhat", "dao gam",
            "phao no", "phao lau", "phao hoa lau",
            "ca do", "co bac", "tai xiu", "xoc dia", "no hu", "lo de", "soi cau",
            "ban ca doi thuong", "casino online",
            "khieu dam", "phim sex", "anh nong 18", "gai goi", "qua dem gia re"
    );

    private static final List<String> SHORT_PHISHING_DOMAINS = Arrays.asList(
            "bit.ly/", "tinyurl.com/", "t.ly/", "goo.gl/",
            "shorturl.at/", "is.gd/", "cutt.ly/", "bom.so/", "rb.gy/"
    );

    private static final List<String> HOLD_REVIEW_PHRASES = Arrays.asList(
            "chuyen khoan truoc", "dat coc truoc", "coc truoc", "chuyen coc",
            "gui tien truoc", "ck truoc", "chuyen tien giu cho", "coc giu cho",
            "nap the cao", "ban nick", "ban acc", "cay thue", "sim so dep"
    );

    private static final String[] HARD_BLOCK_PADDED = padPhrases(HARD_BLOCK_PHRASES);
    private static final String[] HOLD_REVIEW_PADDED = padPhrases(HOLD_REVIEW_PHRASES);

    private static final Pattern REPEATED_CHAR = Pattern.compile("(.)\\1{11,}");
    private static final Pattern URL_TOKEN = Pattern.compile("https?://[^\\s]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private ContentModerationFilter() {}

    private static String[] padPhrases(List<String> phrases) {
        String[] padded = new String[phrases.size()];
        for (int i = 0; i < phrases.size(); i++) {
            padded[i] = " " + phrases.get(i) + " ";
        }
        return padded;
    }

    @NonNull
    public static FilterVerdict evaluateListing(@Nullable String title,
                                                @Nullable String description,
                                                @Nullable String location) {
        String rawCombined = (title == null ? "" : title) + "\n"
                + (description == null ? "" : description) + "\n"
                + (location == null ? "" : location);
        String padded = " " + normalizeWords(rawCombined) + " ";

        String linkMatch = findSuspiciousLink(rawCombined);
        if (linkMatch != null) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Hệ thống chặn liên kết rút gọn đáng ngờ (" + linkMatch + ") để phòng tránh lừa đảo.",
                    "link:" + linkMatch
            );
        }

        String blockMatch = findPhraseMatch(padded, HARD_BLOCK_PHRASES, HARD_BLOCK_PADDED);
        if (blockMatch != null) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Nội dung chứa từ khóa hàng cấm / cờ bạc / không phù hợp cộng đồng (\"" + blockMatch + "\").",
                    "block:" + blockMatch
            );
        }

        if (REPEATED_CHAR.matcher(rawCombined).find()) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Nội dung có chuỗi ký tự lặp bất thường giống tin rác.",
                    "spam:repeated_chars"
            );
        }

        String reviewMatch = findPhraseMatch(padded, HOLD_REVIEW_PHRASES, HOLD_REVIEW_PADDED);
        if (reviewMatch != null) {
            return new FilterVerdict(
                    Action.HOLD_FOR_REVIEW,
                    "Bộ lọc phát hiện dấu hiệu \"" + reviewMatch + "\" (cảnh báo giao dịch cọc trước/tài khoản). Bài sẽ chờ Quản trị viên duyệt trước khi hiển thị.",
                    "review:" + reviewMatch
            );
        }

        return new FilterVerdict(Action.ALLOW, "", "");
    }

    @NonNull
    public static FilterVerdict evaluateComment(@Nullable String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            return new FilterVerdict(Action.BLOCK, "Nội dung bình luận không được để trống.", "empty");
        }
        String linkMatch = findSuspiciousLink(text);
        if (linkMatch != null) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Bình luận chứa liên kết rút gọn đáng ngờ (" + linkMatch + ") nên đã bị chặn.",
                    "link:" + linkMatch
            );
        }
        String padded = " " + normalizeWords(text) + " ";
        String blockMatch = findPhraseMatch(padded, HARD_BLOCK_PHRASES, HARD_BLOCK_PADDED);
        if (blockMatch != null) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Bình luận vi phạm tiêu chuẩn cộng đồng và không được gửi.",
                    "block:" + blockMatch
            );
        }
        if (REPEATED_CHAR.matcher(text).find()) {
            return new FilterVerdict(
                    Action.BLOCK,
                    "Bình luận có chuỗi ký tự lặp dạng spam.",
                    "spam:repeated_chars"
            );
        }
        return new FilterVerdict(Action.ALLOW, "", "");
    }

    public static boolean isRapidDuplicateListing(@NonNull Context context,
                                                  @Nullable String title,
                                                  long nowMs) {
        String normTitle = normalizeWords(title);
        if (normTitle.length() < 6) return false;
        SharedPreferences sp = context.getApplicationContext()
                .getSharedPreferences(PREFS_SPAM_GUARD, Context.MODE_PRIVATE);
        String prevTitle = sp.getString(KEY_LAST_TITLE, "");
        long prevAt = sp.getLong(KEY_LAST_AT, 0L);
        return normTitle.equals(prevTitle) && (nowMs - prevAt) < DUPLICATE_COOLDOWN_MS && nowMs >= prevAt;
    }

    public static void recordListingPublished(@NonNull Context context,
                                              @Nullable String title,
                                              long nowMs) {
        String normTitle = normalizeWords(title);
        if (normTitle.isEmpty()) return;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_SPAM_GUARD, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_TITLE, normTitle)
                .putLong(KEY_LAST_AT, nowMs)
                .apply();
    }

    @Nullable
    private static String findSuspiciousLink(@NonNull String raw) {
        String lower = raw.toLowerCase(Locale.ROOT);
        for (String domain : SHORT_PHISHING_DOMAINS) {
            if (lower.contains(domain)) return domain.substring(0, domain.length() - 1);
        }
        Matcher m = URL_TOKEN.matcher(raw);
        if (m.find()) {
            String url = m.group().toLowerCase(Locale.ROOT);
            if (!url.startsWith("https://maps.google")
                    && !url.startsWith("https://www.google.com/maps")
                    && !url.startsWith("https://youtu")) {
                return "liên kết ngoài";
            }
        }
        return null;
    }

    @Nullable
    private static String findPhraseMatch(@NonNull String paddedWords,
                                          @NonNull List<String> phrases,
                                          @NonNull String[] paddedPhrases) {
        for (int i = 0; i < paddedPhrases.length; i++) {
            if (paddedWords.contains(paddedPhrases[i])) {
                return phrases.get(i);
            }
        }
        return null;
    }

    @NonNull
    static String normalizeWords(@Nullable String raw) {
        String norm = ListingText.normalize(raw);
        if (norm.isEmpty()) return "";
        return NON_ALNUM.matcher(norm).replaceAll(" ").trim();
    }
}
