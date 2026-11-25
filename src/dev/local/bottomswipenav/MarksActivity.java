package dev.local.bottomswipenav;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

public final class MarksActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout page;
    private TextView status;
    private Preview preview;
    private EditText color;
    private Switch haptics;
    private Switch backOnLeft;
    private SeekBar intensity;
    private boolean loading;
    private SeekBar opacity, length, thickness, gap;
    private final Runnable connect = new Runnable() {
        @Override public void run() {
            SharedPreferences next = ((NavigationApp) getApplication()).marks;
            if (prefs != next || status.length() == 0) {
                prefs = next;
                if (next != null) load();
                setControlsEnabled(next != null);
            }
            int mode = getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
            String hint = next == null ? "Connecting to LSPosed…"
                    : mode != 0 && getResources().getInteger(mode) != 0
                      ? "ColorOS Gestures is active. Select Buttons to use these marks."
                      : "Swipe up on a mark to navigate.";
            if (!hint.contentEquals(status.getText())) status.setText(hint);
            handler.postDelayed(this, 400);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff0c111b);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(12), dp(20), dp(22));
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        TextView title = label("Bottom Swipe", 34);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        page.addView(title);
        LinearLayout compatibility = new LinearLayout(this);
        compatibility.setGravity(Gravity.CENTER_VERTICAL);
        compatibility.setPadding(0, dp(8), 0, dp(2));
        LinearLayout oneplus = new LinearLayout(this);
        oneplus.setGravity(Gravity.CENTER_VERTICAL);
        oneplus.setPadding(dp(8), 0, dp(10), 0);
        oneplus.setBackground(badgeBackground(0xff22354c));
        oneplus.addView(brand("oneplus_mark", "OnePlus logo"), dp(17), dp(17));
        TextView device = label("OnePlus 16", 12);
        device.setPadding(dp(6), 0, 0, 0);
        oneplus.addView(device);
        compatibility.addView(oneplus, new LinearLayout.LayoutParams(-2, dp(28)));
        ImageView coloros = brand("coloros_mark", "ColorOS 17 logo");
        coloros.setPadding(dp(8), dp(6), dp(8), dp(6));
        coloros.setBackground(badgeBackground(0xffd7e8ff));
        LinearLayout.LayoutParams osSize = new LinearLayout.LayoutParams(dp(108), dp(28));
        osSize.leftMargin = dp(8);
        compatibility.addView(coloros, osSize);
        page.addView(compatibility);
        preview = new Preview();
        LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(-1, dp(126));
        previewSize.topMargin = dp(14);
        previewSize.bottomMargin = dp(14);
        page.addView(preview, previewSize);
        status = label("", 13);
        status.setTextColor(0xffa5b6cc);
        page.addView(status);

        LinearLayout actions = card("Button order");
        backOnLeft = new Switch(this);
        backOnLeft.setText("Back on the left");
        backOnLeft.setTextColor(0xffe8eaf0);
        backOnLeft.setPadding(0, dp(5), 0, dp(8));
        backOnLeft.setOnCheckedChangeListener((button, checked) -> {
            if (prefs != null && !loading) prefs.edit().putBoolean("backOnLeft", checked).apply();
            preview.invalidate();
        });
        actions.addView(backOnLeft);

        LinearLayout shapeCard = card("Appearance");
        opacity = slider(shapeCard, "Opacity", "opacity", 15, 100, "%");
        length = slider(shapeCard, "Mark length", "length", 24, 80, " dp");
        thickness = slider(shapeCard, "Thickness", "thickness", 10, 60, " dp");
        gap = slider(shapeCard, "Gap between marks", "gap", 4, 44, " dp");

        LinearLayout colorCard = card("Colour");
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        color = new EditText(this);
        color.setSingleLine();
        color.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        color.setImeOptions(EditorInfo.IME_ACTION_DONE);
        color.setTextColor(Color.WHITE);
        color.setHintTextColor(0xffb1b9c8);
        color.setHint("#RRGGBB");
        color.setContentDescription("Custom mark colour in hex");
        color.setOnEditorActionListener((field, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE && (event == null || event.getKeyCode() != KeyEvent.KEYCODE_ENTER)) {
                return false;
            }
            if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) applyColor();
            return true;
        });
        row.addView(color, new LinearLayout.LayoutParams(0, dp(49), 1));
        Button apply = new Button(this);
        apply.setText("Apply");
        apply.setOnClickListener(view -> applyColor());
        row.addView(apply);
        colorCard.addView(row);
        LinearLayout swatches = new LinearLayout(this);
        for (String hex : new String[]{"#FFFFFF", "#ADC6FF", "#6EDEC0", "#FFCC89", "#FF98B9"}) {
            Button swatch = new Button(this);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(Color.parseColor(hex));
            fill.setCornerRadius(dp(9));
            swatch.setBackground(fill);
            swatch.setContentDescription("Set colour " + hex);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, dp(42), 1);
            size.setMargins(dp(3), dp(7), dp(3), dp(7));
            swatches.addView(swatch, size);
            swatch.setOnClickListener(view -> {
                color.setText(hex);
                saveColor(hex);
            });
        }
        colorCard.addView(swatches);
        Button automatic = new Button(this);
        automatic.setText("Use system colour");
        automatic.setOnClickListener(view -> {
            color.setText("");
            saveColor("");
        });
        colorCard.addView(automatic);
        LinearLayout feedback = card("Swipe feedback");
        haptics = new Switch(this);
        haptics.setText("Haptic feedback");
        haptics.setTextColor(0xffe8eaf0);
        haptics.setPadding(0, dp(10), 0, dp(10));
        haptics.setOnCheckedChangeListener((button, checked) -> {
            if (prefs != null && !loading) prefs.edit().putBoolean("haptics", checked).apply();
            if (intensity != null) intensity.setEnabled(prefs != null && checked);
        });
        feedback.addView(haptics);
        intensity = slider(feedback, "Vibration intensity", "intensity", 15, 100, "%");
        setContentView(scroll);
        load();
    }

    private LinearLayout card(String name) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(13), dp(15), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xff151e2b);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0xff25354a);
        card.setBackground(bg);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(16);
        page.addView(card, size);
        TextView title = label(name, 19);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(0, 0, 0, dp(5));
        card.addView(title);
        return card;
    }

    private SeekBar slider(LinearLayout parent, String name, String key, int min, int max, String suffix) {
        LinearLayout labels = new LinearLayout(this);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.setPadding(0, dp(6), 0, 0);
        TextView heading = label(name, 15);
        labels.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView amount = label("", 13);
        amount.setTextColor(0xffa7c8ff);
        amount.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labels.addView(amount);
        parent.addView(labels);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setContentDescription(name);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xffadc6ff));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(0xffadc6ff));
        parent.addView(bar, new LinearLayout.LayoutParams(-1, dp(39)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            boolean tracking;
            @Override public void onProgressChanged(SeekBar source, int value, boolean fromUser) {
                String shown = key.equals("thickness") ? Float.toString(value / 10f) : Integer.toString(value);
                amount.setText(shown + suffix);
                preview.invalidate();
                if (fromUser && !tracking && prefs != null) prefs.edit().putInt(key, value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar source) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar source) {
                tracking = false;
                if (prefs != null) prefs.edit().putInt(key, source.getProgress()).apply();
            }
        });
        return bar;
    }

    private void applyColor() {
        if (prefs == null) return;
        String value = color.getText().toString().replaceAll("[\\p{Z}\\s]+", "").toUpperCase(Locale.ROOT);
        boolean androidHex = value.startsWith("0X");
        if (androidHex) value = value.substring(2);
        else if (value.startsWith("#")) value = value.substring(1);
        if (!value.matches("(?:[0-9A-F]{3}|[0-9A-F]{6}|[0-9A-F]{8})")) {
            color.setError("Enter a hex colour such as #ABC or #AABBCC");
            return;
        }
        if (value.length() == 3) {
            value = "" + value.charAt(0) + value.charAt(0) + value.charAt(1) + value.charAt(1)
                    + value.charAt(2) + value.charAt(2);
        }
        SharedPreferences.Editor changes = prefs.edit();
        if (value.length() == 8) {
            String alpha = androidHex ? value.substring(0, 2) : value.substring(6);
            int percent = Math.max(opacity.getMin(), Math.round(Integer.parseInt(alpha, 16) * 100f / 255));
            opacity.setProgress(percent);
            changes.putInt("opacity", percent);
            value = androidHex ? value.substring(2) : value.substring(0, 6);
        }
        String hex = "#" + value;
        changes.putString("color", hex).apply();
        color.setError(null);
        color.setText(hex);
        color.clearFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(color.getWindowToken(), 0);
        preview.invalidate();
    }

    private void saveColor(String value) {
        if (prefs != null) prefs.edit().putString("color", value).apply();
        preview.invalidate();
    }

    private void load() {
        MarkStyle style = MarkStyle.read(prefs);
        loading = true;
        try {
            opacity.setProgress(style.opacity());
            length.setProgress(style.length());
            thickness.setProgress(style.thickness());
            gap.setProgress(style.gap());
            color.setText(style.color());
            haptics.setChecked(style.haptics());
            intensity.setProgress(style.intensity());
            backOnLeft.setChecked(style.backOnLeft());
        } finally {
            loading = false;
        }
    }

    private void setControlsEnabled(boolean enabled) {
        for (SeekBar slider : new SeekBar[]{opacity, length, thickness, gap}) slider.setEnabled(enabled);
        haptics.setEnabled(enabled);
        intensity.setEnabled(enabled && haptics.isChecked());
        backOnLeft.setEnabled(enabled);
    }

    private TextView label(String text, int size) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(0xffe8eaf0);
        return label;
    }

    private GradientDrawable badgeBackground(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(8));
        return shape;
    }

    private ImageView brand(String name, String label) {
        ImageView image = new ImageView(this);
        image.setImageResource(getResources().getIdentifier(name, "drawable", getPackageName()));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription(label);
        return image;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onStart() { super.onStart(); handler.post(connect); }
    @Override protected void onStop() { handler.removeCallbacks(connect); super.onStop(); }

    private final class Preview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Preview() {
            super(MarksActivity.this);
            GradientDrawable surface = new GradientDrawable();
            surface.setColors(new int[]{0xff243b60, 0xff14263e, 0xff101c31});
            surface.setOrientation(GradientDrawable.Orientation.TL_BR);
            surface.setCornerRadius(dp(23));
            surface.setStroke(dp(1), 0xff395b87);
            setBackground(surface);
            setContentDescription("Preview of the three navigation marks");
        }

        @Override protected void onDraw(Canvas canvas) {
            if (gap == null || color == null) return;
            MarkStyle style = new MarkStyle(opacity.getProgress(), length.getProgress(), thickness.getProgress(),
                    gap.getProgress(), color.getText().toString(), haptics.isChecked(), intensity.getProgress(),
                    backOnLeft.isChecked());
            float density = Math.min(getResources().getDisplayMetrics().density, getWidth() / 355f);
            float step = style.step(getWidth(), density);
            String[] actions = style.backOnLeft() ? new String[]{"Back", "Home", "Recents"}
                    : new String[]{"Recents", "Home", "Back"};
            float labelStep = Math.max(step, getWidth() / 3.8f);
            paint.setShader(new LinearGradient(0, getHeight() * .1f, getWidth(), getHeight() * .65f,
                    0x50689dff, 0x03689dff, Shader.TileMode.CLAMP));
            paint.setStrokeWidth(dp(1));
            for (int curve = 0; curve < 5; curve++) {
                float y = getHeight() * .1f + dp(8) * curve;
                canvas.drawLine(dp(17), y, getWidth() - dp(17), y + dp(12), paint);
            }
            paint.setShader(null);
            for (int i = -1; i <= 1; i++) {
                float labelX = getWidth() / 2f + i * labelStep;
                float markX = getWidth() / 2f + i * step;
                float arrowY = getHeight() * .42f;
                paint.setColor(0xffa9cbff);
                paint.setStrokeWidth(dp(1.5f));
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(labelX, arrowY - dp(5), labelX, arrowY + dp(6), paint);
                canvas.drawLine(labelX, arrowY - dp(5), labelX - dp(4), arrowY - dp(1), paint);
                canvas.drawLine(labelX, arrowY - dp(5), labelX + dp(4), arrowY - dp(1), paint);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(dp(12));
                canvas.drawText(actions[i + 1], labelX, getHeight() * .63f, paint);
                style.draw(canvas, paint, markX, getHeight() * .80f, density, 0);
            }
        }
    }
}
