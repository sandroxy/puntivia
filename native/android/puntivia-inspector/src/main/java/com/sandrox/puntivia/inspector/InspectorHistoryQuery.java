package com.sandrox.puntivia.inspector;

import java.util.Collections;

/** A page owns browsing state while all readers share the history's connection and writes. */
final class InspectorHistoryQuery {
    private final InspectorHistory source;
    final String task, taskTitle;
    final boolean persistent;
    String category, error;
    int offset;
    long revision;
    boolean loading = true;
    InspectorHistoryDatabase.Page page =
        new InspectorHistoryDatabase.Page(Collections.emptyList(), Collections.emptyMap(), 0);
    InspectorHistoryQuery(InspectorHistory source, String task, String title) {
        this.source = source;
        this.task = task;
        taskTitle = title;
        persistent = source.persistent;
    }
    int filteredCount() {
        return category == null ? page.total() : page.counts.getOrDefault(category, 0);
    }
    void filter(String value) {
        category = value;
        offset = 0;
        reload();
    }
    void movePage(int step) {
        offset = Math.max(0, offset + step * 50);
        reload();
    }
    void reload() {
        source.read(this);
    }
    void clear() {
        if (task == null)
            source.clear();
    }
}
