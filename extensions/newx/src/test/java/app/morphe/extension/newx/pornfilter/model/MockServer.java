package app.morphe.extension.newx.pornfilter.model;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A local HTTP server that records every request (path, headers, body) and answers from a script. */
public final class MockServer implements AutoCloseable {
    public static final class Recorded {
        public final String path;
        public final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        public final String body;

        Recorded(String path, String body) {
            this.path = path;
            this.body = body;
        }
    }

    public interface Handler {
        /** Returns {status, body}. */
        Object[] respond(Recorded request) throws Exception;
    }

    public final List<Recorded> log = Collections.synchronizedList(new ArrayList<>());
    private final HttpServer server;
    public volatile Handler handler = r -> new Object[] {200, "{}"};

    public MockServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            Recorded rec = new Recorded(ex.getRequestURI().getPath(), read(ex.getRequestBody()));
            ex.getRequestHeaders().forEach((k, v) -> rec.headers.put(k, v.get(0)));
            log.add(rec);
            int status;
            String body;
            try {
                Object[] r = handler.respond(rec);
                status = (Integer) r[0];
                body = (String) r[1];
            } catch (Exception e) {
                status = 500;
                body = "{}";
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            try {
                ex.sendResponseHeaders(status, out.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(out);
                }
            } catch (IOException ignored) {
                // client gave up (timeout test)
            }
        });
        server.start();
    }

    public String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
