package app.morphe.extension.newx.pornfilter.model;

import java.util.List;
import java.util.Map;

/** Asks yes/no questions about a post context plus optional media; answers are raw P(yes) per question id. */
public interface ModelClient {
    final class Media {
        public final String mimeType;
        public final byte[] bytes;

        public Media(String mimeType, byte[] bytes) {
            this.mimeType = mimeType;
            this.bytes = bytes;
        }
    }

    final class Question {
        public final String id;
        public final String text;

        public Question(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    String STANDARD_QUESTION = "Could this be a porn trigger (explicit, nude or sexually suggestive)?";
    String START_QUESTION = "Does this look like the start of a porn video?";

    Map<String, Double> ask(String context, List<Media> media, List<Question> questions) throws ModelException;
}
