package app.morphe.extension.newx.pornfilter.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class ModelClientsTest {
    private static final List<ModelClient.Question> STD =
            Collections.singletonList(new ModelClient.Question("std", ModelClient.STANDARD_QUESTION));
    private static final HttpTransport HTTP = new HttpTransport.Default();

    private static String ok(double p) {
        return "{\"answers\":{\"std\":{\"type\":\"noul\",\"noul\":" + p + ",\"confidence\":0.9}},\"usage\":{}}";
    }

    private static void expectKind(ModelClient c, ModelException.Kind kind) {
        try {
            c.ask("POST:\nx", Collections.emptyList(), STD);
            fail("expected " + kind);
        } catch (ModelException e) {
            assertEquals(kind, e.kind);
        }
    }

    @Test public void geminiRequestShapeAndAnswer() throws Exception {
        try (MockServer s = new MockServer()) {
            s.handler = r -> new Object[] {200, ok(0.07)};
            GeminiDecisionClient g = new GeminiDecisionClient(s.base(), () -> "key-1", HTTP, 3000);
            byte[] img = {1, 2, 3, 4};
            Map<String, Double> a = g.ask("POST:\nhello \"quoted\"\nline2", Collections.singletonList(new ModelClient.Media("image/jpeg", img)), STD);
            assertEquals(0.07, a.get("std"), 1e-9);
            MockServer.Recorded r = s.log.get(0);
            assertEquals("/v1beta/decisions", r.path);
            assertEquals("key-1", r.headers.get("x-goog-api-key"));
            assertTrue(r.body.contains("\"model\":\"gemini-decision-1\""));
            assertTrue(r.body.contains("\"type\":\"text\",\"text\":\"POST:\\nhello \\\"quoted\\\"\\nline2\""));
            assertTrue(r.body.contains("\"type\":\"image\",\"data\":\"" + Base64.getEncoder().encodeToString(img) + "\",\"mime_type\":\"image/jpeg\""));
            assertTrue(r.body.contains("\"questions\":{\"std\":{\"type\":\"noul\",\"instructions\":\"" + ModelClient.STANDARD_QUESTION + "\"}}"));
        }
    }

    @Test public void geminiClassifiesFailures() throws Exception {
        try (MockServer s = new MockServer()) {
            GeminiDecisionClient g = new GeminiDecisionClient(s.base(), () -> "k", HTTP, 3000);
            s.handler = r -> new Object[] {400, "{\"error\":{\"code\":\"image_safety\",\"message\":\"blocked\"}}"};
            expectKind(g, ModelException.Kind.SAFETY_BLOCK);
            s.handler = r -> new Object[] {400, "{\"error\":{\"code\":\"invalid_argument\",\"message\":\"bad\"}}"};
            expectKind(g, ModelException.Kind.REJECTED);
            s.handler = r -> new Object[] {401, "{}"};
            expectKind(g, ModelException.Kind.REJECTED);
            s.handler = r -> new Object[] {429, "{}"};
            expectKind(g, ModelException.Kind.RETRYABLE);
            s.handler = r -> new Object[] {503, "{}"};
            expectKind(g, ModelException.Kind.RETRYABLE);
            s.handler = r -> new Object[] {200, "{\"answers\":{}}"};
            expectKind(g, ModelException.Kind.PARSE);
        }
    }

    @Test public void timeoutIsRetryable() throws Exception {
        try (MockServer s = new MockServer()) {
            s.handler = r -> {
                Thread.sleep(900);
                return new Object[] {200, ok(0.5)};
            };
            expectKind(new GeminiDecisionClient(s.base(), () -> "k", HTTP, 250), ModelException.Kind.RETRYABLE);
        }
    }

    @Test public void missingKeyFailsWithoutTouchingTheNetwork() throws Exception {
        try (MockServer s = new MockServer()) {
            expectKind(new GeminiDecisionClient(s.base(), () -> "", HTTP, 1000), ModelException.Kind.REJECTED);
            expectKind(new CloudflareDecisionClient(s.base(), "clef", () -> "t", () -> "", HTTP, 1000), ModelException.Kind.REJECTED);
            assertTrue(s.log.isEmpty());
        }
    }

    @Test public void cloudflareClefShapeAndWrappedAnswer() throws Exception {
        try (MockServer s = new MockServer()) {
            s.handler = r -> new Object[] {200, "{\"result\":{\"answers\":{\"std\":{\"type\":\"noul\",\"noul\":0.4}}},\"success\":true,\"errors\":[]}"};
            CloudflareDecisionClient c = new CloudflareDecisionClient(s.base(), "clef", () -> "tok", () -> "acct123", HTTP, 3000);
            Map<String, Double> a = c.ask("POST:\nhi", Collections.singletonList(new ModelClient.Media("image/png", new byte[] {9, 8})), STD);
            assertEquals(0.4, a.get("std"), 1e-9);
            MockServer.Recorded r = s.log.get(0);
            assertEquals("/client/v4/accounts/acct123/ai/run/@cf/cloudflare/clef", r.path);
            assertEquals("Bearer tok", r.headers.get("Authorization"));
            assertTrue(r.body.contains("\"model\":\"clef\""));
            assertTrue(r.body.contains("\"state\":\"POST:\\nhi\""));
            assertTrue(r.body.contains("\"images\":[\"data:image/png;base64,"));
            assertFalse(r.body.contains("\"videos\""));
        }
    }

    @Test public void clefOmniSendsVideosAsDataUrlsAndMultipleQuestions() throws Exception {
        try (MockServer s = new MockServer()) {
            s.handler = r -> new Object[] {200, "{\"result\":{\"answers\":{\"std\":{\"noul\":0.1},\"start\":{\"noul\":0.2}}}}"};
            CloudflareDecisionClient c = new CloudflareDecisionClient(s.base(), "clef-omni", () -> "tok", () -> "acct", HTTP, 3000);
            List<ModelClient.Question> two = Arrays.asList(
                    new ModelClient.Question("std", ModelClient.STANDARD_QUESTION),
                    new ModelClient.Question("start", ModelClient.START_QUESTION));
            Map<String, Double> a = c.ask("POST:\nclip", Collections.singletonList(new ModelClient.Media("video/mp4", new byte[] {1})), two);
            assertEquals(0.1, a.get("std"), 1e-9);
            assertEquals(0.2, a.get("start"), 1e-9);
            MockServer.Recorded r = s.log.get(0);
            assertTrue(r.path.endsWith("/ai/run/@cf/cloudflare/clef-omni"));
            assertTrue(r.body.contains("\"videos\":[\"data:video/mp4;base64,"));
            assertTrue(r.body.contains("\"start\":{\"type\":\"noul\",\"instructions\":\"" + ModelClient.START_QUESTION + "\"}"));
        }
    }

    @Test public void routerFallsBackToClefOnGeminiErrorButNotOnSafetyBlock() throws Exception {
        try (MockServer gem = new MockServer(); MockServer cf = new MockServer()) {
            cf.handler = r -> new Object[] {200, ok(0.03)};
            ModelRouter router = new ModelRouter(
                    new GeminiDecisionClient(gem.base(), () -> "k", HTTP, 3000),
                    new CloudflareDecisionClient(cf.base(), "clef", () -> "t", () -> "a", HTTP, 3000),
                    new CloudflareDecisionClient(cf.base(), "clef-omni", () -> "t", () -> "a", HTTP, 3000));
            for (int status : new int[] {500, 429}) {
                gem.handler = r -> new Object[] {status, "{}"};
                assertEquals(0.03, router.askTextOrImage("POST:\nx", Collections.emptyList(), STD).get("std"), 1e-9);
            }
            assertEquals(2, cf.log.size());
            gem.handler = r -> new Object[] {400, "{\"error\":{\"code\":\"prohibited_content\"}}"};
            try {
                router.askTextOrImage("POST:\nx", Collections.emptyList(), STD);
                fail("safety block must propagate");
            } catch (ModelException e) {
                assertEquals(ModelException.Kind.SAFETY_BLOCK, e.kind);
            }
            assertEquals("safety block must not trigger fallback", 2, cf.log.size());
        }
    }
}
