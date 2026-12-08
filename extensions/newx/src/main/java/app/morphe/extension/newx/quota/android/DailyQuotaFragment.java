package app.morphe.extension.newx.quota.android;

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
import app.morphe.extension.newx.quota.Surface;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;

/** Settings screen for the daily post quota: posts per day for Home and Search (0 = off). */
public final class DailyQuotaFragment extends CustomScreenFragment {
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        Context context = requireContext();
        QuotaRuntime rt = QuotaRuntime.get();
        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(SettingsUi.backgroundColor(context));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dpToPx(context, 16f);
        col.setPadding(pad, pad, pad, pad);
        scroll.addView(col, new ViewGroup.LayoutParams(-1, -2));
        int text = Theme.isDark(context) ? 0xFFFFFFFF : 0xFF000000;

        col.addView(label(context, "Posts per day on Home (For You and Following share one count). 0 = off.", text));
        EditText home = number(context, rt.quotaFor(Surface.HOME), text);
        col.addView(home);
        col.addView(label(context, "Posts per day on Search. 0 = off.", text));
        EditText search = number(context, rt.quotaFor(Surface.SEARCH), text);
        col.addView(search);

        TextView status = label(context, status(rt), Theme.secondaryText(context));
        col.addView(status);
        Button save = new Button(context);
        save.setText("Save");
        save.setOnClickListener(v -> {
            rt.setQuota(Surface.HOME, parse(home));
            rt.setQuota(Surface.SEARCH, parse(search));
            status.setText(status(rt));
            Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show();
        });
        col.addView(save);
        col.addView(label(context,
                "Each unique post counts once, when it is shown. Posts hidden by the porn-trigger filter never count, even after "
                        + "\u201CView anyway\u201D. The count and its date are kept on this device and reset when the local date changes. "
                        + "At the limit the timeline stops loading more posts (refreshing does not help) and a \u201CYou\u2019ve reached the end\u201D "
                        + "card appears.", Theme.secondaryText(context)));
        return scroll;
    }

    private static String status(QuotaRuntime rt) {
        return "Today: Home " + rt.countToday(Surface.HOME) + " / " + limit(rt.quotaFor(Surface.HOME))
                + ", Search " + rt.countToday(Surface.SEARCH) + " / " + limit(rt.quotaFor(Surface.SEARCH));
    }

    private static String limit(int q) {
        return q <= 0 ? "off" : String.valueOf(q);
    }

    private static int parse(EditText e) {
        try {
            return Math.max(0, Integer.parseInt(e.getText().toString().trim()));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private static EditText number(Context c, int value, int color) {
        EditText e = new EditText(c);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(value));
        e.setTextColor(color);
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
            settingsActivity.setPageTitle(StringRef.str("piko_newx_daily_quota_title"));
        }
    }
}
