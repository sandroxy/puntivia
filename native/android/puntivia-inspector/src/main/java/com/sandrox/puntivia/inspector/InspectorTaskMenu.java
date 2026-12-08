package com.sandrox.puntivia.inspector;

import android.widget.LinearLayout;
import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Task navigation only; live results belong to Map or History. */
final class InspectorTaskMenu {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    InspectorTaskMenu(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    private void link(LinearLayout group, Page page, int title, String id, int hint) {
        layout.row(group, id, host.ui.s(title), hint == 0 ? "" : host.ui.s(hint), R.drawable.pv_chevron, () -> tools.open(page));
    }
    void home() {
        layout.section(pv_parameter_configuration);
        LinearLayout config = layout.panel();
        layout.row(config, "settings", host.ui.s(pv_location_parameters), host.ui.s(pv_location_config_hint), R.drawable.pv_chevron, tools::openParameters);
        link(config, Page.MAP_SETTINGS, pv_map_settings, "mapSettings", pv_map_config_hint);
        layout.section(pv_address_coordinates);
        LinearLayout coordinates = layout.panel();
        link(coordinates, Page.GEOCODING, pv_geocoding, "geocoding", pv_geocoding_hint);
        link(coordinates, Page.REVERSE_GEOCODING, pv_reverse_geocoding, "reverse_geocoding", pv_reverse_geocoding_hint);
        link(coordinates, Page.COORDINATE_CONVERSION, pv_coordinate_conversion, "coordinate_conversion", pv_coordinate_conversion_hint);
        link(coordinates, Page.TWO_POINT_DISTANCE, pv_two_point_distance, "two_point_distance", pv_distance_hint);
        layout.section(pv_places_routes);
        LinearLayout tasks = layout.panel();
        link(tasks, Page.MAP_SEARCH, pv_map_search, "map_search", pv_hint_places);
        link(tasks, Page.ROUTES, pv_routes_planning, "route_preview", pv_hint_routes);
        layout.section(pv_map_markup);
        LinearLayout markup = layout.panel();
        link(markup, Page.MAP_LAB, pv_map_lab, "map_lab", pv_objects_hint);
        link(markup, Page.STARS, pv_stars, "stars", pv_stars_hint);
        layout.section(pv_long_tasks);
        LinearLayout ongoing = layout.panel();
        link(ongoing, Page.FENCES, pv_fence_monitor, "fence_monitor", pv_fence_hint);
        link(ongoing, Page.SERVICES, pv_provider_services, "provider_services", pv_background_entry_hint);
        layout.section(pv_map_resources);
        link(layout.panel(), Page.OFFLINE_MAPS, pv_offline_maps, "offline_maps", pv_offline_entry_hint);
        layout.section(pv_specialized_checks);
        link(layout.panel(), Page.LOCATION_LAB, pv_workbench_location, "workbench_location", pv_advanced_hint);
    }
    void advanced() {
        layout.section(pv_location_checks);
        LinearLayout location = layout.panel();
        link(location, Page.QUERIES, pv_position_query, "position_query", pv_hint_query);
        link(location, Page.INDOOR, pv_indoor_service, "indoor_service", pv_hint_indoor);
        link(location, Page.WEAK, pv_offline_location, "offline_location", 0);
        link(location, Page.HOST_SERVICES, pv_host_services, "host_services", pv_host_services_hint);
        if (!host.standaloneMap()) link(location, Page.REQUESTS, pv_requests, "requests", pv_embedded_request_hint);
        layout.section(pv_map_checks);
        link(layout.panel(), Page.MAP_EXAMPLES, pv_map_examples, "map_examples", pv_examples_hint);
    }
}
