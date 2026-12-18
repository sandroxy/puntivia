package com.sandrox.puntivia.inspector;

import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.sandrox.puntivia.inspector.R.string.*;

/** One list presentation. Visibility changes keep the same row views, reading position and loaded pages. */
final class InspectorObjectRows {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorDrawing drawings;
    private final List<Item> items = new ArrayList<>();
    private final Runnable reload;
    private TextView count;

    InspectorObjectRows(PuntiviaInspectorActivity host, InspectorToolLayout layout, InspectorDrawing drawings, Runnable reload) {
        this.host = host;
        this.layout = layout;
        this.drawings = drawings;
        this.reload = reload;
    }

    void add(LinearLayout group, InspectorDrawingCatalog.Entry entry, String detail,
             Integer starIndex, Consumer<InspectorStars.Item> updated) {
        items.add(new Item(group, entry, detail, starIndex, updated));
    }

    void showCount(TextView count) {
        this.count = count;
        updateCount();
    }

    void refreshLayers() {
        for (Item item : items) item.refresh();
        updateCount();
    }

    private void updateCount() {
        if (count == null) return;
        int hidden = 0;
        for (Item item : items) if (item.display().hidden || item.layerHidden()) hidden++;
        count.setText(hidden == 0 ? String.valueOf(items.size()) :
            layout.u.s(pv_objects_hidden_count, items.size(), hidden));
    }

    private final class Item {
        final String key, detail;
        final InspectorDrawing.Shape shape;
        final InspectorToolLayout.Row row;
        final Integer starIndex;
        final ImageView eye;
        InspectorStars.Item star;

        Item(LinearLayout group, InspectorDrawingCatalog.Entry entry, String detail,
             Integer starIndex, Consumer<InspectorStars.Item> updated) {
            this.key = entry.key;
            this.shape = entry.drawing;
            this.star = entry.star;
            this.detail = detail;
            this.starIndex = starIndex;
            row = layout.row(group, id("object", "star"), starIndex == null ? entry.title() : star.listTitle(), "", 0, () -> {
                if (star == null) drawings.show(key, true);
                else host.showStar(star, true);
            });
            layout.objectKind(row, entry.kind());
            eye = layout.rowAction(row, R.drawable.pv_input_eye, pv_object_hide, id("visibilityObject", "starVisibility"),
                false, () -> drawings.updateDisplay(key, star, display().toggleHidden(), true, saved -> {
                    star = saved;
                    if (updated != null) updated.accept(saved);
                    refresh();
                    updateCount();
                }));
            layout.rowAction(row, star == null ? R.drawable.pv_star : R.drawable.pv_star_filled, star == null ? pv_star : pv_unstar,
                id("starObject", "starUnsave"), false, () -> {
                    if (star == null) drawings.star(key, shape);
                    else drawings.unstar(star, reload);
                });
            layout.rowAction(row, R.drawable.pv_more, pv_more_actions, id("moreObject", "starMore"), false, this::commands);
            refresh();
        }

        String id(String drawingAction, String starAction) {
            return starIndex == null ? drawingAction + "." + key : starAction + starIndex;
        }
        InspectorObjectDisplay display() { return star == null ? shape.display : star.display; }
        boolean layerHidden() {
            return !host.layerVisible(InspectorDrawing.layer(star == null ? shape.type : star.kind, star != null));
        }
        void refresh() {
            InspectorObjectDisplay display = display();
            boolean groupOff = layerHidden();
            int label = groupOff ? (display.hidden ? pv_object_follow_layer : pv_object_hide_individually)
                : (display.hidden ? pv_object_show : pv_object_hide);
            eye.setContentDescription(layout.u.s(label));
            eye.setImageResource(display.hidden ? R.drawable.pv_input_eye_off : R.drawable.pv_input_eye);
            eye.setColorFilter(groupOff ? layout.u.sub : layout.u.ink);
            String state = display.hidden ? layout.u.s(pv_object_hidden) : groupOff ? layout.u.s(pv_object_layer_hidden) : "";
            String range = "";
            if (display.rangeMeters != null) {
                if (!display.rangeEnabled) range = layout.u.s(pv_object_range_off);
                else if (!host.layerVisible(InspectorDrawing.Layer.RANGES) && state.isEmpty()) range = layout.u.s(pv_object_range_hidden);
                else range = display.rangeMeters + " m";
            }
            row.hint(join(state, join(range, detail)));
        }
        void commands() {
            InspectorSheet sheet = new InspectorSheet(layout.u, row.name.getText().toString());
            layout.command(sheet.content, id("renameObject", "starRename"), layout.u.s(pv_drawing_rename), "",
                R.drawable.pv_edit, false, () -> {
                    sheet.dialog.dismiss();
                    if (star == null) drawings.renamePrompt(key, shape);
                    else drawings.renameStar(star, reload);
                });
            layout.command(sheet.content, id("deleteObject", "starDelete"), layout.u.s(pv_remove_object), "",
                R.drawable.pv_trash, true, () -> {
                    sheet.dialog.dismiss();
                    if (star == null) drawings.remove(key);
                    else drawings.confirmDeleteStar(star, reload);
                });
            sheet.show();
        }
    }
    private static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + " · " + b; }
}
