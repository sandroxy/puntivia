package com.sandrox.puntivia.inspector;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import java.util.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A sheet-local transaction. Only Confirm publishes its valid values to the page. */
final class InspectorParameterEditor {
    enum Field { COORDINATE, DEADLINE, STALE }
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorLocationConfiguration source, working;
    private final InspectorParameterText text;
    final InspectorSheet sheet;
    private final TextView problem;
    private final Option option;
    boolean confirmed;

    InspectorParameterEditor(PuntiviaInspectorActivity host, InspectorToolLayout layout, Option option, Field field, Runnable closed) {
        this.host = host; this.layout = layout; this.option = option;
        source = host.configuration; working = source.workingCopy(); text = new InspectorParameterText(host);
        String title = option != null ? text.editorTitle(option) : s(field == Field.COORDINATE ? pv_crs_label : field == Field.DEADLINE ? pv_new_fix_deadline : pv_stale_interval);
        sheet = new InspectorSheet(host.ui, title);
        if (option != null) renderEditor(sheet.content, option);
        else if (field == Field.COORDINATE) {
            sheet.content.addView(new InspectorChoiceOptions(layout, new String[]{InspectorCoordinateText.systemName(CoordinateSystem.GCJ02), InspectorCoordinateText.systemName(CoordinateSystem.BD09LL)}, new String[]{"system", "systemBD"}, null,
                working.coordinate == CoordinateSystem.GCJ02 ? 0 : 1, index -> working.coordinate = index == 0 ? CoordinateSystem.GCJ02 : CoordinateSystem.BD09LL));
            editorNote(sheet.content, s(pv_coordinate_apply_hint));
        } else if (field == Field.DEADLINE) {
            seconds(sheet.content, pv_new_fix_deadline, "firstDeadline", working.deadline, value -> working.deadline = value);
            editorNote(sheet.content, s(pv_first_wait_help));
        } else {
            LinearLayout duration = host.ui.column();
            layout.toggle(sheet.content, s(pv_stale_interval), "", "staleMode", working.checksStale, enabled -> {
                working.checksStale = enabled; duration.setVisibility(enabled ? View.VISIBLE : View.GONE);
            });
            seconds(duration, pv_stale_duration, "staleSeconds", working.stale, value -> working.stale = value);
            duration.setVisibility(working.checksStale ? View.VISIBLE : View.GONE); sheet.content.addView(duration);
            editorNote(sheet.content, s(pv_stale_help));
        }
        problem = layout.text("", 12, host.ui.bad, false); problem.setVisibility(View.GONE); sheet.content.addView(problem);
        sheet.confirmAction(this::confirm);
        sheet.onDismissRequest(this::requestDismiss);
        sheet.onDismiss(closed);
    }
    private String s(int id) { return host.ui.s(id); }
    private String label(Option key) { return text.label(key); }
    private String display(Option key, String raw) { return text.display(key, raw); }
    private boolean chinese() { return host.ui.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh"); }
    private Map<Option, String> preview() { return InspectorLocationConfiguration.values(working.draft, host.runtime.coordinateSystem); }
    private void confirm() {
        if (!validate(sheet.content) || !working.confirmInputs() || !working.timingValid()) return;
        String dependency = working.dependencyProblem(host.runtime.coordinateSystem);
        if (dependency != null) {
            problem.setText(s(dependency.equals("proxyPort") ? pv_proxy_port_required : pv_notification_interval_invalid));
            problem.setVisibility(View.VISIBLE); return;
        }
        source.accept(working); confirmed = true; sheet.dialog.dismiss();
    }
    private boolean validate(View view) {
        if (view.getVisibility() != View.VISIBLE) return true;
        if (view instanceof EditText) return InspectorInputField.validate((EditText) view);
        boolean valid = true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) valid &= validate(((ViewGroup) view).getChildAt(i));
        return valid;
    }
    private void requestDismiss() {
        boolean dirty = false;
        if (option == Option.PROXY_HOST || option == Option.AUTO_NOTIFY) {
            for (Option key : Option.values()) if (!working.input(key, host.runtime.coordinateSystem).equals(source.input(key, host.runtime.coordinateSystem))) { dirty = true; break; }
        }
        if (!dirty) { sheet.dialog.dismiss(); return; }
        InspectorDialog prompt = new InspectorDialog(host.ui);
        prompt.setTitle(s(pv_discard_edits_title)); prompt.setMessage(s(pv_discard_edits_message));
        prompt.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, s(pv_continue_editing), false, null);
        prompt.setButton(android.content.DialogInterface.BUTTON_POSITIVE, s(pv_discard_edits), true, (d, which) -> sheet.dialog.dismiss());
        prompt.show();
    }
    private void seconds(LinearLayout content, int title, String id, String value, Consumer<String> changed) {
        InspectorInputField input = new InspectorInputField(host.ui, s(title), s(pv_input_seconds_value));
        input.number(true, false, s(pv_input_seconds)); input.edit.setTag("puntivia." + id); input.edit.setText(value);
        input.validation(raw -> {
            try { InspectorLocationConfiguration.millis(raw); return null; }
            catch (IllegalArgumentException | ArithmeticException error) { return s(pv_input_seconds_value); }
        });
        input.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { changed.accept(s.toString()); }
            public void afterTextChanged(Editable value) {}
        });
        content.addView(input);
    }
    private void editorNote(LinearLayout content, String text) {
        if (text.isEmpty()) return;
        TextView note = layout.text(text, 12, host.ui.sub, false);
        note.setPadding(0, host.ui.dp(8), 0, host.ui.dp(8)); content.addView(note);
    }
    private void renderEditor(LinearLayout content, Option key) {
        content.removeAllViews();
        if (key == Option.AUTO_NOTIFY) {
            boolean enabled = "true".equals(preview().get(key));
            layout.toggle(content, s(pv_enable_auto_notify), "", "settingChoice", enabled, checked -> {
                working.finishInputs(); working.edit(key, checked ? "true" : "false"); renderEditor(content, key); if (problem != null) { problem.setVisibility(View.GONE); content.addView(problem); }
            });
            if (enabled) for (Option child : new Option[]{Option.AUTO_MIN_MS, Option.AUTO_MAX_MS, Option.AUTO_DISTANCE_M, Option.AUTO_SENSITIVITY})
                field(content, child, true);
            else editorNote(content, s(pv_enable_notification_first));
        } else if (key == Option.PROXY_HOST) {
            for (Option child : new Option[]{Option.PROXY_HOST, Option.PROXY_PORT, Option.PROXY_USER, Option.PROXY_PASSWORD}) field(content, child, true);
            editorNote(content, s(pv_proxy_port_required));
        } else field(content, key, false);
    }
    private String fieldTitle(Option key, boolean grouped) {
        if (!grouped) return label(key);
        switch (key) {
            case AUTO_MIN_MS: return s(pv_minimum_interval);
            case AUTO_MAX_MS: return s(pv_maximum_interval);
            case AUTO_DISTANCE_M: return s(pv_minimum_distance);
            case AUTO_SENSITIVITY: return s(pv_notification_sensitivity);
            default: return label(key);
        }
    }
    private void field(LinearLayout content, Option key, boolean grouped) {
        Map<Option, String> values = preview();
        String title = fieldTitle(key, grouped);
        if (grouped) layout.gap(content, 12);
        if (key.domain.contains("|")) {
            if (grouped) content.addView(layout.text(title, 13, host.ui.sub, true));
            String[] choices = key == Option.FIRST_FIX ? new String[]{"ACCURACY_IN_FIRST_LOC", "SPEED_IN_FIRST_LOC"} : key.choices();
            String[] names = new String[choices.length], ids = new String[choices.length];
            int selected = -1;
            for (int index = 0; index < choices.length; index++) {
                names[index] = display(key, choices[index]); ids[index] = "choice." + choices[index];
                if (choices[index].equals(values.get(key))) selected = index;
            }
            content.addView(new InspectorChoiceOptions(layout, names, ids, null, selected,
                index -> working.edit(key, choices[index])));
            if (key == Option.PURPOSE) editorNote(content, s(pv_purpose_help));
        } else if (key.domain.equals("bool")) {
            // An unreadable SDK value must not be represented as an off switch.
            content.addView(new InspectorChoiceOptions(layout, new String[]{s(pv_on_label), s(pv_off_label)},
                new String[]{"choice.true", "choice.false"}, null, -1, index -> working.edit(key, index == 0 ? "true" : "false")));
        } else {
            InspectorInputField inputField = new InspectorInputField(host.ui, title, key.isPrivate() ? s(pv_input_private) : String.format(s(pv_input_enter), title));
            if (!grouped) inputField.withoutLabel();
            EditText input = inputField.edit; input.setTag("puntivia.settingInput" + (grouped ? "." + key.name() : ""));
            boolean number = key.domain.contains(":"), seconds = key.domain.startsWith("ms:");
            if (number) {
                String[] range = key.domain.split(":");
                inputField.number(seconds, false, seconds ? s(pv_input_seconds) : range[0].equals("m") ? s(pv_input_metres) : "");
                input.setHint(s(seconds ? pv_input_number : pv_input_integer));
                if (Long.parseLong(range[2]) <= 1_000_000) inputField.helper(display(key, range[1]) + " – " + display(key, range[2]));
            } else {
                if (key.isPrivate()) inputField.secret();
                inputField.helper(s(pv_optional_value));
            }
            inputField.validation(text -> {
                if (text.isEmpty() && (key.isPrivate() || key.domain.equals("text") || key == Option.PROXY_PORT)) return null;
                try {
                    String value = seconds ? Integer.toString(new java.math.BigDecimal(text).movePointRight(3).intValueExact()) : text;
                    working.draft.with(key, value); return null;
                } catch (IllegalArgumentException | ArithmeticException problem) { return s(pv_invalid_input); }
            });
            input.setText(working.input(key, host.runtime.coordinateSystem));
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                public void onTextChanged(CharSequence value, int start, int before, int count) { working.typeInput(key, value.toString()); }
                public void afterTextChanged(Editable value) {}
            });
            content.addView(inputField);
            if (working.invalid.contains(key)) inputField.validate();
        }
        editorNote(content, key == Option.SCAN_MS ? s(pv_scan_interval_help) : key.condition(chinese()));
        if (key == Option.MODE) editorNote(content, s(pv_accuracy_authorization_hint));
        editorNote(content, s(pv_sdk_field) + ": " + key.sdkName());
    }
}
