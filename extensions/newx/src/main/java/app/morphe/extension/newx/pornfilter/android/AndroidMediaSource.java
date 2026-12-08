package app.morphe.extension.newx.pornfilter.android;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import app.morphe.extension.newx.pornfilter.MediaRef;
import app.morphe.extension.newx.pornfilter.MediaSource;
import app.morphe.extension.newx.pornfilter.VideoRouting;
import app.morphe.extension.newx.pornfilter.model.ModelClient;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.UUID;

/**
 * Downloads media and shapes it to the model limits. Images use X's small rendition. A video uses the smallest MP4
 * rendition X offers (that is the downscale), and the requested section is cut out by copying samples (no re-encode),
 * so a section stays far below the 60 s / 16 MiB limit of clef-omni. GIFs on X are already MP4 and take the same path.
 */
final class AndroidMediaSource implements MediaSource {
    private static final int TIMEOUT_MS = 8_000;
    private static final long MAX_IMAGE_BYTES = 4L * 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 80L * 1024 * 1024;
    private static final long MAX_CLIP_BYTES = 16L * 1024 * 1024;
    private final File cacheDir;

    AndroidMediaSource(File cacheDir) {
        this.cacheDir = cacheDir;
    }

    @Override
    public ModelClient.Media image(String url) throws IOException {
        String small = url.contains("pbs.twimg.com/media/") && !url.contains("name=")
                ? url + (url.contains("?") ? "&" : "?") + "name=small" : url;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String type = download(small, out, MAX_IMAGE_BYTES);
        return new ModelClient.Media(type != null && type.startsWith("image/") ? type : "image/jpeg", out.toByteArray());
    }

    @Override
    public ModelClient.Media videoSection(MediaRef media, VideoRouting.Section section) throws IOException {
        MediaRef.Variant v = media.smallestMp4();
        if (v == null) throw new IOException("no MP4 rendition available");
        File src = new File(cacheDir, "pf-" + UUID.randomUUID() + ".mp4");
        File dst = new File(cacheDir, "pf-" + UUID.randomUUID() + "-clip.mp4");
        try {
            try (OutputStream os = new FileOutputStream(src)) {
                download(v.url, os, MAX_DOWNLOAD_BYTES);
            }
            trim(src, dst, section.startMs * 1000L, section.endMs < 0 ? -1 : section.endMs * 1000L);
            if (dst.length() > MAX_CLIP_BYTES) throw new IOException("clip exceeds the model size limit");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) dst.length());
            try (InputStream in = new FileInputStream(dst)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bytes.write(buf, 0, n);
            }
            return new ModelClient.Media("video/mp4", bytes.toByteArray());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            src.delete();
            //noinspection ResultOfMethodCallIgnored
            dst.delete();
        }
    }

    private static String download(String url, OutputStream out, long maxBytes) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            long total = 0;
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > maxBytes) throw new IOException("media too large");
                    out.write(buf, 0, n);
                }
            }
            return c.getContentType();
        } finally {
            c.disconnect();
        }
    }

    /** Copies samples between startUs and endUs (endUs < 0 = to the end) into a new MP4 without re-encoding. */
    private static void trim(File src, File dst, long startUs, long endUs) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        boolean started = false;
        try {
            ex.setDataSource(src.getAbsolutePath());
            mux = new MediaMuxer(dst.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int tracks = ex.getTrackCount();
            int[] map = new int[tracks];
            for (int i = 0; i < tracks; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) {
                    ex.selectTrack(i);
                    map[i] = mux.addTrack(f);
                } else {
                    map[i] = -1;
                }
            }
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            mux.start();
            started = true;
            ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long base = -1;
            while (true) {
                buf.clear();
                int size = ex.readSampleData(buf, 0);
                if (size < 0) break;
                long t = ex.getSampleTime();
                if (endUs >= 0 && t > endUs) break;
                if (base < 0) base = t;
                int track = ex.getSampleTrackIndex();
                if (track >= 0 && map[track] >= 0) {
                    info.offset = 0;
                    info.size = size;
                    info.presentationTimeUs = Math.max(0, t - base);
                    info.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    mux.writeSampleData(map[track], buf, info);
                }
                ex.advance();
            }
        } catch (RuntimeException e) {
            throw new IOException("could not trim video", e);
        } finally {
            ex.release();
            if (mux != null) {
                try {
                    if (started) mux.stop();
                } catch (RuntimeException ignored) {
                    // nothing was written
                }
                mux.release();
            }
        }
    }
}
