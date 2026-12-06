package app.morphe.extension.newx.pornfilter.model;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Just enough JSON for the two request shapes and the {@code answers.<id>.noul} responses; no dependencies. */
final class Json {
    private static final Pattern ANSWER = Pattern.compile("\"([A-Za-z0-9_.\\-]+)\"\\s*:\\s*\\{[^{}]*?\"noul\"\\s*:\\s*(-?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?)");
    private static final Pattern ERROR_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([A-Za-z_]+)\"");

    private Json() {}

    static String quote(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** Reads every {@code "id": { ... "noul": p }} pair; works for bare and Cloudflare-wrapped ({@code result}) bodies. */
    static Map<String, Double> parseNoulAnswers(String body) {
        Map<String, Double> out = new HashMap<>();
        Matcher m = ANSWER.matcher(body);
        while (m.find()) {
            double p = Double.parseDouble(m.group(2));
            out.put(m.group(1), Math.max(0.0, Math.min(1.0, p)));
        }
        return out;
    }

    static String errorCode(String body) {
        Matcher m = ERROR_CODE.matcher(body == null ? "" : body);
        return m.find() ? m.group(1) : null;
    }
}
