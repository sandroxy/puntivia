package com.sandrox.puntivia.inspector;

/** Immutable query scope. A reader freezes its upper row boundary until explicitly refreshed. */
final class InspectorHistoryFilter {
    final String category, source, outcome, task, request;
    final Long from, until, ceiling;
    final boolean requests;
    InspectorHistoryFilter(String category, String source, String outcome, String task, String request,
            Long from, Long until, Long ceiling, boolean requests) {
        this.category=category; this.source=source; this.outcome=outcome; this.task=task; this.request=request;
        this.from=from; this.until=until; this.ceiling=ceiling; this.requests=requests;
    }
}
