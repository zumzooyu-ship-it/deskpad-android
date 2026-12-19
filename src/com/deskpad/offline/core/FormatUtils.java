package com.deskpad.offline.core;

import com.deskpad.offline.model.Models;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java formatting, local-date arithmetic (fixes IST UTC offset bugs),
 * Indian Rupee grouping, and smart serial-number suggestion.
 */
public final class FormatUtils {
    private FormatUtils() {}

    private static final String[] MONTHS = {
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    private static final Pattern TRAILING_DIGITS = Pattern.compile("^(.*?)(\\d+)$");
    private static final Pattern ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$");

    /**
     * Format amount in Indian Rupees with en-IN comma grouping (e.g., ₹1,82,885).
     * Whole amounts render without decimals; fractional amounts show up to 2 decimals.
     */
    public static String formatINR(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) value = 0.0;
        boolean negative = value < -0.004;
        double abs = Math.abs(value);
        long whole = Math.round(abs);
        boolean hasPaise = Math.abs(abs - Math.floor(abs)) >= 0.01 && Math.abs(abs - whole) >= 0.01;

        String result;
        if (hasPaise) {
            long totalPaise = Math.round(abs * 100.0);
            long rupees = totalPaise / 100L;
            long paise = totalPaise % 100L;
            if (paise == 0) {
                result = groupIndianDigits(rupees);
            } else {
                result = groupIndianDigits(rupees) + "." + (paise < 10 ? "0" + paise : String.valueOf(paise));
            }
        } else {
            result = groupIndianDigits(whole);
        }
        return (negative ? "-₹" : "₹") + result;
    }

