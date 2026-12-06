package com.campus.share.utils;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

public final class RelativeTimeText {
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");

    private static final class CachedDateFormat {
        String timeZoneId;
        DateFormat format;
        final Date date = new Date();
    }

    private static final ThreadLocal<CachedDateFormat> MEDIUM_DATE = new ThreadLocal<CachedDateFormat>() {
        @Override
        protected CachedDateFormat initialValue() {
            return new CachedDateFormat();
        }
    };

    private RelativeTimeText() {}

    public static String format(long timestamp, long now) {
        long minutes = TimeUnit.MILLISECONDS.toMinutes(Math.abs(now - timestamp));
        if (minutes == 0) return "Vừa xong";

        long hours = minutes / 60;
        long days = hours / 24;
        if (days >= 7) {
            CachedDateFormat cached = MEDIUM_DATE.get();
            TimeZone tz = TimeZone.getDefault();
            String tzId = tz.getID();
            if (cached == null) {
                DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM, VIETNAMESE);
                df.setTimeZone(tz);
                return df.format(new Date(timestamp));
            }
            if (cached.format == null || !tzId.equals(cached.timeZoneId)) {
                cached.format = DateFormat.getDateInstance(DateFormat.MEDIUM, VIETNAMESE);
                cached.format.setTimeZone(tz);
                cached.timeZoneId = tzId;
            }
            cached.date.setTime(timestamp);
            return cached.format.format(cached.date);
        }
        String duration = days > 0 ? days + " ngày" : hours > 0 ? hours + " giờ" : minutes + " phút";
        return timestamp > now ? "Sau " + duration : duration + " trước";
    }
}
