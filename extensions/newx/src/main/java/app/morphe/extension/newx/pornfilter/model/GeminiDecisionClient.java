package app.morphe.extension.newx.pornfilter.model;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Google AI Studio "Decisions API" with {@code gemini-decision-1}: POST {base}/v1beta/decisions, header
 * {@code x-goog-api-key}, yes/no questions of type {@code noul}, answers under {@code answers.<id>.noul} (0.01..0.99).
 * A 400 whose error code is a safety code means the provider blocked the input itself.
 */
public final class GeminiDecisionClient implements ModelClient {
    public static final String DEFAULT_BASE = "https://generativelanguage.googleapis.com";
    public static final String MODEL = "gemini-decision-1";
    private static final Set<String> SAFETY_CODES = new HashSet<>(Arrays.asList(
            "safety", "prohibited_content", "blocklist", "image_safety", "content_blocked"));

    private final String baseUrl;
    private final Supplier<String> apiKey;
    private final HttpTransport transport;
    private final int timeoutMs;

    public GeminiDecisionClient(String baseUrl, Supplier<String> apiKey, HttpTransport transport, int timeoutMs) {
        this.baseUrl = baseUrl == null || baseUrl.isEmpty() ? DEFAULT_BASE : baseUrl;
        this.apiKey = apiKey;
        this.transport = transport;
        this.timeoutMs = timeoutMs;
    }

    @Override
    public Map<String, Double> ask(String context, List<Media> media, List<Question> questions) throws ModelException {
        String key = apiKey.get();
        if (key == null || key.isEmpty()) throw new ModelException(ModelException.Kind.REJECTED, "no Gemini API key configured");
        StringBuilder body = new StringBuilder("{\"model\":").append(Json.quote(MODEL)).append(",\"input\":[");
        body.append("{\"type\":\"text\",\"text\":").append(Json.quote(context)).append('}');
        for (Media m : media) {
            body.append(",{\"type\":\"image\",\"data\":").append(Json.quote(Base64.getEncoder().encodeToString(m.bytes)))
                    .append(",\"mime_type\":").append(Json.quote(m.mimeType)).append('}');
        }
        body.append("],\"questions\":{");
        for (int i = 0; i < questions.size(); i++) {
            if (i > 0) body.append(',');
            body.append(Json.quote(questions.get(i).id)).append(":{\"type\":\"noul\",\"instructions\":")
                    .append(Json.quote(questions.get(i).text)).append('}');
        }
        body.append("}}");

        Map<String, String> headers = new HashMap<>();
        headers.put("x-goog-api-key", key);
        headers.put("Content-Type", "application/json");
        HttpTransport.Response r;
        try {
            r = transport.post(baseUrl + "/v1beta/decisions", headers, body.toString(), timeoutMs);
        } catch (SocketTimeoutException e) {
            throw new ModelException(ModelException.Kind.RETRYABLE, "Gemini timeout", e);
        } catch (IOException e) {
            throw new ModelException(ModelException.Kind.RETRYABLE, "Gemini IO error", e);
        }
        if (r.status == 429 || r.status >= 500) throw new ModelException(ModelException.Kind.RETRYABLE, "Gemini HTTP " + r.status);
        if (r.status == 400 && SAFETY_CODES.contains(Json.errorCode(r.body))) {
            throw new ModelException(ModelException.Kind.SAFETY_BLOCK, "Gemini safety block: " + Json.errorCode(r.body));
        }
        if (r.status >= 400) throw new ModelException(ModelException.Kind.REJECTED, "Gemini HTTP " + r.status);
        Map<String, Double> answers = Json.parseNoulAnswers(r.body);
        for (Question q : questions) {
            if (!answers.containsKey(q.id)) throw new ModelException(ModelException.Kind.PARSE, "Gemini answer missing for " + q.id);
        }
        return answers;
    }
}
