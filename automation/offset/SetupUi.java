package local.mocha.offset;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

final class SetupUi {
    private SetupUi() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static ScrollView scroll(Activity activity, LinearLayout box) {
        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(Colors.base);
        scroll.setFillViewport(true);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 24);
        box.setPadding(pad, dp(activity, 28), pad, dp(activity, 32));
        scroll.addView(box);
        return scroll;
    }

    static void header(LinearLayout box, String title, String subtitle) {
        Context c = box.getContext();
        TextView eyebrow = new TextView(c);
        eyebrow.setText("DROIDRICE");
        eyebrow.setTextSize(12);
        eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        eyebrow.setLetterSpacing(0.16f);
        eyebrow.setTextColor(Colors.mauve);
        box.addView(eyebrow);
        TextView heading = new TextView(c);
        heading.setText(title);
        heading.setTextSize(30);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(Colors.text);
        heading.setPadding(0, dp(c, 4), 0, dp(c, 4));
        box.addView(heading);
        TextView detail = new TextView(c);
        detail.setText(subtitle);
        detail.setTextSize(16);
        detail.setTextColor(Colors.subtext);
        detail.setLineSpacing(0, 1.12f);
        detail.setPadding(0, 0, 0, dp(c, 18));
        box.addView(detail);
    }

    static void section(LinearLayout box, String label) {
        Context c = box.getContext();
        TextView view = new TextView(c);
        view.setText(label.toUpperCase(Locale.ENGLISH));
        view.setTextSize(13);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setLetterSpacing(0.1f);
        view.setTextColor(Colors.mauve);
        view.setPadding(dp(c, 4), dp(c, 8), 0, dp(c, 8));
        box.addView(view);
    }

    static LinearLayout card(LinearLayout parent) {
        Context c = parent.getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Colors.surface);
        background.setCornerRadius(dp(c, 20));
        background.setStroke(dp(c, 1), 0x22CDD6F4);
        card.setBackground(background);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(c, 14);
        parent.addView(card, params);
        return card;
    }

    static TextView cardTitle(LinearLayout parent, String text) {
        Context c = parent.getContext();
        TextView view = new TextView(c);
        view.setText(text);
        view.setTextSize(19);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(Colors.text);
        view.setPadding(0, 0, 0, dp(c, 4));
        parent.addView(view);
        return view;
    }

    static TextView status(LinearLayout parent, String text) {
        Context c = parent.getContext();
        TextView view = new TextView(c);
        view.setText(text);
        view.setTextSize(15);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setTextColor(Colors.subtext);
        view.setPadding(0, 0, 0, dp(c, 6));
        parent.addView(view);
        return view;
    }

    static TextView body(LinearLayout parent, String text) {
        Context c = parent.getContext();
        TextView view = new TextView(c);
        view.setText(text);
        view.setTextSize(15);
        view.setTextColor(Colors.subtext);
        view.setLineSpacing(0, 1.16f);
        view.setPadding(0, 0, 0, dp(c, 12));
        parent.addView(view);
        return view;
    }

    static Button button(LinearLayout parent, String text, boolean primary, View.OnClickListener click) {
        Context c = parent.getContext();
        Button button = new Button(c);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(primary ? Colors.crust : Colors.mauve);
        button.setMinHeight(dp(c, 48));
        button.setMinimumHeight(dp(c, 48));
        button.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(primary ? Colors.mauve : Colors.base);
        shape.setCornerRadius(dp(c, 14));
        if (!primary) shape.setStroke(dp(c, 1), Colors.mauve);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        button.setOnClickListener(click);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(c, 4);
        params.bottomMargin = dp(c, 2);
        parent.addView(button, params);
        return button;
    }

    static EditText input(LinearLayout parent, String hint, boolean password) {
        Context c = parent.getContext();
        EditText input = new EditText(c);
        input.setHint(hint);
        input.setTextColor(Colors.text);
        input.setHintTextColor(Colors.subtext);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | (password
                ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        input.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Colors.base);
        background.setCornerRadius(dp(c, 12));
        background.setStroke(dp(c, 1), Colors.surface);
        input.setBackground(background);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(c, 10);
        parent.addView(input, params);
        return input;
    }

    static CheckBox check(LinearLayout parent, String text) {
        Context c = parent.getContext();
        CheckBox check = new CheckBox(c);
        check.setText(text);
        check.setTextColor(Colors.text);
        check.setTextSize(16);
        check.setButtonTintList(ColorStateList.valueOf(Colors.mauve));
        check.setPadding(0, dp(c, 6), 0, dp(c, 6));
        parent.addView(check);
        return check;
    }
}
