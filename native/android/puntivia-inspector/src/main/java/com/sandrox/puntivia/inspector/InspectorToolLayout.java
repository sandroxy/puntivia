package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Native tool-page components share the same gutters, type scale and surface borders. */
final class InspectorToolLayout {
    static final int ROW_CONTENT_INSET_DP = 0;
    InspectorViews u;
    LinearLayout page;
    InspectorToolSurface surface;
    InspectorToolLayout(InspectorViews ui, InspectorToolSurface surface) {
        bind(ui, surface);
    }
    void bind(InspectorViews ui, InspectorToolSurface surface) {
        u = ui;
        this.surface = surface;
        page = surface.content;
    }
    void form(int title, int[] names, String[] initial, java.util.function.Consumer<String[]> confirmed) {
        LinearLayout box = new LinearLayout(u.context);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText[] fields = new EditText[names.length];
        for (int i = 0; i < names.length; i++) {
            if (i > 0) gap(box, 14);
            InspectorInputField field = InspectorInputField.named(u, names[i]).embedded();
            fields[i] = field.edit; fields[i].setText(initial[i]);
            fields[i].setTag("puntivia.form." + u.context.getResources().getResourceEntryName(names[i]));
            fields[i].setImeOptions(i < names.length - 1 ? android.view.inputmethod.EditorInfo.IME_ACTION_NEXT : android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            box.addView(field);
        }
        InspectorDialog dialog = new InspectorDialog(u);
        dialog.setTitle(title); dialog.setView(box);
        dialog.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, u.s(android.R.string.cancel), false, null);
        dialog.setButton(android.content.DialogInterface.BUTTON_POSITIVE, u.s(pv_apply), false, null);
        dialog.setOnShowListener(ignored -> dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String[] values = new String[names.length];
            boolean valid = true;
            for (int i = 0; i < names.length; i++) {
                InspectorInputField field = (InspectorInputField) fields[i].getParent().getParent();
                valid &= field.validate(); values[i] = fields[i].getText().toString().trim();
            }
            if (!valid) return;
            try { confirmed.accept(values); dialog.dismiss(); }
            catch (RuntimeException error) { fields[fields.length - 1].setError(error.getMessage()); }
        }));
        dialog.show();
    }
    TextView text(String text, float size, int color, boolean strong) {
        TextView v = u.text((int) size, color, strong);
        v.setTextSize(size);
        v.setText(text);
        return v;
    }
    LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w < 0 ? w : u.dp(w), h < 0 ? h : u.dp(h));
    }
    void pad(View v, int x, int y) {
        v.setPadding(u.dp(x), u.dp(y), u.dp(x), u.dp(y));
    }
    void gap(LinearLayout parent, int h) {
        parent.addView(new View(u.context), lp(1, h));
    }
    void line(LinearLayout parent, int insetDp) {
        View v = new View(u.context);
        v.setBackgroundColor(u.outline); v.setAlpha(.65f); v.setTag(R.id.pv_row_divider,true);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(MATCH_PARENT, Math.max(1, Math.round(.5f * u.context.getResources().getDisplayMetrics().density)));
        bounds.leftMargin = bounds.rightMargin = u.dp(insetDp);
        parent.addView(v, bounds);
    }
    void flexible(LinearLayout row, View v) {
        row.addView(v, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
    }
    private void bindTap(View view, String id, Runnable action) {
        view.setTag("puntivia." + id);
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(v -> action.run());
    }
    void tap(View view, String id, Runnable action) {
        bindTap(view, id, action);
        view.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x14000000),
                null, u.shape(android.graphics.Color.WHITE, 0, false)));
        view.setClipToOutline(view.getBackground() != null);
    }
    void heading(String title, String scope, Runnable back, String parent, boolean home, String imprint) {
        surface.showScroll();
        surface.clearForm();
        surface.toolbarActions.clear();
        surface.pinned.removeAllViews();
        surface.scroll.scrollTo(0, 0);
        LinearLayout bar = surface.navigation;
        bar.removeAllViews();
        if (bar.getVisibility() == View.GONE) return;
        LinearLayout leading = u.row();
        if (back != null) {
            ImageView arrow = u.icon(R.drawable.pv_back, u.accent);
            int inset = u.dp(14);
            arrow.setPadding(inset, inset, inset, inset);
            arrow.setContentDescription(parent);
            leading.addView(arrow, u.square(48));
            tap(arrow, "back", back);
            InspectorActionButton.style(arrow, u, false, false, 24, InspectorActionButton.Elevation.NAVIGATION);
        } else if (imprint == null) {
            ImageView brand = u.icon(R.drawable.pv_art_brand, u.accent);
            brand.setPadding(u.dp(5), 0, u.dp(5), 0);
            leading.addView(brand, u.square(37));
        }
        LinearLayout identity = u.column();
        if (imprint == null) {
            identity.setPadding(u.dp(8), 0, u.dp(6), 0);
        } else {
            identity.setPadding(u.dp(4), u.dp(9), u.dp(4), u.dp(10));
            TextView label = text(imprint, 10, u.sub, false);
            label.setTypeface(Typeface.MONOSPACE);
            label.setLetterSpacing(.1f);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            identity.addView(label);
            gap(identity, 8);
        }
        if (!home || !scope.isEmpty())
            identity.addView(text(home ? scope : parent, 11.5f, u.sub, false));
        android.content.res.Configuration config = u.context.getResources().getConfiguration();
        boolean compact = config.screenWidthDp < 360 || config.fontScale > 1.12f;
        int titleSize = imprint != null ? (compact ? 31 : 38) : home ? 32 : 26;
        TextView name = InspectorOptics.title(u, title, titleSize);
        name.setMaxLines(3);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTag("puntivia.pageTitle");
        if (android.os.Build.VERSION.SDK_INT >= 28)
            name.setAccessibilityHeading(true);
        identity.addView(name);
        // Reserve the real display face, including its current text scale. A fixed
        // allowance can split a word before the toolbar decides to stack.
        int inset = identity.getPaddingLeft() + identity.getPaddingRight();
        if (leading.getChildCount() != 0) inset += leading.getChildAt(0).getLayoutParams().width;
        int textWidth = (int) Math.ceil(android.text.Layout.getDesiredWidth(name.getText(), name.getPaint()));
        leading.setMinimumWidth(inset + textWidth);
        flexible(leading, identity);
        flexible(bar, leading);
        bar.addView(surface.actions);
    }
    TextView submit(int label, String id, Runnable action) {
        return surface.toolbarActions.add(label, id, true, action);
    }
    void secondary(int label, String id, Runnable action) {
        surface.toolbarActions.add(label, id, false, action);
    }
    void section(int title) { section(u.s(title)); }
    void section(String title) { section(title, ""); }
    TextView section(String title, String aside) {
        return section(page, title, aside);
    }
    TextView section(LinearLayout parent, String title, String aside) {
        gap(parent, 26);
        LinearLayout heading=u.row(); heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout label = u.sectionHeading(InspectorOptics.title(u, title, 22), !aside.isEmpty());
        flexible(heading, label);
        TextView count=null;
        if(!aside.isEmpty()){count=text(aside,12,u.sub,false);count.setFontFeatureSettings("tnum");heading.addView(count);}
        parent.addView(heading); gap(parent,9);
        return count;
    }
    LinearLayout panel() {
        return panel(page);
    }
    LinearLayout panel(LinearLayout parent) {
        LinearLayout group = u.column();
        // Ordinary rows read directly on the page. Only independent readouts get a raised face.
        group.setBackground(InspectorOptics.rule(u.outline, 1));
        group.setTag(R.id.pv_group_surface,true);
        parent.addView(group);
        return group;
    }
    void placePair(LinearLayout first, LinearLayout second, String id, Runnable swap) {
        page.removeView(first);
        page.removeView(second);
        LinearLayout pair = u.row();
        pair.setGravity(Gravity.CENTER_VERTICAL);
        pair.setPadding(u.dp(14), u.dp(4), u.dp(12), u.dp(4));
        second.setBackground(null);
        ImageView button = u.icon(R.drawable.pv_swap, u.accent);
        button.setPadding(u.dp(13), u.dp(13), u.dp(13), u.dp(13));
        button.setContentDescription(u.s(pv_swap_endpoints));
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        InspectorActionButton.exchangeKey(button, u);
        InspectorExchange motion = new InspectorExchange(u, pair, button);
        bindTap(button, id, () -> {
            swap.run();
            motion.start();
        });
        android.content.res.Configuration config = u.context.getResources().getConfiguration();
        if (config.screenWidthDp >= 600 && config.screenWidthDp > config.screenHeightDp) {
            first.setBackground(null);
            button.setRotation(90);
            flexible(pair, first);
            LinearLayout.LayoutParams center = u.square(48);
            center.leftMargin = center.rightMargin = u.dp(12);
            pair.addView(button, center);
            flexible(pair, second);
            page.addView(pair);
            return;
        }
        LinearLayout points = new LinearLayout(u.context) {
            final android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                // Both endpoints share a single coordinate space, including multiline addresses.
                float x = u.dp(8), radius = u.dp(5);
                float start = first.getTop() + first.getHeight() / 2f;
                float end = second.getTop() + second.getHeight() / 2f;
                pen.setColor(InspectorOptics.etch(u));
                pen.setStrokeWidth(u.dp(1));
                pen.setStyle(android.graphics.Paint.Style.STROKE);
                canvas.drawLine(x, start + radius, x, end, pen);
                canvas.drawCircle(x, start, radius, pen);
                pen.setStyle(android.graphics.Paint.Style.FILL);
                canvas.drawCircle(x, end, radius, pen);
                super.dispatchDraw(canvas);
            }
        };
        points.setOrientation(LinearLayout.VERTICAL);
        points.setPadding(u.dp(26), 0, u.dp(8), 0);
        points.addView(first);
        points.addView(second);
        flexible(pair, points);
        pair.addView(button, u.square(48));
        page.addView(pair);
    }
    TextView note(String message) { return note(page, message); }
    TextView note(LinearLayout parent, String message) {
        gap(parent, 9);
        TextView v = text(message, 13, u.muted, false);
        parent.addView(v);
        return v;
    }
    static final class Row {
        final LinearLayout view;
        final TextView name, hint, value, status;
        final ImageView icon;
        Row(LinearLayout view, TextView name, TextView hint, TextView value, TextView status, ImageView icon) {
            this.view = view;
            this.name = name; this.status = status;
            this.hint = hint;
            this.value = value;
            this.icon = icon;
        }
        Row status(String text) { status.setText(text); status.setVisibility(text.trim().isEmpty() ? View.GONE : View.VISIBLE); return this; }
        void value(String s) {
            value.setText(s);
            value.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }
        void hint(String s) {
            hint.setText(s);
            hint.setVisibility(s.trim().isEmpty() ? View.GONE : View.VISIBLE);
        }
    }
    Row row(LinearLayout box, String id, String title, String hint, int symbol, Runnable action) {
        return row(box, id, title, hint, symbol, ROW_CONTENT_INSET_DP, action);
    }
    Row row(LinearLayout box, String id, String title, String hint, int symbol, int horizontalInsetDp, Runnable action) {
        if (box.getChildCount() > 0)
            line(box, horizontalInsetDp);
        LinearLayout r = u.row(), words = u.column();
        r.setTag(R.id.pv_row_surface,true);
        r.setMinimumHeight(u.dp(52));
        r.setPadding(u.dp(horizontalInsetDp), u.dp(13), u.dp(horizontalInsetDp), u.dp(13));
        TextView name = text(title, 15, u.ink, false), sub = text("", 13, u.sub, false),
                 value = text("", 13, u.sub, false);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.addView(name);
        TextView status = text("", 12, u.accent, true); status.setVisibility(View.GONE);
        status.setPadding(0, u.dp(3), 0, 0); sub.setPadding(0, u.dp(3), 0, 0);
        words.addView(status); words.addView(sub);
        flexible(r, words);
        value.setGravity(Gravity.END);
        value.setPadding(u.dp(12), 0, 0, 0);
        value.setMaxWidth(u.context.getResources().getDisplayMetrics().widthPixels * 42 / 100);
        r.addView(value);
        ImageView icon = u.icon(symbol == 0 ? R.drawable.pv_chevron : symbol, u.sub);
        if (symbol != 0) {
            LinearLayout.LayoutParams size =
                    lp(symbol == R.drawable.pv_chevron || symbol == R.drawable.pv_down || symbol == R.drawable.pv_up ? 12 : 16, 16);
            size.leftMargin = u.dp(12);
            r.addView(icon, size);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        Row row = new Row(r, name, sub, value, status, icon);
        row.hint(hint);
        row.value("");
        if (action != null)
            tap(r, id, action);
        else
            r.setTag("puntivia." + id);
        box.addView(r);
        return row;
    }
    /** Accessories own a full-height strip; text keeps its padding inside the row. */
    void rowAction(Row row, int icon, int label, String id, boolean destructive, Runnable action) {
        if (!Boolean.TRUE.equals(row.view.getTag(R.id.pv_row_accessories))) {
            row.view.setTag(R.id.pv_row_accessories, true);
            View words = (View) row.name.getParent();
            words.setPadding(0, row.view.getPaddingTop(), row.view.getPaddingRight(), row.view.getPaddingBottom());
            row.view.setPadding(row.view.getPaddingLeft(), 0, 0, 0);
        }
        ImageView button = u.icon(icon, destructive ? u.bad : u.ink);
        button.setPadding(u.dp(12), u.dp(12), u.dp(12), u.dp(12));
        button.setMinimumHeight(u.dp(48));
        button.setContentDescription(u.s(label));
        tap(button, id, action);
        row.view.addView(button, new LinearLayout.LayoutParams(u.dp(48), -1));
    }
    /** Commands retain whole-row feedback without implying navigation. */
    Row command(LinearLayout box, String id, String title, String hint, int symbol, boolean destructive, Runnable action) {
        Row item = row(box, id, title, hint, 0, action);
        int color = destructive ? u.bad : u.ink;
        item.name.setTextColor(color);
        item.hint.setTextColor(u.sub);
        if (symbol != 0) {
            ImageView icon = u.icon(symbol, color);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams size = lp(20, 20); size.rightMargin = u.dp(12);
            item.view.addView(icon, 0, size);
        }
        return item;
    }
    void objectKind(Row row, int kind) {
        InspectorOptics.Mark mark;
        switch (kind) {
            case 0: mark = InspectorOptics.Mark.POINT; break;
            case 1: mark = InspectorOptics.Mark.LINE; break;
            case 2: mark = InspectorOptics.Mark.POLYGON; break;
            case 3: mark = InspectorOptics.Mark.CIRCLE; break;
            default: return;
        }
        LinearLayout.LayoutParams size = lp(24, 32);
        size.rightMargin = u.dp(9);
        row.view.addView(InspectorOptics.mark(u, mark), 0, size);
    }

    Row taskStatus(String id, String title, String description) {
        LinearLayout group = panel();
        readingFace(group);
        Row state = row(group, id, title, description, 0, null);
        // Keep long monitoring advice at the full width of the reading face.
        ((ViewGroup) state.hint.getParent()).removeView(state.hint);
        state.hint.setPadding(0, 0, 0, u.dp(12));
        group.addView(state.hint, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        state.name.setTextSize(21);
        state.name.setTypeface(InspectorOptics.chinese(u) ? u.displaySerif : u.serif);
        state.value.setFontFeatureSettings("tnum");
        state.value.setTextColor(u.ink);
        return state;
    }

    /** A single strip can preview a drag. Reflowed choices are independent tap targets. */
    void taskChoice(int title, String id, String[] names, String[] ids, int selected,
                    java.util.function.IntConsumer change) {
        android.content.res.Configuration config = u.context.getResources().getConfiguration();
        int available = config.screenWidthDp - 48;
        android.text.TextPaint measure = text("", 13, u.ink, true).getPaint();
        boolean wrap = false;
        for (String name : names) {
            if (names.length > 2 && measure.measureText(name) + u.dp(8) > u.dp(available) / names.length)
                wrap = true;
        }
        InspectorDock track = surface.choiceStrip("puntivia." + id, names.length, wrap);
        if (track != null && track.getParent() == page) {
            for (int i = 0; i < names.length; ++i) {
                TextView button = (TextView) track.getChildAt(i);
                button.setSelected(i == selected);
                button.setTextColor(i == selected ? u.palette.selectedInk : u.dockText);
            }
            track.select(selected);
            return;
        }
        LinearLayout group = wrap ? u.column() : track;
        group.setTag("puntivia." + id);
        group.setElevation(0);
        group.setBaselineAligned(false);
        if (wrap) {
            group.setBackground(u.shape(u.dock, 24, false));
            pad(group, 4, 4);
        }
        LinearLayout strip = group;
        for (int index = 0; index < names.length; index++) {
            if (wrap && index % 2 == 0) {
                strip = u.row();
                strip.setBaselineAligned(false);
                group.addView(strip, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            }
            final int item = index;
            boolean active = index == selected;
            TextView button = text(names[index], 13, active ? u.palette.selectedInk : u.dockText, !wrap || active);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(u.dp(48));
            button.setSelected(active);
            button.setContentDescription(u.s(title) + ", " + names[index]);
            button.setTag("puntivia.quick." + ids[index]);
            button.setFocusable(true);
            pad(button, 3, 6);
            button.setOnClickListener(v -> {
                if (!v.isSelected()) surface.changeChoice(change, item);
            });
            if (wrap && active) button.setBackground(u.shape(u.selectedColor, 24, false));
            if (wrap) button.setForeground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x16000000),
                    null, u.shape(android.graphics.Color.WHITE, 24, false)));
            strip.addView(button, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        }
        if (track != null) track.select(selected);
        page.addView(group, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    InspectorChoiceField choice(int title, String id, String[] names, String[] ids, int selected,
            java.util.function.IntConsumer change) {
        return new InspectorChoiceField(this, page, u.s(title), id, names, ids, selected, "", null, change);
    }
    void menu(String title, String[] names, String[] ids, int selected, java.util.function.IntConsumer change) {
        InspectorSheet sheet = new InspectorSheet(u, title);
        LinearLayout options = u.column(); options.setTag(R.id.pv_row_container,true);
        sheet.content.addView(options);
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Row item = row(options, ids[i], names[i], "", 0, 0, () -> { sheet.dialog.dismiss(); change.accept(index); });
            item.view.setPadding(0, u.dp(14), 0, u.dp(14));
            item.name.setTextColor(i == selected && !u.dark ? u.accent : u.ink);
            if (i == selected) item.name.setTypeface(item.name.getTypeface(), Typeface.BOLD);
            item.value(i == selected ? "✓" : ""); item.value.setTextColor(u.dark ? u.ink : u.accent);
            item.view.setSelected(i == selected);
        }
        sheet.show();
    }
    TextView primary(LinearLayout parent, int title, String id, Runnable action) {
        TextView control = text(u.s(title), 14, u.palette.onAccent, true);
        control.setGravity(Gravity.CENTER);
        control.setMinHeight(u.dp(48));
        pad(control, 13, 7);
        tap(control, id, action);
        InspectorActionButton.style(control, u, true, false, 10);
        parent.addView(control);
        return control;
    }
    TextView button(LinearLayout parent, int title, String id, int icon, Runnable action, boolean split) {
        return button(parent, title, id, icon, action, split, false);
    }
    TextView button(LinearLayout parent, int title, String id, int icon, Runnable action, boolean split, boolean destructive) {
        TextView button = u.button(title, id, action);
        button.setTextSize(14);
        InspectorActionButton.style(button, u, false, destructive, 10);
        if (icon != 0) {
            android.graphics.drawable.Drawable drawing = u.context.getDrawable(icon).mutate();
            drawing.setTintList(button.getTextColors()); drawing.setBounds(0, 0, u.dp(17), u.dp(17));
            button.setCompoundDrawablesRelative(drawing, null, null, null); button.setCompoundDrawablePadding(u.dp(7));
            // Resource-labelled actions center the icon and label together, including wrapped labels.
            button.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                android.text.Layout text = button.getLayout();
                if (text == null) return;
                float textWidth = 0;
                for (int line = 0; line < text.getLineCount(); line++) textWidth = Math.max(textWidth, text.getLineWidth(line));
                int offset = Math.max(0, Math.round((button.getWidth() - button.getPaddingLeft() - button.getPaddingRight()
                        - drawing.getBounds().width() - button.getCompoundDrawablePadding() - textWidth) / 2));
                if (button.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) offset = -offset;
                drawing.setBounds(offset, 0, offset + u.dp(17), u.dp(17));
            });
        }
        if (split) flexible(parent, button);
        else parent.addView(button);
        return button;
    }
    Switch toggle(LinearLayout parent, String title, String hint, String id, boolean checked,
            java.util.function.Consumer<Boolean> changed) {
        return toggle(parent, title, hint, hint, id, checked, changed);
    }
    Switch toggle(LinearLayout parent, String title, String offHint, String onHint, String id, boolean checked,
            java.util.function.Consumer<Boolean> changed) {
        Row row = row(parent, id + ".row", title, checked ? onHint : offHint, 0, null);
        row.view.setPadding(0,0,0,0);
        ((View)row.name.getParent()).setPadding(0,u.dp(12),0,u.dp(12));
        Switch control = new InspectorSwitch(u);
        row.view.setOnClickListener(view -> control.performClick());
        row.view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        control.setTag("puntivia." + id); control.setContentDescription(title);
        control.setTag(R.id.puntivia_row, row);
        control.setChecked(checked); control.setShowText(false);
        control.setOnCheckedChangeListener((button, value) -> {
            row.hint(value ? onHint : offHint);
            changed.accept(value);
        });
        row.view.addView(control);
        return control;
    }
    void toggleStatus(Switch control, String status) {
        Row row = (Row) control.getTag(R.id.puntivia_row);
        row.value.setTextColor(u.accent);
        row.value.setTextSize(12);
        row.value.setPadding(u.dp(8), 0, u.dp(8), 0);
        row.value(status);
    }
    void technical(LinearLayout parent, String message, String id) {
        technical(parent, message, id, pv_request_details);
    }
    void technical(LinearLayout parent, String message, String id, int title) {
        LinearLayout box = u.column(); parent.addView(box);
        TextView detail = text(message, 12, u.sub, false); detail.setTextIsSelectable(true);
        detail.setPadding(0, u.dp(8), 0, 0); detail.setVisibility(View.GONE);
        Row[] entry = new Row[1];
        entry[0] = row(box, id, u.s(title), "", R.drawable.pv_down, 0, () -> {
            boolean open = detail.getVisibility() != View.VISIBLE;
            detail.setVisibility(open ? View.VISIBLE : View.GONE);
            entry[0].icon.setImageResource(open ? R.drawable.pv_up : R.drawable.pv_down);
        });
        entry[0].name.setTextSize(12); entry[0].name.setTextColor(u.sub); box.addView(detail);
    }
    TextView receipt(String message, String id) {
        TextView text = text(message, 13, u.sub, false);
        text.setTag("puntivia." + id); text.setLineSpacing(u.dp(6), 1);
        pad(text, 16, 14); text.setBackground(u.shape(u.surface, 16, false));
        text.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        page.addView(text); return text;
    }
    void readingFace(LinearLayout panel) {
        panel.setBackground(InspectorOptics.material(u, InspectorOptics.Material.FACE, 18));
        pad(panel, u.context.getResources().getConfiguration().screenWidthDp < 360 ? 15 : 20, 12);
        panel.setClipToOutline(true);
    }
    void mapAccess(String id, Runnable open) {
        LinearLayout group = panel();
        readingFace(group);
        LinearLayout content = u.row();
        flexible(content, text(u.s(pv_map_consent_gate), 16, u.ink, false));
        content.addView(InspectorOptics.mark(u, InspectorOptics.Mark.GRID), u.square(72));
        group.addView(content);
        gap(group, 6);
        button(group, pv_grant, id, 0, open, false);
    }

    void systemPanel(String system, String hint, Runnable action) {
        LinearLayout panel = panel();
        readingFace(panel);
        LinearLayout row = u.row(), words = u.column();
        row.setGravity(Gravity.CENTER_VERTICAL);
        words.addView(text(u.s(pv_current_coordinate), 12, u.sub, false));
        gap(words,8);
        TextView crs = text(system, 26, u.ink, true);
        crs.setTypeface(Typeface.MONOSPACE);
        crs.setLetterSpacing(-.05f);
        crs.setTag("puntivia.processCoordinate");
        words.addView(crs);
        gap(words,10);
        words.addView(text(hint,12,u.sub,false));
        flexible(row,words);
        int size = u.context.getResources().getConfiguration().screenWidthDp < 360 ? 74 : 94;
        row.addView(InspectorOptics.mark(u,InspectorOptics.Mark.GLOBE), u.square(size));
        panel.addView(row);
        if (action != null) {
            gap(panel,12);
            line(panel,0);
            LinearLayout edit = u.row();
            edit.setMinimumHeight(u.dp(45));
            edit.setGravity(Gravity.CENTER_VERTICAL);
            flexible(edit,text(u.s(pv_fieldwork_edit_system),14,u.ink,true));
            edit.addView(text("↗",14,u.sub,false));
            panel.addView(edit);
            tap(panel,"configSystem",action);
        }
    }
}
