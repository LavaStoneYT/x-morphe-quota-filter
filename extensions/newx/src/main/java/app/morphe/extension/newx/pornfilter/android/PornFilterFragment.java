package app.morphe.extension.newx.pornfilter.android;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.Nullable;
import app.morphe.extension.crimera.settings.CustomScreenFragment;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;
import java.util.List;

/** Settings for the porn-trigger filter: threshold, API keys (encrypted), privacy disclosure and the hidden-post review list. */
public final class PornFilterFragment extends CustomScreenFragment {
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        Context context = requireContext();
        FilterRuntime rt = FilterRuntime.get();
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(SettingsUi.backgroundColor(context));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dpToPx(context, 16f);
        col.setPadding(pad, pad, pad, pad);
        scroll.addView(col, new ViewGroup.LayoutParams(-1, -2));
        int text = Theme.isDark(context) ? 0xFFFFFFFF : 0xFF000000;
        int muted = Theme.secondaryText(context);

        TextView disclosure = label(context,
                "Privacy: while this filter is on, the text, images and video clips of the posts you load - together with the posts "
                        + "they quote or reply to - are sent to Google (Gemini API, model gemini-decision-1) and to Cloudflare (Workers AI, "
                        + "models clef and clef-omni) to be scanned. Your keys are stored encrypted on this device. A built-in offline word "
                        + "list is checked first and its matches are never sent anywhere. Until a post has been scanned, and whenever "
                        + "scanning fails (no key, no network, error), it stays hidden.", text);
        disclosure.setTypeface(disclosure.getTypeface(), android.graphics.Typeface.BOLD);
        col.addView(disclosure);

        col.addView(label(context, "Hide when P(yes) is at least (0.01 - 1.00, default 0.10). Lower = stricter.", text));
        EditText threshold = field(context, Double.toString(rt.threshold()), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, text);
        col.addView(threshold);
        col.addView(label(context, "Gemini API key (Google AI Studio)" + saved(rt.hasSecret(FilterRuntime.K_GEMINI_KEY)), text));
        EditText gemini = field(context, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, text);
        col.addView(gemini);
        col.addView(label(context, "Cloudflare API token (Workers AI)" + saved(rt.hasSecret(FilterRuntime.K_CF_TOKEN)), text));
        EditText cfToken = field(context, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, text);
        col.addView(cfToken);
        col.addView(label(context, "Cloudflare account ID" + saved(rt.hasSecret(FilterRuntime.K_CF_ACCOUNT)), text));
        EditText cfAccount = field(context, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, text);
        col.addView(cfAccount);

        Button save = new Button(context);
        save.setText("Save");
        save.setOnClickListener(v -> {
            try {
                rt.setThreshold(Double.parseDouble(threshold.getText().toString().trim()));
            } catch (NumberFormatException ignored) {
                // keep the previous threshold
            }
            // blank fields keep the stored value, so a key is never echoed back into the UI
            if (!gemini.getText().toString().trim().isEmpty()) rt.setSecret(FilterRuntime.K_GEMINI_KEY, gemini.getText().toString().trim());
            if (!cfToken.getText().toString().trim().isEmpty()) rt.setSecret(FilterRuntime.K_CF_TOKEN, cfToken.getText().toString().trim());
            if (!cfAccount.getText().toString().trim().isEmpty()) rt.setSecret(FilterRuntime.K_CF_ACCOUNT, cfAccount.getText().toString().trim());
            gemini.setText("");
            cfToken.setText("");
            cfAccount.setText("");
            Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show();
        });
        col.addView(save);

        col.addView(label(context, "Hidden by filter (most recent). \u201CView anyway\u201D shows a post from the next refresh on.", text));
        List<String[]> hidden = rt.recentHidden();
        if (hidden.isEmpty()) col.addView(label(context, "Nothing hidden yet.", muted));
        for (String[] h : hidden) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.addView(label(context, h[1].isEmpty() ? "(media only)" : h[1], muted));
            Button view = new Button(context);
            view.setText("View anyway");
            view.setOnClickListener(v -> {
                rt.reveal(h[0]);
                row.setVisibility(View.GONE);
                Toast.makeText(context, "Will show on the next refresh", Toast.LENGTH_SHORT).show();
            });
            row.addView(view);
            col.addView(row);
        }
        return scroll;
    }

    private static String saved(boolean set) {
        return set ? " - saved (enter a new value to replace)" : " - not set";
    }

    private static EditText field(Context c, String value, int inputType, int color) {
        EditText e = new EditText(c);
        e.setInputType(inputType);
        e.setText(value);
        e.setTextColor(color);
        e.setSingleLine(true);
        return e;
    }

    private static TextView label(Context c, String s, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(0, Theme.dpToPx(c, 12f), 0, Theme.dpToPx(c, 4f));
        return t;
    }

    @Override
    public void onResume() {
        super.onResume();
        Activity activity = getActivity();
        if (activity instanceof NewXSettingsActivity settingsActivity) {
            settingsActivity.setPageTitle(StringRef.str("piko_newx_porn_filter_title"));
        }
    }
}
