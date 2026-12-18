package com.sandrox.puntivia.inspector;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Function;
import static com.sandrox.puntivia.inspector.R.string.*;

/** One editing surface owns its label, native editor, accessories and validation feedback. */
final class InspectorInputField extends LinearLayout {
    final EditText edit;
    private final InspectorViews ui;
    private final TextView label, unit, feedback;
    private final LinearLayout body;
    private final ImageButton clear, visibility;
    private boolean searching, secretVisible;
    private String problem, help = "";
    private Function<String, String> validation;

    InspectorInputField(InspectorViews ui, String title, String placeholder) {
        super(ui.context); this.ui = ui; setOrientation(VERTICAL);
        label = ui.text(13, ui.sub, true); label.setText(title);
        LayoutParams labelBounds = new LayoutParams(-1, -2); labelBounds.bottomMargin = ui.dp(6);
        addView(label, labelBounds);
        body = ui.row(); body.setPadding(ui.dp(14), 0, ui.dp(2), 0); body.setMinimumHeight(ui.dp(48));
        addView(body, new LayoutParams(-1, -2));
        edit = new EditText(ui.context) {
            @Override public void setError(CharSequence text) { error(text == null ? null : text.toString()); }
            @Override public void setError(CharSequence text, android.graphics.drawable.Drawable icon) { setError(text); }
            @Override public CharSequence getError() { return problem; }
        };
        edit.setTextSize(15); edit.setFontFeatureSettings("tnum"); edit.setTextColor(ui.ink); edit.setHintTextColor(ui.muted);
        edit.setBackgroundColor(Color.TRANSPARENT); edit.setPadding(0, ui.dp(12), 0, ui.dp(12));
        edit.setMinimumWidth(0); edit.setMinimumHeight(ui.dp(48)); edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setHint(placeholder); edit.setContentDescription(title); edit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            GradientDrawable cursor = new GradientDrawable(); cursor.setColor(ui.accent); cursor.setSize(ui.dp(2), ui.dp(22));
            edit.setTextCursorDrawable(cursor);
        }
        body.addView(edit, new LayoutParams(0, -2, 1));
        unit = ui.text(13, ui.sub, false); unit.setVisibility(GONE); unit.setPadding(ui.dp(8), 0, 0, 0);
        body.addView(unit, new LayoutParams(-2, -2));
        clear = accessory(R.drawable.pv_input_clear, pv_input_clear);
        clear.setOnClickListener(view -> { edit.setText(""); edit.requestFocus(); });
        visibility = accessory(R.drawable.pv_input_eye, pv_input_show); visibility.setVisibility(GONE);
        visibility.setOnClickListener(view -> {
            int start = edit.getSelectionStart(), end = edit.getSelectionEnd(); secretVisible = !secretVisible;
            edit.setTransformationMethod(secretVisible ? null : PasswordTransformationMethod.getInstance());
            edit.setSelection(Math.max(0, start), Math.max(0, end));
            visibility.setContentDescription(ui.s(secretVisible ? pv_input_hide : pv_input_show));
            visibility.setImageResource(secretVisible ? R.drawable.pv_input_eye_off : R.drawable.pv_input_eye);
        });
        feedback = ui.text(12, ui.sub, false); feedback.setVisibility(GONE);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams feedbackBounds = new LayoutParams(-1, -2); feedbackBounds.topMargin = ui.dp(6);
        addView(feedback, feedbackBounds);
        edit.setOnFocusChangeListener((view, focused) -> {
            if (!focused && edit.length() > 0) validate();
            update();
        });
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {}
            public void afterTextChanged(Editable text) {
                if (BaseInputConnection.getComposingSpanStart(text) < 0 && problem != null)
                    error(validation == null ? null : validation.apply(text.toString().trim()));
                update();
            }
        });
        edit.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE && action != EditorInfo.IME_ACTION_SEARCH) return false;
            if (validate()) {
                edit.clearFocus();
                ((InputMethodManager) ui.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(edit.getWindowToken(), 0);
            }
            return true;
        });
        update();
    }

    static InspectorInputField named(InspectorViews ui, int name) {
        String title = ui.s(name), placeholder = String.format(ui.s(pv_input_enter), title);
        InspectorInputField field = new InspectorInputField(ui, title, placeholder);
        if (name == pv_edit_coordinates || name == pv_coord_input || name == pv_vertices) {
            field.edit.setHint(ui.s(name == pv_vertices ? pv_input_vertices : pv_input_coordinate));
            field.validation(text -> coordinateError(ui, text, name == pv_vertices));
            if (name == pv_vertices) field.multiline();
        } else if (name == pv_latitude || name == pv_longitude) {
            double limit = name == pv_latitude ? 90 : 180;
            field.number(true, true, "°");
            field.edit.setHint(ui.s(name == pv_latitude ? pv_input_latitude : pv_input_longitude));
            field.validation(text -> inRange(text, -limit, limit, false) ? null : ui.s(name == pv_latitude ? pv_input_latitude : pv_input_longitude));
        } else if (name == pv_target_range) {
            // Request a number pad without a DigitsKeyListener silently turning pasted "1.5" into "15".
            field.edit.setRawInputType(InputType.TYPE_CLASS_NUMBER);
            field.edit.setHint(null);
            field.edit.setContentDescription(ui.s(pv_radius_metres));
            field.body.removeView(field.unit);
            field.unit.setText(pv_input_metres);
            field.unit.setVisibility(VISIBLE);
            field.body.addView(field.unit);
        } else if (name == pv_radius_metres) {
            field.number(true, false, ui.s(pv_input_metres));
            field.edit.setHint(ui.s(pv_input_positive_number));
            field.validation(text -> inRange(text, Double.MIN_VALUE, Float.MAX_VALUE, false)
                    ? null : ui.s(pv_input_positive_number));
        } else if (name == pv_count_input) {
            field.number(false, false, ""); field.edit.setHint(ui.s(pv_input_positive_integer));
            field.validation(text -> inRange(text, 1, Integer.MAX_VALUE, true) ? null : ui.s(pv_input_positive_integer));
        } else if (name == pv_seconds_unit) {
            field.number(true, false, ui.s(pv_input_seconds)); field.edit.setHint(ui.s(pv_input_seconds_value));
            field.validation(text -> validSeconds(text) ? null : ui.s(pv_input_seconds_value));
        } else if (name == pv_camera_zoom) {
            field.number(true, false, ""); field.edit.setHint(ui.s(pv_input_zoom));
            field.validation(text -> inRange(text, 4, 22, false) ? null : ui.s(pv_input_zoom));
        }
        return field;
    }
    InspectorInputField embedded() { body.setPadding(0,0,0,0); return this; }
    InspectorInputField withoutLabel() { label.setVisibility(GONE); return this; }
    InspectorInputField helper(String text) { help = text; update(); return this; }
    InspectorInputField validation(Function<String, String> check) { validation = check; return this; }
    InspectorInputField number(boolean decimal, boolean signed, String suffix) {
        edit.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0)
                | (signed ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        unit.setText(suffix); unit.setVisibility(suffix.isEmpty() ? GONE : VISIBLE); return this;
    }
    InspectorInputField secret() {
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        edit.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        visibility.setVisibility(VISIBLE); return this;
    }
    InspectorInputField multiline() {
        edit.setSingleLine(false); edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setMinLines(3); edit.setMaxLines(6); edit.setGravity(Gravity.TOP); edit.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        body.setGravity(Gravity.TOP); return this;
    }
    InspectorInputField search() {
        searching = true; withoutLabel(); edit.setImeOptions(EditorInfo.IME_ACTION_SEARCH); update();
        ImageView icon = ui.icon(R.drawable.pv_input_search, ui.sub);
        LayoutParams bounds = new LayoutParams(ui.dp(18), ui.dp(18)); bounds.rightMargin = ui.dp(10);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); body.addView(icon, 0, bounds); return this;
    }
    boolean validate() {
        error(validation == null ? null : validation.apply(edit.getText().toString().trim()));
        return problem == null;
    }
    void error(String text) { problem = text; if (feedback != null) update(); }
    private ImageButton accessory(int image, int description) {
        ImageButton button = new ImageButton(ui.context); button.setImageResource(image); button.setColorFilter(ui.accent);
        button.setContentDescription(ui.s(description)); button.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        button.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ui.dark ? 0x28ffffff : 0x14000000),
                null, ui.shape(Color.WHITE, 22, false)));
        body.addView(button, new LayoutParams(ui.dp(48), ui.dp(48))); return button;
    }
    private void update() {
        int line = problem != null ? ui.bad : edit.hasFocus() ? ui.accent : ui.controlLine;
        if (searching) {
            GradientDrawable search = ui.shape(ui.surface, 16, false);
            search.setStroke(edit.hasFocus() || problem != null ? ui.dp(1) : 1, line);
            body.setBackground(search);
        } else {
            body.setBackground(InspectorOptics.rule(line, edit.hasFocus() || problem != null ? ui.dp(2) : 1));
        }
        // Reserve room while typing. A resting field uses the full line, including its trailing unit.
        clear.setVisibility(!edit.hasFocus() ? GONE : edit.length() > 0 ? VISIBLE : INVISIBLE);
        String message = problem == null ? help : problem;
        feedback.setText(message); feedback.setTextColor(problem == null ? ui.sub : ui.bad);
        feedback.setVisibility(message.isEmpty() ? GONE : VISIBLE);
    }
    static boolean validSeconds(String text) {
        try { int ms = new java.math.BigDecimal(text).movePointRight(3).intValueExact(); return ms > 0; }
        catch (IllegalArgumentException | ArithmeticException error) { return false; }
    }
    static boolean validate(EditText edit) {
        return ((InspectorInputField) edit.getParent().getParent()).validate();
    }
    static boolean inRange(String text, double min, double max, boolean integer) {
        try { if (integer && !text.matches("[+-]?[0-9]+")) return false; double value = Double.parseDouble(text); return Double.isFinite(value) && value >= min && value <= max && (!integer || value == Math.rint(value)); }
        catch (NumberFormatException error) { return false; }
    }
    static String coordinateError(InspectorViews ui, String text, boolean multiple) {
        if (text.isEmpty()) return ui.s(pv_input_required);
        String[] lines = multiple ? text.split("\n") : new String[]{text};
        for (String line : lines) {
            try { InspectorCoordinateText.parse(line, com.sandrox.puntivia.location.CoordinateSystem.GCJ02); }
            catch (IllegalArgumentException error) { return ui.s(pv_input_coordinate_error); }
        }
        return null;
    }
}
