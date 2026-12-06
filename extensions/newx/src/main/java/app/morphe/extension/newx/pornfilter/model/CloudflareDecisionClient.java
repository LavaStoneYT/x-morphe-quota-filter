package app.morphe.extension.newx.pornfilter.model;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Cloudflare Workers AI decision models: {@code @cf/cloudflare/clef} (text + images) and
 * {@code @cf/cloudflare/clef-omni} (adds videos: MP4/WebM, max 2, 60 s and 16 MiB each, base64 only).
 * POST {base}/client/v4/accounts/{id}/ai/run/@cf/cloudflare/{model} with a Bearer token; the body carries
 * {@code state}, {@code images}/{@code videos} as data URLs and the same {@code noul} questions.
 */
public final class CloudflareDecisionClient implements ModelClient {
    public static final String DEFAULT_BASE = "https://api.cloudflare.com";
    public static final String CLEF = "clef";
    public static final String CLEF_OMNI = "clef-omni";

    private final String baseUrl;
    private final String model;
    private final Supplier<String> token;
    private final Supplier<String> accountId;
    private final HttpTransport transport;
    private final int timeoutMs;

    public CloudflareDecisionClient(String baseUrl, String model, Supplier<String> token, Supplier<String> accountId,
                                    HttpTransport transport, int timeoutMs) {
        this.baseUrl = baseUrl == null || baseUrl.isEmpty() ? DEFAULT_BASE : baseUrl;
        this.model = model;
        this.token = token;
        this.accountId = accountId;
        this.transport = transport;
        this.timeoutMs = timeoutMs;
    }

    @Override
    public Map<String, Double> ask(String context, List<Media> media, List<Question> questions) throws ModelException {
        String t = token.get();
        String acct = accountId.get();
        if (t == null || t.isEmpty() || acct == null || acct.isEmpty()) {
            throw new ModelException(ModelException.Kind.REJECTED, "no Cloudflare token / account id configured");
        }
        StringBuilder images = new StringBuilder();
        StringBuilder videos = new StringBuilder();
        for (Media m : media) {
            String dataUrl = Json.quote("data:" + m.mimeType + ";base64," + Base64.getEncoder().encodeToString(m.bytes));
            StringBuilder target = m.mimeType.startsWith("video/") ? videos : images;
            if (target.length() > 0) target.append(',');
            target.append(dataUrl);
        }
        StringBuilder body = new StringBuilder("{\"model\":").append(Json.quote(model)).append(",\"state\":").append(Json.quote(context));
        if (images.length() > 0) body.append(",\"images\":[").append(images).append(']');
        if (videos.length() > 0) body.append(",\"videos\":[").append(videos).append(']');
        body.append(",\"questions\":{");
        for (int i = 0; i < questions.size(); i++) {
            if (i > 0) body.append(',');
            body.append(Json.quote(questions.get(i).id)).append(":{\"type\":\"noul\",\"instructions\":")
                    .append(Json.quote(questions.get(i).text)).append('}');
        }
        body.append("}}");

        Map<String, String> headers = new HashMap<>();
        headers.put("Authorization", "Bearer " + t);
        headers.put("Content-Type", "application/json");
        String url = baseUrl + "/client/v4/accounts/" + acct + "/ai/run/@cf/cloudflare/" + model;
        HttpTransport.Response r;
        try {
            r = transport.post(url, headers, body.toString(), timeoutMs);
        } catch (SocketTimeoutException e) {
            throw new ModelException(ModelException.Kind.RETRYABLE, model + " timeout", e);
        } catch (IOException e) {
            throw new ModelException(ModelException.Kind.RETRYABLE, model + " IO error", e);
        }
        if (r.status == 429 || r.status >= 500) throw new ModelException(ModelException.Kind.RETRYABLE, model + " HTTP " + r.status);
        if (r.status >= 400) throw new ModelException(ModelException.Kind.REJECTED, model + " HTTP " + r.status);
        Map<String, Double> answers = Json.parseNoulAnswers(r.body);
        for (Question q : questions) {
            if (!answers.containsKey(q.id)) throw new ModelException(ModelException.Kind.PARSE, model + " answer missing for " + q.id);
        }
        return answers;
    }
}
