package com.sandrox.puntivia.inspector;

import java.util.Calendar;

/** Immutable query scope. A reader freezes its upper row boundary until explicitly refreshed. */
final class InspectorHistoryFilter {
    // Keep the user's choice independent of the wall time at which a page was read.
    enum Range {
        ALL, HOUR(3_600_000), DAY(86_400_000), TODAY, WEEK(604_800_000), FIVE_MINUTES(300_000), HALF_HOUR(1_800_000);

        final long duration;
        Range() { duration=0; }
        Range(long duration) { this.duration=duration; }

        Long start(long now) {
            if (duration>0) return now-duration;
            switch (this) {
                case ALL: return null;
                case TODAY:
                    Calendar day = Calendar.getInstance();
                    day.setTimeInMillis(now);
                    day.set(Calendar.HOUR_OF_DAY, 0);
                    day.set(Calendar.MINUTE, 0);
                    day.set(Calendar.SECOND, 0);
                    day.set(Calendar.MILLISECOND, 0);
                    return day.getTimeInMillis();
                default: throw new AssertionError(this);
            }
        }
    }

    final ObservationDistribution.Focus focus;
    final Range range;
    final String category, source, outcome, task, request;
    final Long from, until, ceiling;
    final boolean requests;
    InspectorHistoryFilter(String category, String source, String outcome, String task, String request,
            Long from, Long until, Long ceiling, boolean requests) {
        this(category, source, outcome, task, request, from, until, ceiling, requests, null);
    }

    InspectorHistoryFilter(String category, String source, String outcome, String task, String request,
            Long from, Long until, Long ceiling, boolean requests, Range range) {
        this(category,source,outcome,task,request,from,until,ceiling,requests,range,null);
    }

    InspectorHistoryFilter(String category, String source, String outcome, String task, String request,
            Long from, Long until, Long ceiling, boolean requests, Range range, ObservationDistribution.Focus focus) {
        this.focus=focus;
        this.range = range;
        this.category=category; this.source=source; this.outcome=outcome; this.task=task; this.request=request;
        this.from=from; this.until=until; this.ceiling=ceiling; this.requests=requests;
    }

    InspectorHistoryFilter refreshed(long now) {
        return new InspectorHistoryFilter(category, source, outcome, task, request,
                range == null ? from : range.start(now), until, null, requests, range);
    }
}
