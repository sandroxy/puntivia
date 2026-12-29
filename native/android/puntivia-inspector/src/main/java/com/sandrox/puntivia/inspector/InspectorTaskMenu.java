package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.InspectorOptics.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The directory describes tasks. Measurements and live state belong to the map and log. */
final class InspectorTaskMenu {
    private final InspectorToolLayout layout;
    private final InspectorViews u;
    private final LinearLayout page;
    private final java.util.function.Consumer<Page> open;
    private final boolean compact;
    InspectorTaskMenu(InspectorToolLayout layout, java.util.function.Consumer<Page> open) {
        this.layout = layout;
        this.open = open;
        u = layout.u;
        page = layout.page;
        android.content.res.Configuration config = u.context.getResources().getConfiguration();
        compact = config.screenWidthDp < 360 || config.fontScale > 1.12f;
    }
    private TextView caption(String value, int size) {
        TextView text = layout.text(value,size,u.sub,false);
        text.setLetterSpacing(.05f);
        return text;
    }
    private TextView code(String value) {
        TextView text = caption(value,10);
        text.setTypeface(Typeface.MONOSPACE);
        text.setLetterSpacing(.1f);
        return text;
    }
    private LinearLayout index(String numeral,String name) {
        LinearLayout row = u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView sign = layout.text(numeral,14,etch(u),false);
        sign.setTypeface(u.italic);
        sign.setWidth(u.dp(23));
        row.addView(sign);
        layout.flexible(row, name.equals("LNG / LAT") ? code(name) : caption(name,11));
        return row;
    }
    private void tap(LinearLayout panel, Page target,String id) {
        layout.tap(panel,id,() -> open.accept(target));
    }
    private void addTitle(LinearLayout panel,int key,int size) {
        LinearLayout row = u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(row, size > 15 ? title(u,u.s(key),size) : layout.text(u.s(key),size,u.ink,true));
        TextView arrow=caption("↗",12);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow);
        panel.addView(row);
    }
    private LinearLayout item(Page target,int name,String id,int hint,int size) {
        LinearLayout panel = u.column();
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setMinimumHeight(u.dp(56));
        panel.setPadding(0,u.dp(8),0,u.dp(8));
        addTitle(panel,name,size);
        layout.gap(panel,5);
        panel.addView(layout.text(u.s(hint),12,u.sub,false));
        tap(panel,target,id);
        return panel;
    }
    private void pair(LinearLayout first,LinearLayout second,boolean bookmark) {
        LinearLayout row=u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(first,new LinearLayout.LayoutParams(0,-2,bookmark ? 1.9f : 1));
        row.addView(new View(u.context),layout.lp(compact?12:22,1));
        row.addView(second,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(row);
    }
    private void rule() { layout.line(page,0); }
    private void group() { layout.gap(page,19); rule(); layout.gap(page,16); }

    void home(InspectorRecording recording, InspectorBackgroundTask background, Runnable tasks, Runnable record) {
        layout.gap(page,6);
        page.addView(code("PUNTIVIA / FIELDWORK"));
        layout.gap(page,8);
        LinearLayout heading = u.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView name=title(u,u.s(pv_fieldwork),compact?34:42);
        if (layout.surface.navigation.getVisibility() == View.GONE) name.setTag("puntivia.pageTitle");
        name.setContentDescription(u.s(pv_tools));
        if (android.os.Build.VERSION.SDK_INT>=28) name.setAccessibilityHeading(true);
        layout.flexible(heading,name);
        TextView summary = caption(u.s(pv_fieldwork_summary),11);
        summary.setLineSpacing(u.dp(4),1);
        heading.addView(summary);
        InspectorRecordingReturn active = new InspectorRecordingReturn(u,recording,InspectorRecordingReturn.Place.TOOLS,null,background);
        heading.addView(active,layout.lp(compact ? 137 : 149,48));
        layout.tap(active,"toolsRecording",tasks);
        page.addView(heading);
        layout.gap(page,22);
        LinearLayout setup = u.column();
        setup.setBackground(material(u,Material.FACE,18));
        setup.setPadding(u.dp(17),u.dp(12),u.dp(17),0);
        setup.setElevation(u.dp(4));
        setup.setClipToOutline(true);
        page.addView(setup);
        LinearLayout label = index("I",u.s(pv_parameter_configuration));
        label.addView(code("SETUP")); setup.addView(label);
        LinearLayout primary = u.row();
        primary.setGravity(Gravity.CENTER_VERTICAL);
        primary.setMinimumHeight(u.dp(86));
        primary.setPadding(0, u.dp(8), 0, u.dp(8));
        LinearLayout words = u.column();
        words.addView(title(u,u.s(pv_location_parameters),compact?24:28));layout.gap(words,6);
        words.addView(layout.text(u.s(pv_fieldwork_location),12,u.sub,false));
        layout.flexible(primary,words);
        primary.addView(mark(u,Mark.GAUGE),layout.lp(compact?60:78,57));
        tap(primary,Page.SETTINGS,"settings");
        setup.addView(primary);
        layout.line(setup,0);
        LinearLayout map = u.row();
        map.setGravity(Gravity.CENTER_VERTICAL);map.setMinimumHeight(u.dp(48));
        map.addView(u.icon(R.drawable.pv_layer,u.sub),layout.lp(16,16));
        TextView mapTitle = layout.text(u.s(pv_map_settings),14,u.ink,true);
        mapTitle.setPadding(u.dp(8),0,u.dp(4),0);
        TextView mapHint = layout.text(u.s(pv_fieldwork_map), 12, u.sub, false);
        if (compact && !chinese(u)) {
            LinearLayout labels = u.column();
            labels.setPadding(u.dp(8), u.dp(9), u.dp(8), u.dp(9));
            mapTitle.setPadding(0, 0, 0, 0);
            labels.addView(mapTitle);
            layout.gap(labels, 3);
            labels.addView(mapHint);
            layout.flexible(map, labels);
        } else {
            layout.flexible(map, mapTitle);
            map.addView(mapHint);
        }
        TextView arrow = layout.text("↗", 12, u.sub, false);
        arrow.setPadding(u.dp(6), 0, 0, 0);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        map.addView(arrow);
        tap(map,Page.MAP_SETTINGS,"mapSettings"); setup.addView(map);

        layout.gap(page,23);
        LinearLayout coordinates=u.row(); coordinates.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout caption = u.column();
        caption.addView(index("II","LNG / LAT")); layout.gap(caption,5);
        caption.addView(title(u,u.s(pv_address_coordinates),24));
        layout.flexible(coordinates,caption); coordinates.addView(mark(u,Mark.GRID),layout.lp(68,42));
        page.addView(coordinates);layout.gap(page,12);rule();
        pair(item(Page.GEOCODING,pv_geocoding,"geocoding",pv_fieldwork_address,14),
             item(Page.REVERSE_GEOCODING,pv_reverse_geocoding,"reverse_geocoding",pv_fieldwork_reverse,14),false);
        rule();
        pair(item(Page.COORDINATE_CONVERSION,pv_coordinate_conversion,"coordinate_conversion",pv_fieldwork_convert,14),
             item(Page.TWO_POINT_DISTANCE,pv_two_point_distance,"two_point_distance",pv_fieldwork_distance,14),false);

        group();page.addView(index("III",u.s(pv_places_routes)));
        LinearLayout search=item(Page.MAP_SEARCH,pv_map_search,"map_search",pv_fieldwork_places,21);
        LinearLayout route=item(Page.ROUTES,pv_routes_planning,"route_preview",pv_fieldwork_route,21);
        search.addView(mark(u,Mark.PIN),layout.lp(-1,28));
        route.addView(mark(u,Mark.PATH),layout.lp(-1,28));
        pair(search,route,false);

        group(); page.addView(index("IV",u.s(pv_map_markup)));
        LinearLayout drawing = item(Page.MAP_LAB,pv_map_lab,"map_lab",pv_fieldwork_objects,23);
        layout.gap(drawing,9);
        drawing.addView(mark(u,Mark.SHAPES),layout.lp(-1,32));
        LinearLayout stars = item(Page.STARS,pv_stars,"stars",pv_fieldwork_stars,18);
        stars.addView(u.icon(R.drawable.pv_star,etch(u)),0,layout.lp(20,20));
        stars.setPadding(u.dp(10),u.dp(12),u.dp(10),u.dp(12));
        stars.setBackground(material(u,Material.BOOKMARK,8));
        stars.setClipToOutline(true);stars.setMinimumHeight(u.dp(100));
        pair(drawing,stars,true);
        group();page.addView(index("V",u.s(pv_location_monitoring)));
        LinearLayout entry = u.row(), copy = u.column();
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setPadding(0,u.dp(12),0,u.dp(12));
        copy.addView(title(u,u.s(pv_recording_title),21));
        layout.gap(copy,4);
        TextView hint = layout.text("",12,u.sub,false);
        copy.addView(hint);
        layout.flexible(entry,copy);
        entry.addView(mark(u,Mark.TRACK),layout.lp(compact ? 72 : 88,35));
        entry.addView(caption("↗",12),layout.lp(18,-2));
        layout.tap(entry,"recordTrack",record);
        active.onStatus = () -> {
            summary.setVisibility(active.shownTask() ? View.GONE : View.VISIBLE);
            hint.setText(recording.state == InspectorRecording.State.READY ? pv_recording_hint :
                    InspectorRecordingScreen.status(recording));
            hint.setTextColor(recording.running() ? u.success : u.sub);
        };
        active.onStatus.run();
        page.addView(entry);
        rule();
        pair(monitored(Page.FENCES,pv_fence_monitor,"fence_monitor",pv_fieldwork_fence,R.drawable.pv_target),
             monitored(Page.SERVICES,pv_provider_services,"provider_services",pv_fieldwork_background,R.drawable.pv_pulse),false);

        group();
        LinearLayout resources = u.row();resources.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout source = u.column();
        source.addView(index("VI","")); source.addView(caption(u.s(pv_map_resources),11));
        resources.addView(source,layout.lp(72,-2));
        resources.addView(u.icon(R.drawable.pv_download_circle,u.sub),layout.lp(18,18));
        LinearLayout offline = item(Page.OFFLINE_MAPS,pv_offline_maps,"offline_maps",pv_fieldwork_offline,14);
        offline.setPadding(u.dp(12),u.dp(6),0,u.dp(6));
        layout.flexible(resources,offline);page.addView(resources);
    }
    private LinearLayout monitored(Page target,int title,String id,int hint,int icon) {
        LinearLayout row=u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(u.icon(icon,u.sub),layout.lp(17,17));
        LinearLayout text=item(target,title,id,hint,13);
        text.setPadding(u.dp(8),u.dp(8),0,u.dp(8));
        layout.flexible(row,text);
        return row;
    }
}