    public static String formatAmountInput(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value == 0.0) return "";
        if (Math.abs(value - Math.round(value)) < 0.005) {
            return String.valueOf(Math.round(value));
        }
        DecimalFormat df = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.US));
        return df.format(value);
    }

    private static String groupIndianDigits(long number) {
        String s = Long.toString(number);
        int len = s.length();
        if (len <= 3) return s;
        StringBuilder sb = new StringBuilder(len + 4);
        int prefixLen = len - 3;
        int firstGroup = prefixLen % 2 == 0 ? 2 : 1;
        sb.append(s, 0, firstGroup);
        for (int i = firstGroup; i < prefixLen; i += 2) {
            sb.append(',').append(s, i, i + 2);
        }
        sb.append(',').append(s, prefixLen, len);
        return sb.toString();
    }

    /** Today's date in device local timezone (never UTC!). */
    public static String todayLocalIso() {
        Calendar c = Calendar.getInstance();
        return formatIso(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static String dateOffsetIso(int deltaDays) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, deltaDays);
        return formatIso(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static String formatIso(int year, int month1Based, int day) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, month1Based, day);
    }

    public static String formatDateShort(String iso) {
        if (iso == null || iso.isEmpty()) return "";
        Matcher m = ISO_DATE.matcher(iso.trim());
        if (!m.matches()) return iso;
        int y = Integer.parseInt(m.group(1));
        int mo = Integer.parseInt(m.group(2));
        int d = Integer.parseInt(m.group(3));
        if (mo < 1 || mo > 12) return iso;
        return d + " " + MONTHS[mo - 1] + " " + String.format(Locale.US, "%02d", y % 100);
    }

    /** Convert YYYY-MM-DD to civil day number (Howard Hinnant algorithm, DST-proof). */
    public static long isoToEpochDay(String iso) {
        if (iso == null) return Long.MIN_VALUE;
        Matcher m = ISO_DATE.matcher(iso.trim());
        if (!m.matches()) return Long.MIN_VALUE;
        long y = Long.parseLong(m.group(1));
        long mo = Long.parseLong(m.group(2));
        long d = Long.parseLong(m.group(3));
        if (mo < 1 || mo > 12 || d < 1 || d > 31) return Long.MIN_VALUE;
        y -= (mo <= 2) ? 1 : 0;
        long era = (y >= 0 ? y : y - 399) / 400;
        long yoe = y - era * 400;
        long doy = (153 * (mo + (mo > 2 ? -3 : 9)) + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    public static int ageDaysLocal(String iso) {
        return ageDaysFrom(iso, todayLocalIso());
    }

    public static int ageDaysFrom(String iso, String todayIso) {
        long billDay = isoToEpochDay(iso);
        long todayDay = isoToEpochDay(todayIso);
        if (billDay == Long.MIN_VALUE || todayDay == Long.MIN_VALUE) return 0;
        long diff = todayDay - billDay;
        return diff > 0 ? (int) Math.min(diff, 99999L) : 0;
    }

    public static String partyKeyOf(String party, String city) {
        String p = party == null ? "" : party.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        String c = city == null ? "" : city.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return p + "||" + c;
    }

    /**
     * Suggest next serial number based on highest numeric suffix.
     * Preserves prefix (e.g. G-204 -> G-205) and zero-padding (005 -> 006).
     * Considers remembered last serials so settling the latest bill won't rewind the suggestion.
     */
    public static String suggestNextChallanNo(
            List<Models.Bill> bills,
            String type,
            String lastOverall,
            String lastCash,
            String lastGst
    ) {
        String targetType = Models.TYPE_GST.equalsIgnoreCase(type) ? Models.TYPE_GST : Models.TYPE_CASH;
        long bestTypeNum = -1;
        String bestTypePrefix = "";
        int bestTypePad = 0;

        long bestAnyNum = -1;
        String bestAnyPrefix = "";
        int bestAnyPad = 0;

        if (bills != null) {
            for (Models.Bill b : bills) {
                if (b == null || b.challanNo == null) continue;
                ParsedSerial ps = parseSerial(b.challanNo);
                if (ps == null) continue;
                if (ps.number > bestAnyNum) {
                    bestAnyNum = ps.number;
                    bestAnyPrefix = ps.prefix;
                    bestAnyPad = ps.padWidth;
                }
                if (targetType.equalsIgnoreCase(b.type) && ps.number > bestTypeNum) {
                    bestTypeNum = ps.number;
                    bestTypePrefix = ps.prefix;
                    bestTypePad = ps.padWidth;
                }
            }
        }

        // Check remembered serial for this type first (e.g., after settling latest bill)
        String memType = Models.TYPE_GST.equals(targetType) ? lastGst : lastCash;
        ParsedSerial memTypePs = parseSerial(memType);
        if (memTypePs != null && memTypePs.number > bestTypeNum) {
            bestTypeNum = memTypePs.number;
            bestTypePrefix = memTypePs.prefix;
            bestTypePad = memTypePs.padWidth;
        }
        ParsedSerial memAnyPs = parseSerial(lastOverall);
        if (memAnyPs != null && memAnyPs.number > bestAnyNum) {
            bestAnyNum = memAnyPs.number;
            bestAnyPrefix = memAnyPs.prefix;
            bestAnyPad = memAnyPs.padWidth;
        }

        // Use type-specific series if a GST/Cash prefix exists; otherwise overall max keeps sequential books aligned.
        if (bestTypeNum >= 0 && !bestTypePrefix.isEmpty()) {
            return formatNextSerial(bestTypePrefix, bestTypeNum + 1, bestTypePad);
        }
        if (bestAnyNum >= 0) {
            return formatNextSerial(bestAnyPrefix, bestAnyNum + 1, bestAnyPad);
        }
        return "";
    }

    public static ParsedSerial parseSerial(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        Matcher m = TRAILING_DIGITS.matcher(s);
        if (!m.matches()) return null;
        try {
            String prefix = m.group(1);
            String digits = m.group(2);
            long num = Long.parseLong(digits);
            if (num < 0 || num > 999999999L) return null;
            int pad = (digits.length() > 1 && digits.startsWith("0")) ? digits.length() : 0;
            return new ParsedSerial(prefix, num, pad);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String formatNextSerial(String prefix, long nextNum, int padWidth) {
        if (padWidth > 0) {
            return prefix + String.format(Locale.US, "%0" + padWidth + "d", nextNum);
        }
        return prefix + nextNum;
    }

    public static final class ParsedSerial {
        public final String prefix;
        public final long number;
        public final int padWidth;

        public ParsedSerial(String prefix, long number, int padWidth) {
            this.prefix = prefix;
            this.number = number;
            this.padWidth = padWidth;
        }
    }

    public static int compareChallanNo(String a, String b) {
        ParsedSerial pa = parseSerial(a);
        ParsedSerial pb = parseSerial(b);
        if (pa != null && pb != null) {
            int pCmp = pa.prefix.compareToIgnoreCase(pb.prefix);
            if (pCmp != 0) return pCmp;
            int nCmp = Long.compare(pa.number, pb.number);
            if (nCmp != 0) return nCmp;
        }
        String sa = a == null ? "" : a;
        String sb = b == null ? "" : b;
        return sa.compareToIgnoreCase(sb);
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 KB";
        if (bytes >= 1024L * 1024L) {
            double mb = bytes / (1024.0 * 1024.0);
            return String.format(Locale.US, "%.2f MB", mb);
        }
        long kb = Math.max(1L, Math.round(bytes / 1024.0));
        return kb + " KB";
    }

    public static String formatLastExport(long epochMs) {
        if (epochMs <= 0L) return "Never exported";
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM, h:mm a", Locale.US);
        return fmt.format(new Date(epochMs));
    }

    public static String formatIsoTimestampLocal(long epochMs) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        try {
            return fmt.format(new Date(epochMs));
        } catch (Exception e) {
            SimpleDateFormat fallback = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            return fallback.format(new Date(epochMs));
        }
    }

    public static String firstLetterBucket(String party) {
        if (party == null) return "#";
        String t = party.trim();
        if (t.isEmpty()) return "#";
        char ch = Character.toUpperCase(t.charAt(0));
        return (ch >= 'A' && ch <= 'Z') ? String.valueOf(ch) : "#";
    }

    public static String safeId(String prefix) {
        return prefix + "_" + System.currentTimeMillis() + "_" +
                Long.toString(Math.abs(Double.doubleToRawLongBits(Math.random())) % 1000000L, 36);
    }

    public static String sanitizeFileName(String s) {
        if (s == null || s.isEmpty()) return "file";
        return s.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    public static String cleanText(String s) {
        return s == null ? "" : s.trim();
    }

    public static String safeSingleLine(String s) {
        if (s == null) return "";
        return s.replace('\r', ' ').replace('\n', ' ').trim();
    }
}
