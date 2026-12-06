package app.morphe.extension.newx.pornfilter;

import app.morphe.extension.newx.pornfilter.model.ModelClient;
import java.io.IOException;

/** Fetches media bytes in the form the models accept (kept behind an interface: the Android side does the transcoding). */
public interface MediaSource {
    /** A small rendition of an image, as PNG/JPEG/WebP bytes. */
    ModelClient.Media image(String url) throws IOException;

    /** One section of a video, trimmed to the model limit (60 s, 16 MiB, MP4/WebM). */
    ModelClient.Media videoSection(MediaRef media, VideoRouting.Section section) throws IOException;
}
