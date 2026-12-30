package com.sandrox.puntivia.inspector;

import java.text.SimpleDateFormat;
import java.util.*;

/** Counts independent reports before applying a detail selection. Dates are local, end-exclusive. */
final class ObservationDistribution {
    static final List<String> kinds = Arrays.asList("accepted", "discarded", "error");
    private static final List<String> sourceOrder =
            Arrays.asList("gnss", "network", "wifi", "cellular", "system", "offline", "cache", "unknown", "");
    static final class Focus {
        final String source;
        final long from, until;
        Focus(String source) {
            this.source = source;
            from = until = 0;
        }
        Focus(long from, long until) {
            this.from = from;
            this.until = until;
            source = null;
        }
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Focus))
                return false;
            Focus f = (Focus) other;
            return from == f.from && until == f.until && Objects.equals(source, f.source);
        }
        @Override
        public int hashCode() {
            return Objects.hash(source, from, until);
        }
    }

    /** The chart is scoped before category, reason or a tap on its own ports. */
    static final class Scope {
        final String source;
        final Long from, until;
        final long ceiling;
        final TimeZone zone;
        Scope(InspectorHistoryFilter query, long ceiling) {
            source = query.source;
            from = query.from;
            until = query.until;
            this.ceiling = ceiling;
            zone = TimeZone.getDefault();
        }
        boolean matches(Scope other) {
            return ceiling == other.ceiling && Objects.equals(from, other.from) && Objects.equals(until, other.until)
                    && Objects.equals(source, other.source) && zone.equals(other.zone);
        }
    }

    static final class Tally {
        final int[] counts = new int[3];
        final Map<String, Integer> reasons = new HashMap<>(), sources = new HashMap<>();
        private void accept(int kind, String reason, String source) {
            counts[kind]++;
            if (kind == 1)
                reasons.merge(reason, 1, Integer::sum);
            if (kind == 0)
                sources.merge(source, 1, Integer::sum);
        }
    }

    private static final class Report {
        final long time;
        final int kind;
        final String reason, source;
        Report(long time, int kind, String reason, String source) {
            this.time = time;
            this.kind = kind;
            this.reason = reason;
            this.source = source;
        }
    }
    final Scope scope;
    private final Tally whole = new Tally();
    private final Map<String, Tally> bySource = new HashMap<>();
    private final List<Tally> byTime = new ArrayList<>();
    private final List<Report> rows = new ArrayList<>();
    final int[] counts = whole.counts;
    final Map<String, int[]> flows = new HashMap<>();
    final List<String> origins = new ArrayList<>(), dates = new ArrayList<>(), periods = new ArrayList<>();
    final List<Long> boundaries = new ArrayList<>();
    int[][] days, bins;
    int total, maxBin, perGroup;
    boolean daily, hasFlow;
    String first, last;
    long start, end;

    ObservationDistribution(Scope scope) {
        this.scope = scope;
    }
    void add(long t, String category, String reason, String source) {
        int k = kinds.indexOf(category);
        if (k < 0 || (k == 1 && (reason == null || reason.isEmpty())))
            throw new IllegalArgumentException("Invalid observation metadata for " + category);
        if (total++ == 0)
            start = t;
        end = t;
        String key = source == null ? "" : source;
        rows.add(new Report(t, k, reason, key));
        whole.accept(k, reason, key);
        bySource.computeIfAbsent(key, ignored -> new Tally()).accept(k, reason, key);
    }
    int period(Focus focus) {
        if (focus == null || focus.source != null)
            return -1;
        int i = boundaries.indexOf(focus.from);
        return i >= 0 && i < days.length && boundaries.get(i + 1) == focus.until ? i : -1;
    }
    Tally detail(Focus focus) {
        if (focus == null)
            return whole;
        if (focus.source != null)
            return bySource.get(focus.source);
        int i = period(focus);
        return i < 0 ? null : byTime.get(i);
    }

    private static int order(String label) {
        int i = sourceOrder.indexOf(label);
        return i < 0 ? sourceOrder.size() : i;
    }
    private void buildOrigins() {
        origins.addAll(flows.keySet());
        origins.sort(Comparator.comparingInt(ObservationDistribution::order).thenComparing(s -> s));
        int labels = 0;
        boolean split = false;
        for (String key : origins) {
            if (!sourceOrder.contains(key) || key.equals("unknown") || key.isEmpty())
                continue;
            labels++;
            int[] row = flows.get(key);
            if ((row[0] > 0 ? 1 : 0) + (row[1] > 0 ? 1 : 0) + (row[2] > 0 ? 1 : 0) > 1)
                split = true;
        }
        hasFlow = labels >= 2 && split;
    }
    void finish() {
        if (total == 0)
            return;
        bySource.forEach((key, slice) -> flows.put(key, slice.counts));
        buildOrigins();
        Calendar day = Calendar.getInstance(scope.zone, Locale.ROOT);
        day.setTimeInMillis(start);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        // A wall clock correction can leave reports far outside the normal seven-day window.
        long span = end > start ? end - start : 0;
        int stride = (int) Math.max(1, Math.ceil(span / (8.0 * 86400000)));
        do {
            boundaries.add(day.getTimeInMillis());
            day.add(Calendar.DAY_OF_MONTH, stride);
        } while (day.getTimeInMillis() <= end);
        boundaries.add(day.getTimeInMillis());
        daily = boundaries.size() > 2;
        long unit = end - start >= 360000L ? 60000L : 1000L;
        if (!daily) {
            boundaries.clear();
            long a = start / unit, b = end / unit + 1, step = (b - a + 5) / 6;
            for (long i = a; i < b; i += step) boundaries.add(i * unit);
            boundaries.add(b * unit);
        }
        int n = boundaries.size() - 1;
        perGroup = Math.max(1, Math.round(44f / n));
        days = new int[n][3];
        bins = new int[n * perGroup][3];
        SimpleDateFormat format = new SimpleDateFormat(daily ? "M/d"
                        : unit == 60000                      ? "HH:mm"
                                                             : "HH:mm:ss",
                Locale.ROOT);
        format.setTimeZone(scope.zone);
        for (int i = 0; i < n; i++) {
            byTime.add(new Tally());
            String title = format.format(new Date(boundaries.get(i)));
            dates.add(title);
            long from = boundaries.get(i), to = boundaries.get(i + 1);
            periods.add((daily ? stride == 1 : to - from == unit) ? title : title + "–" + format.format(new Date(to)));
        }
        format.applyPattern(daily ? "MM/dd HH:mm" : "HH:mm:ss");
        first = format.format(new Date(start));
        last = format.format(new Date(end));
        int j = 0;
        for (Report report : rows) {
            long t = report.time;
            int k = report.kind;
            while (j + 1 < n && t >= boundaries.get(j + 1)) j++;
            byTime.get(j).accept(k, report.reason, report.source);
            days[j][k]++;
            long lo = boundaries.get(j), hi = boundaries.get(j + 1);
            int i = j * perGroup + (int) ((t - lo) * perGroup / (hi - lo));
            int[] bin = bins[i];
            bin[k]++;
            maxBin = Math.max(maxBin, bin[0] + bin[1] + bin[2]);
        }
        rows.clear();
    }
}
