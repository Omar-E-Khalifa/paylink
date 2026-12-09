package com.uni.paylink.mock.common;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Just enough JSON for flat objects of strings, numbers and booleans. Mock use only. */
public final class Json {

    private static final Pattern FIELD = Pattern.compile(
            "\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*"
            + "(\"((?:[^\"\\\\]|\\\\.)*)\"|-?\\d+(?:\\.\\d+)?|true|false|null)");

    private Json() {
    }

    /** Parses {"a":"x","b":12,"c":true} into a map of strings (null for JSON null). */
    public static Map<String, String> parse(String body) {
        Map<String, String> out = new LinkedHashMap<>();
        String s = body == null ? "" : body.trim();
        if (s.isEmpty()) {
            return out;
        }
        if (!s.startsWith("{") || !s.endsWith("}")) {
            throw new IllegalArgumentException("Body must be a JSON object");
        }
        Matcher m = FIELD.matcher(s);
        while (m.find()) {
            String raw = m.group(2);
            String value = m.group(3) != null ? unescape(m.group(3))
                    : ("null".equals(raw) ? null : raw);
            out.put(unescape(m.group(1)), value);
        }
        return out;
    }

    /** obj("a", "x", "b", 12, "c", true) -> {"a":"x","b":12,"c":true}. Strings are quoted. */
    public static String obj(Object... keyValues) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(quote(String.valueOf(keyValues[i]))).append(':');
            Object v = keyValues[i + 1];
            if (v == null || v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                sb.append(quote(v.toString()));
            }
        }
        return sb.append('}').toString();
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> sb.append(n);
            }
        }
        return sb.toString();
    }
}
