package app.morphe.extension.newx.pornfilter.model;

import java.util.List;
import java.util.Map;

/**
 * Text and images go to gemini-decision-1 and fall back to clef on any error, timeout, 429 or 5xx; a provider
 * safety block is a verdict, not an error, so it is not retried or re-asked. GIFs and videos go to clef-omni.
 */
public final class ModelRouter {
    private final ModelClient gemini;
    private final ModelClient clef;
    private final ModelClient omni;

    public ModelRouter(ModelClient gemini, ModelClient clef, ModelClient omni) {
        this.gemini = gemini;
        this.clef = clef;
        this.omni = omni;
    }

    public Map<String, Double> askTextOrImage(String context, List<ModelClient.Media> images, List<ModelClient.Question> questions)
            throws ModelException {
        try {
            return gemini.ask(context, images, questions);
        } catch (ModelException primary) {
            if (primary.kind == ModelException.Kind.SAFETY_BLOCK) throw primary;
            return clef.ask(context, images, questions);
        }
    }

    public Map<String, Double> askVideo(String context, ModelClient.Media video, List<ModelClient.Question> questions)
            throws ModelException {
        return omni.ask(context, java.util.Collections.singletonList(video), questions);
    }
}
