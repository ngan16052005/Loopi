package com.campus.share.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.campus.share.model.ChatMessage;
import com.campus.share.model.MarketplaceOrderEvent;
import com.campus.share.model.MarketplaceOrderEvent.Action;
import com.campus.share.model.MarketplaceOrderEvent.DeliveryMethod;
import com.campus.share.model.MarketplaceOrderEvent.OrderState;
import com.campus.share.model.MarketplaceOrderEvent.Status;

import java.text.NumberFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * Lossless codec and state-machine reducer for Facebook Marketplace-style P2P order cards
 * transmitted over standard Firestore/local chat messages (<= 1000 chars).
 */
public final class MarketplaceOrderCodec {
    public static final String PREFIX = "[LOOPI_ORDER_V1]";
    private static final String PREFIX_WITH_SEP = PREFIX + "|";
    private static final int MAX_ENCODED_LENGTH = 900;
    private static final Random RANDOM = new Random();
    private static final Pattern PIPE_SPLIT = Pattern.compile("\\|");
    private static final Locale VI_VN = Locale.forLanguageTag("vi-VN");
    private static final ThreadLocal<NumberFormat> VND_FORMAT = new ThreadLocal<NumberFormat>() {
        @Override
        protected NumberFormat initialValue() {
            return NumberFormat.getIntegerInstance(VI_VN);
        }
    };

    private MarketplaceOrderCodec() {}

    @NonNull
    public static String generateOrderId() {
        int code = 10000 + RANDOM.nextInt(90000);
        return "LP" + code;
    }

    public static boolean isOrderMessage(@Nullable String rawText) {
        return rawText != null && rawText.startsWith(PREFIX_WITH_SEP);
    }

    @NonNull
    public static String encode(@NonNull MarketplaceOrderEvent event) {
        String id = sanitize(event.orderId, 24);
        String price = sanitize(event.priceText, 48);
        String delivery = event.deliveryMethod.name();
        String address = sanitize(event.address, 180);
        String note = sanitize(event.note, 240);
        String encoded = PREFIX_WITH_SEP + event.action.name() + "|" + id + "|" + price
                + "|" + delivery + "|" + address + "|" + note;
        if (encoded.length() > MAX_ENCODED_LENGTH) {
            encoded = encoded.substring(0, MAX_ENCODED_LENGTH);
        }
        return encoded;
    }

    @Nullable
    public static MarketplaceOrderEvent parse(@Nullable String rawText) {
        if (!isOrderMessage(rawText)) return null;
        String[] parts = PIPE_SPLIT.split(rawText, -1);
        if (parts.length < 7) return null;
        Action action;
        try {
            action = Action.valueOf(parts[1].trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        String orderId = parts[2].trim();
        if (orderId.isEmpty()) return null;
        String price = parts[3].trim();
        DeliveryMethod delivery = DeliveryMethod.fromCode(parts[4].trim());
        String address = parts[5].trim();
        String note = parts[6].trim();
        return new MarketplaceOrderEvent(action, orderId, price, delivery, address, note);
    }

    @NonNull
    public static String toInboxPreview(@Nullable String rawText) {
        if (rawText == null) return "";
        MarketplaceOrderEvent event = parse(rawText);
        if (event == null) return rawText;
        String priceSuffix = event.priceText.isEmpty() ? "" : " · " + event.priceText;
        switch (event.action) {
            case PROPOSE:
                return "Đề nghị đặt mua" + priceSuffix;
            case ACCEPT:
                return "Đã xác nhận chốt đơn" + priceSuffix;
            case DECLINE:
                return "Đã từ chối đề nghị đặt mua";
            case COMPLETE:
                return "Đã hoàn tất giao dịch" + priceSuffix;
            case CANCEL:
                return "Đã hủy đơn đặt mua";
            default:
                return "Cập nhật đơn hàng" + priceSuffix;
        }
    }

    /**
     * Reduces a room's chronological message list into the current authoritative state
     * of every order ID seen in the conversation.
     */
    @NonNull
    public static Map<String, OrderState> reduceOrders(@Nullable List<ChatMessage> messages) {
        Map<String, OrderState> states = new LinkedHashMap<>();
        if (messages == null || messages.isEmpty()) return states;

        for (int i = 0; i < messages.size(); i++) {
            ChatMessage msg = messages.get(i);
            if (msg == null) continue;
            MarketplaceOrderEvent event = parse(msg.getMessage());
            if (event == null) continue;

            OrderState current = states.get(event.orderId);
            if (event.action == Action.PROPOSE && current == null) {
                states.put(event.orderId, new OrderState(
                        event.orderId,
                        Status.PENDING,
                        event.priceText,
                        event.deliveryMethod,
                        event.address,
                        event.note,
                        msg.isSentByMe(),
                        i,
                        msg.getSentAt()
                ));
                continue;
            }
            if (current == null) {
                // Orphan follow-up event (e.g. partial history) — still hydrate best-effort state
                Status fallback = statusForAction(event.action);
                states.put(event.orderId, new OrderState(
                        event.orderId,
                        fallback,
                        event.priceText,
                        event.deliveryMethod,
                        event.address,
                        event.note,
                        false,
                        i,
                        msg.getSentAt()
                ));
                continue;
            }

            Status next = transition(current.status, event.action);
            if (next == null) continue;

            String price = !event.priceText.isEmpty() ? event.priceText : current.priceText;
            String address = !event.address.isEmpty() ? event.address : current.address;
            String note = !event.note.isEmpty() ? event.note : current.note;
            DeliveryMethod delivery = event.action == Action.PROPOSE ? event.deliveryMethod : current.deliveryMethod;

            states.put(event.orderId, new OrderState(
                    current.orderId,
                    next,
                    price,
                    delivery,
                    address,
                    note,
                    current.proposerSentByMe,
                    i,
                    msg.getSentAt()
            ));
        }
        return states;
    }

    @Nullable
    public static OrderState reduceLatestOrder(@Nullable List<ChatMessage> messages) {
        Map<String, OrderState> states = reduceOrders(messages);
        OrderState latest = null;
        for (OrderState state : states.values()) {
            if (latest == null || state.latestMessageIndex >= latest.latestMessageIndex) {
                latest = state;
            }
        }
        return latest;
    }

    /** Parses numeric VND amount from text such as "1.200.000 đ" or "650000". Returns -1 if unparseable or free. */
    public static long parsePriceVnd(@Nullable String priceText) {
        if (priceText == null) return -1L;
        String lower = ListingText.normalize(priceText);
        if (lower.contains("mien phi") || lower.contains("tang") || lower.contains("trao doi")
                || lower.contains("thoa thuan")) {
            return -1L;
        }
        StringBuilder digits = new StringBuilder(12);
        for (int i = 0; i < priceText.length(); i++) {
            char c = priceText.charAt(i);
            if (c >= '0' && c <= '9') {
                if (digits.length() >= 12) return -1L;
                digits.append(c);
            }
        }
        if (digits.length() == 0) return -1L;
        try {
            long val = Long.parseLong(digits.toString());
            return val > 0 ? val : -1L;
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    @NonNull
    public static String formatVnd(long amount) {
        if (amount <= 0) return "0 đ";
        NumberFormat nf = VND_FORMAT.get();
        return (nf != null ? nf : NumberFormat.getIntegerInstance(VI_VN)).format(amount) + " đ";
    }

    /** Computes a clean rounded discount price (e.g. -5% or -10%) for Facebook Marketplace quick-offer chips. */
    public static long discountedVnd(long baseAmount, int percentOff) {
        if (baseAmount <= 0 || percentOff <= 0 || percentOff >= 100) return baseAmount;
        long raw = Math.round(baseAmount * (100.0 - percentOff) / 100.0);
        if (baseAmount >= 100_000L) {
            long rounded = Math.round(raw / 10_000.0) * 10_000L;
            return Math.max(10_000L, rounded);
        }
        if (baseAmount >= 10_000L) {
            long rounded = Math.round(raw / 1_000.0) * 1_000L;
            return Math.max(1_000L, rounded);
        }
        return Math.max(1_000L, raw);
    }

    @Nullable
    private static Status transition(@NonNull Status current, @NonNull Action action) {
        switch (current) {
            case PENDING:
                if (action == Action.ACCEPT) return Status.ACCEPTED;
                if (action == Action.DECLINE) return Status.DECLINED;
                if (action == Action.CANCEL) return Status.CANCELLED;
                return null;
            case ACCEPTED:
                if (action == Action.COMPLETE) return Status.COMPLETED;
                if (action == Action.CANCEL) return Status.CANCELLED;
                return null;
            case COMPLETED:
            case DECLINED:
            case CANCELLED:
            default:
                return null;
        }
    }

    @NonNull
    private static Status statusForAction(@NonNull Action action) {
        switch (action) {
            case ACCEPT: return Status.ACCEPTED;
            case DECLINE: return Status.DECLINED;
            case COMPLETE: return Status.COMPLETED;
            case CANCEL: return Status.CANCELLED;
            case PROPOSE:
            default:
                return Status.PENDING;
        }
    }

    @NonNull
    private static String sanitize(@Nullable String raw, int maxLen) {
        if (raw == null) return "";
        String cleaned = raw.replace('|', '/')
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim();
        if (cleaned.length() > maxLen) {
            cleaned = cleaned.substring(0, maxLen).trim();
        }
        return cleaned;
    }
}
