package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.*;
import android.animation.ValueAnimator;
import java.util.*;
import static java.lang.Math.*;

/** The chart is a single continuous surface. A view change never changes the report snapshot. */
final class ObservationChartFace extends View {
    static final int OVERVIEW = 0, TIME = 1, RELATIONS = 2;
    // The three categories use 0...2; non-overlapping control ranges identify pressed styles.
    static final int RESET = 3, EXPAND = 4, HEADER = 5, REASON = 10, DAY = 32, SOURCE = 64;
    static final float BASE = 294;
    final InspectorViews u;
    final InspectorHistoryQuery q;
    final boolean zh;
    final float density;
    int mode, route, period = -1, origin = -1;
    ObservationDistribution data;
    ObservationDistribution.Tally detail;
    InspectorHistoryDatabase.Page page;
    int active = -1, pressed = -1;
    float w;
    int[] colors;
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    final int ink, sub, line;
    Canvas c;
    int breakdown = -1;
    ArrayList<String> keys = new ArrayList<>();
    ValueAnimator transition;
    float phase;
    float bottom = BASE, extent = BASE;
    float height;
    ObservationChartFace(InspectorViews ui, InspectorHistoryQuery query) {
        super(ui.context);
        u = ui;
        q = query;
        density = getResources().getDisplayMetrics().density;
        zh = "zh".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
        colors = new int[] {color(0x167764, 0x89dfc1), color(0xad5c19, 0xf3b377), color(0xb2403e, 0xff9084)};
        ink = u.ink;
        sub = u.sub;
        line = color(0x9ab7ad, 0x506b69);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    int color(int day, int night) {
        return 0xff000000 | (u.dark ? night : day);
    }
    String reportCount(int n) {
        return String.format(u.s(n == 1 ? R.string.pv_overview_one : R.string.pv_overview_count), num(n));
    }
    String num(int n) {
        return String.format(Locale.ROOT, "%,d", n);
    }
    int tint(int col, float opacity) {
        return (col & 0xffffff) | (Math.round(255 * opacity) << 24);
    }
    String name(int i) {
        return new String[] {u.s(R.string.pv_history_accepted), u.s(R.string.pv_history_discarded),
                u.s(R.string.pv_overview_no_fix)}[i];
    }
    String reason(String k) { return label(u,k); }
    static String label(InspectorViews u,String k) {
        if (k == null || k.isEmpty())
            return u.s(R.string.pv_overview_missing);
        switch (k) {
            case "sampleTimeRepeated":
                return u.s(R.string.pv_history_duplicate);
            case "sampleOutOfOrder":
                return u.s(R.string.pv_overview_older);
            case "networkCacheReplay":
                return u.s(R.string.pv_history_cached);
            case "coordinateRejected":
                return u.s(R.string.pv_history_invalid_coordinate);
            case "system":
                return u.s(R.string.pv_overview_system);
            case "wifi":
                return "Wi-Fi";
            case "gnss":
                return "GNSS";
            case "cellular":
                return u.s(R.string.pv_overview_cell);
            case "network":
                return u.s(R.string.pv_track_network_unspecified);
            case "offline":
                return u.s(R.string.pv_overview_offline);
            case "cache":
                return u.s(R.string.pv_overview_cache);
            default:
                return u.s(R.string.pv_overview_unknown);
        }
    }
    Map<String, Integer> parts() {
        return breakdown == 0 ? detail.sources : detail.reasons;
    }

    String selectionLabel() {
        if (q.page.selectionExpired)
            return u.s(R.string.pv_overview_range_expired);
        if (data == null || q.selection == null)
            return "";
        if (q.selection.source != null)
            return reason(q.selection.source);
        return period < 0 ? "" : data.periods.get(period);
    }
    void renderScope() {
        if (q.page == page)
            return;
        page = q.page;
        data = q.page.distribution;
        active = ObservationDistribution.kinds.indexOf(q.category);
        if (data == null || data.total == 0) {
            settle(OVERVIEW);
            height = 0;
            detail = null;
            keys.clear();
            return;
        }
        detail = data.detail(q.selection);
        period = data.period(q.selection);
        origin = q.selection == null ? -1 : data.origins.indexOf(q.selection.source);
        if (mode == RELATIONS && !data.hasFlow)
            settle(OVERVIEW);
        if (mode == OVERVIEW && q.selection != null && (q.selection.source == null || data.hasFlow))
            settle(q.selection.source == null ? TIME : RELATIONS);
        breakdown = active == 2 ? -1 : active == 0 || active < 0 && detail.reasons.isEmpty() ? 0 : 1;
        keys.clear();
        if (breakdown >= 0 && !(breakdown == 0 && parts().size() < 2 && active < 0)) {
            keys.addAll(parts().keySet());
            keys.sort((a, b) -> {
                int order = Integer.compare(parts().get(b), parts().get(a));
                return order != 0 ? order : a.compareTo(b);
            });
        }
        computeSize();
    }
    void computeSize() {
        float span = 0;
        for (String key : data.origins) span += max(50, weight(sum(data.flows.get(key))) + 10);
        extent = max(BASE, span + 88);
        float measured = (route == RELATIONS && (mode == RELATIONS || phase > 0) ? extent : BASE) + 12
                + (keys.isEmpty() ? 0 : 48 + keys.size() * 44);
        if (height != measured) {
            height = measured;
            requestLayout();
        }
        invalidate();
    }
    float weight(int n) {
        return 110f * n / data.total;
    }
    static int sum(int[] v) {
        return v[0] + v[1] + v[2];
    }
    static float mix(float from, float to, float t) {
        return from + (to - from) * t;
    }
    static int blend(int from, int to, float t) {
        return Color.rgb(round(mix(Color.red(from), Color.red(to), t)),
                round(mix(Color.green(from), Color.green(to), t)), round(mix(Color.blue(from), Color.blue(to), t)));
    }
    static float ramp(float t, float start, float end) {
        float x = min(1, max(0, (t - start) / (end - start)));
        return x * x * (3 - 2 * x);
    }
    void settle(int view) {
        if (transition != null)
            transition.cancel();
        mode = route = view;
        phase = mode == OVERVIEW ? 0 : 1;
    }
    void navigate(int next) {
        if (next == mode)
            return;
        if (transition != null)
            transition.cancel();
        if (next != OVERVIEW) {
            if (route != next)
                phase = 0;
            route = next;
        }
        mode = next;
        float end = next == OVERVIEW ? 0 : 1;
        if ((android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) || phase == end) {
            settle(next);
            computeSize();
            return;
        }
        computeSize();
        transition = ValueAnimator.ofFloat(phase, end);
        transition.setDuration(max(1, round((route == TIME ? 590 : 840) * abs(end - phase))));
        transition.setInterpolator(null);
        transition.addUpdateListener(v -> {
            phase = (float) v.getAnimatedValue();
            if (phase == 0)
                computeSize();
            invalidate();
        });
        transition.start();
    }
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pressed = -1;
        settle(mode);
        if (data != null && data.total > 0)
            computeSize();
    }
    @Override
    protected void onMeasure(int width, int h) {
        setMeasuredDimension(MeasureSpec.getSize(width), Math.round(height * density));
    }
    void fill(int col) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
    }
    void pen(int col, float width) {
        fill(col);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.BUTT);
    }
    void gradient(float x, float y, float X, float Y, int a, int b) {
        fill(Color.WHITE);
        p.setShader(new LinearGradient(x, y, X, Y, a, b, Shader.TileMode.CLAMP));
    }
    void mist(float x, float y, float radius, int col, float strength) {
        fill(Color.WHITE);
        p.setShader(new RadialGradient(x, y, radius, tint(col, strength), tint(col, 0), Shader.TileMode.CLAMP));
        c.drawCircle(x, y, radius, p);
    }
    void text(String str, float x, float y, float size, float limit, int col, int align, int face) {
        if (limit <= 0)
            return;
        fill(col);
        size *= max(1, min(size >= 18 ? 1.06f : 1.14f, getResources().getConfiguration().fontScale));
        p.setTypeface(face == 2     ? u.serif
                        : face == 3 ? Typeface.MONOSPACE
                        : face == 1 ? Typeface.create("sans-serif-medium", 0)
                                    : Typeface.DEFAULT);
        p.setTextSize(size);
        p.setTextAlign(align < 0 ? Paint.Align.LEFT : align == 0 ? Paint.Align.CENTER : Paint.Align.RIGHT);
        float measured = p.measureText(str);
        if (measured > limit)
            p.setTextSize(size * limit / measured);
        c.drawText(str, x, y - (p.ascent() + p.descent()) * .5f, p);
    }
    void dot(float x, float y, float radius, int col) {
        fill(col);
        c.drawCircle(x, y, radius, p);
    }
    void rule(float x, float y, float X, float Y, int col, float width) {
        pen(col, width);
        c.drawLine(x, y, X, Y, p);
    }
    void caret(float x, float y, int col) {
        rule(x - 2, y - 3, x + 1, y, col, 1.1f);
        rule(x + 1, y, x - 2, y + 3, col, 1.1f);
    }
    void box(float x, float y, float right, float base, float r, int col) {
        fill(col);
        c.drawRoundRect(x, y, right, base, r, r, p);
    }
    void arc(float x, float y, float rad, float width, float start, float angle, int col) {
        pen(col, width);
        c.drawArc(x - rad, y - rad, x + rad, y + rad, start, angle, false, p);
    }
    void ring(boolean tracks) {
        float x = w * .257f, y = 134, r = min(w * .228f, 83);
        c.save();
        c.translate(x, y);
        c.scale(r / 80, r / 80);
        mist(3, 7, 89, 0xff04201f, .32f);
        gradient(-36, -65, 40, 70, color(0xfffef5, 0x475b57), color(0xb3cbc1, 0x142527));
        c.drawCircle(0, 0, 79, p);
        arc(0, 0, 79, .8f, 0, 360, tint(Color.WHITE, u.dark ? .22f : .8f));
        arc(0, 0, 77, .65f, 0, 360, tint(ink, .21f));
        gradient(0, -63, 0, 65, color(0xe1ebe1, 0x142628), color(0xf7f8eb, 0x243b37));
        c.drawCircle(0, 0, 65, p);
        arc(0, 0, 63, .7f, 0, 360, tint(ink, .18f));
        arc(0, 0, 61, .8f, 0, 360, tint(Color.WHITE, u.dark ? .1f : .9f));
        arc(0, 0, 70, 10, 0, 360, color(0x9bb8ac, 0x102224));
        if (tracks) {
            float angle = -90;
            for (int k = 0; k < 3; k++) {
                if (data.counts[k] == 0)
                    continue;
                float sweep = 360f * data.counts[k] / data.total;
                boolean lit = active < 0 || active == k;
                int col = colors[k];
                float strength = lit ? 1 : .18f;
                float gap = data.total == data.counts[k] ? 0 : min(1.5f, sweep * .12f);
                float a = angle + gap / 2, b = sweep - gap;
                arc(0, 0, 70, lit ? 10 : 7, a, b, tint(col, strength));
                arc(0, 0, 73.7f, 2, a, b, tint(Color.WHITE, strength * .25f));
                arc(0, 0, 66, 1.9f, a, b, tint(0xff09191d, strength * .29f));
                arc(0, 0, 74.9f, .65f, a, b, tint(Color.WHITE, .83f * strength));
                if (lit) {
                    arc(0, 0, 69, 19, a, b, tint(col, .105f));
                    arc(0, 0, 69, 25, a, b, tint(col, .05f));
                    if (sweep < 4) {
                        double theta = toRadians(angle + sweep / 2);
                        float px = (float) (cos(theta) * 70), py = (float) (sin(theta) * 70);
                        mist(px, py, 8, col, .6f);
                        dot(px, py, 3.2f, color(0xfffcf0, 0x132626));
                        dot(px, py, 2.4f, col);
                    }
                }
                angle += sweep;
            }
        }
        for (int j = 0; j < 120; j++) {
            int col = j % 10 == 0 ? tint(ink, .8f) : tint(ink, .31f);
            rule(0, -59, 0, j % 10 == 0 ? -52 : j % 5 == 0 ? -54 : -56.8f, col, j % 10 == 0 ? 1 : .58f);
            c.rotate(3);
        }
        mist(-27, -30, 60, 0xffffffff, u.dark ? .08f : .48f);
        if (active >= 0 || period >= 0)
            text(num(data.total), 0, -6, 43, 101, ink, 0, 2);
        text(u.s(R.string.pv_overview_total), 0, 22, 11, 76, sub, 0, 1);
        c.restore();
    }
    // Each count keeps its identity as its arc becomes a result port.
    void labels(float t) {
        float move = ramp(t, .09f, .6f);
        float fade = 1 - ramp(t, .02f, .24f);
        float in = ramp(t, .35f, .58f);
        float edge = w - min(98, max(69, w * .228f));
        float[] dst = t > 0 ? centers(false) : null;
        for (int i = 0; i < 3; i++) {
            float l = w * .511f, r = w - 10, y = 82 + i * 52;
            if (fade > 0) {
                layer(fade);
                if (i != 0)
                    rule(l + 9, y - 26, r - 8, y - 26, tint(line, .55f), .6f);
                if (active == i || pressed == i)
                    box(l, y - 22, r, y + 22, 12, tint(colors[i], pressed == i ? .22f : .12f));
                dot(l + 11, y, 3.2f, colors[i]);
                text(name(i), l + 22, y, 13, min(53, (r - l) * .35f), sub, -1, 1);
                if (data.counts[i] > 0)
                    caret(r - 8, y, sub);
                c.restore();
            }
            float anchor = dst == null ? y : mix(y, dst[i], move);
            if (in > 0) {
                if (active == i || pressed == i)
                    box(edge + 6, anchor - 23, w - 7, anchor + 23, 10, tint(colors[i], .14f * in));
                text(name(i), w - 14, anchor - 12, 12, w - edge - 24, tint(sub, in), 1, 1);
            }
            int n = origin >= 0 && t > 0 ? detail.counts[i] : data.counts[i];
            int color = blend(active == i ? colors[i] : ink, n == 0 ? sub : colors[i], move);
            text(num(n), mix(r - 20, w - 14, move), anchor + 10 * move, 26,
                    mix(max(32, r - l - 93), w - edge - 24, move), color, 1, 2);
        }
    }
    void header() {
        boolean home = mode == OVERVIEW;
        String title = home    ? u.s(R.string.pv_overview_reports)
                : mode == TIME ? u.s(R.string.pv_overview_receipt)
                               : u.s(R.string.pv_overview_relations);
        boolean entry = home && data.hasFlow;
        float dx = entry ? (zh ? 127 : min(156, w * .49f)) : home ? min(132, w * .42f) : 88;
        float left = w - 13 - dx;
        text(title, 18, 28, 16, left - 28, ink, -1, 1);
        if (home && !entry) {
            String subtitle = data.origins.size() == 1 ? reason(data.origins.get(0)) : reportCount(data.total);
            text(subtitle, w - 18, 28, 13, min(w * .48f, 130), sub, 1, 1);
        } else {
            box(left, 10, w - 13, 46, 18, tint(ink, pressed == HEADER ? .15f : .075f));
            if (home) {
                pen(sub, 1.5f);
                for (int i = -1; i <= 1; i++) {
                    Path fork = new Path();
                    fork.moveTo(left + 13, 28);
                    fork.cubicTo(left + 20, 28, left + 20, 28 + i * 5, left + 27, 28 + i * 5);
                    c.drawPath(fork, p);
                }
                text(u.s(R.string.pv_overview_flows), left + 34, 28, 13, dx - 56, ink, -1, 1);
                caret(w - 27, 28, sub);
            } else {
                rule(left + 20, 24, left + 16, 28, ink, 1.4f);
                rule(left + 16, 28, left + 20, 32, ink, 1.4f);
                text(u.s(R.string.pv_overview_home), left + 29, 28, 13, dx - 37, ink, -1, 1);
            }
        }
    }
    void layer(float opacity) {
        if (opacity < 1)
            c.saveLayerAlpha(0, 48, w, bottom, Math.round(opacity * 255));
        else
            c.save();
    }
    void timeline(float t) {
        float unfold = ramp(t, .09f, .88f), grow = ramp(t, .26f, .94f);
        float lines = ramp(t, .39f, .81f), axis = ramp(t, .71f, .97f), early = 1 - ramp(t, 0, .4f);
        float floor = mix(259, 198, unfold);
        int n = data.days.length;
        float step = (w - 28) / n, thick = min(34, step * .54f), dx = (w - 36) / data.bins.length;
        int peak = 1;
        for (int[] day : data.days) peak = max(peak, active < 0 ? sum(day) : day[active]);
        rule(17, floor, w - 17, floor, tint(sub, .44f), .6f);
        if (early > 0) {
            layer(early);
            if (pressed == EXPAND)
                box(9, 219, w - 9, 287, 13, tint(ink, .07f));
            for (int j = 0; j <= data.bins.length; j++) {
                float x = 18 + dx * j;
                if (j % data.perGroup == 0)
                    rule(x, floor - 37, x, floor + 4, tint(line, .38f), .6f);
                rule(x, floor - 1.6f, x, floor + 1.6f, tint(sub, .58f), .6f);
            }
            text(data.first, 18, 276, 10.3f, w * .3f, sub, -1, 3);
            text(data.last, w - 18, 276, 10.3f, w * .3f, sub, 1, 3);
            float cx = w * .5f;
            text(u.s(R.string.pv_overview_receipt), cx - 6, 275, 11.5f, w * .27f, ink, 0, 1);
            float a = cx + min(w * .15f, zh ? 26 : 40);
            rule(a - 3, 277, a, 274, ink, 1.2f);
            rule(a, 274, a + 3, 277, ink, 1.2f);
            c.restore();
        }
        if (lines > 0) {
            for (int j = 1; j <= 2; j++)
                rule(16, floor - j * 37, w - 16, floor - j * 37, tint(line, lines * .32f), .55f);
            if (period >= 0 || pressed >= DAY && pressed < SOURCE) {
                int k = pressed >= DAY && pressed < SOURCE ? pressed - DAY : period;
                box(15 + step * k, 101, 13 + step * (k + 1), 222, 8, tint(ink, .085f * lines));
            }
        }
        for (int i = 0; i < n; i++) {
            int[] day = data.days[i];
            float x = 14 + step * (i + .5f), y = floor;
            for (int k = 0; k < 3; k++) {
                if (day[k] == 0)
                    continue;
                boolean lit = active < 0 || active == k;
                int col = colors[k];
                float h = lit ? day[k] * 74f / peak : 0;
                if (t < .96f) {
                    float offset = 0;
                    for (int b = i * data.perGroup; b < (i + 1) * data.perGroup; b++) {
                        int[] row = data.bins[b];
                        if (row[k] == 0)
                            continue;
                        float unit = 33f / data.maxBin;
                        float base = floor - (k > 0 ? row[0] + (k > 1 ? row[1] : 0) : 0) * unit;
                        float z = mix(base, y - offset, grow);
                        float a = mix(18 + dx * (b + .5f), x, unfold);
                        float half = mix(dx * .335f, thick / 2, grow);
                        float dh = mix(unit * row[k], lit ? row[k] * 74f / peak : 0, grow);
                        float alpha = (lit ? 1 : .17f) * (1 - ramp(t, .72f, .96f));
                        if (dh > .02f) {
                            gradient(a, z, a, z - dh, tint(col, .68f * alpha), tint(col, alpha));
                            c.drawRect(a - half, z - dh, a + half, z, p);
                            if (dh < 2)
                                dot(a, z - dh - 1, 1.5f, tint(col, alpha * early));
                        }
                        offset += lit ? row[k] * 74f / peak : 0;
                    }
                }
                float light = ramp(t, .67f, .98f);
                if (h > 0 && light > 0) {
                    if (h > 5)
                        mist(x, y - h, thick * 1.1f, col, .18f * light);
                    gradient(x, y, x, y - h, tint(col, .47f * light), tint(col, light));
                    float r = min(3, h * .14f);
                    c.drawRoundRect(x - thick / 2, y - h, x + thick / 2, y, r, r, p);
                    if (h > 4) {
                        for (float b = 2; b < thick - 1; b += 2.6f)
                            rule(x - thick / 2 + b, y - h + 2, x - thick / 2 + b, y - 1,
                                    tint(Color.WHITE, .24f * light), .65f);
                        rule(x - thick / 2 + 2, y - h + 1, x + thick / 2 - 2, y - h + 1, tint(Color.WHITE, .6f * light),
                                .8f);
                    } else
                        dot(x, y - h - 1.8f, 1.8f, tint(col, light));
                }
                y -= h;
            }
            if (lines > 0) {
                int amount = active < 0 ? sum(day) : day[active];
                text(num(amount), x, y - 10, 11.5f, step - 6, tint(active < 0 ? ink : colors[active], lines), 0, 1);
                String date = data.dates.get(i);
                if (data.daily && step < 41 && i > 0 && i < n - 1 && !date.endsWith("/1"))
                    date = date.substring(date.indexOf('/') + 1);
                boolean sparse = step < 57 && date.length() > 6;
                if (!sparse || i % 2 == 0)
                    text(date, x, 211, 10.8f, sparse ? step * 1.6f : step - 5, tint(sub, axis), 0, 3);
            }
        }
        int[] summary = period < 0 ? data.counts : detail.counts;
        int amount = active < 0 ? sum(summary) : summary[active];
        float move = ramp(t, .02f, .7f), scale = min(w * .228f, 83) / 80;
        if (active < 0 && period < 0) {
            String count = num(amount);
            p.setTypeface(u.serif);
            p.setTextSize(43);
            float startWidth = min(101, p.measureText(count)) * scale;
            text(count, mix(w * .257f - startWidth / 2, 18, move), mix(134 - 6 * scale, 76, move),
                    mix(43 * scale, 44, move), mix(101 * scale, w * .42f, move), ink, -1, 2);
        } else if (t > .12f)
            text(num(amount), 18, 76, 44, w * .42f, tint(active < 0 ? ink : colors[active], ramp(t, .12f, .52f)), -1,
                    2);
        if (lines <= 0)
            return;
        layer(lines);
        String span = period >= 0 ? data.periods.get(period)
                : data.daily      ? u.s(R.string.pv_overview_calendar)
                                  : u.s(R.string.pv_overview_time);
        if (active >= 0 && period >= 0 && !data.daily) {
            text(name(active), w - 18, 66, 12, w * .5f, sub, 1, 1);
            text(span, w - 18, 84, 12, w * .54f, ink, 1, 3);
        } else
            text((active < 0 ? "" : name(active) + " · ") + span, w - 18, 76, 13, w * .5f, sub, 1, 1);
        c.restore();
        layer(ramp(t, .52f, .87f));
        for (int k = 0; k < 3; k++) {
            float d = (w - 24) / 3, l = 12 + d * k;
            if (k > 0)
                rule(l, 235, l, 273, tint(line, .63f), .6f);
            if (active == k || pressed == k)
                box(l + 4, 227, l + d - 4, 283, 10, tint(colors[k], .15f));
            dot(l + 15, 240, 3, colors[k]);
            text(name(k), l + 24, 240, 12, d - 30, sub, -1, 1);
            text(num(summary[k]), l + 12, 263, 27, d - 37, active == k ? colors[k] : ink, -1, 2);
            if (summary[k] > 0)
                caret(l + d - 15, 262, sub);
        }
        c.restore();
    }
    float[] centers(boolean origins) {
        int n = origins ? data.origins.size() : 3;
        float[] result = new float[n];
        float span = 0;
        for (int i = 0; i < n; i++) {
            int amount = origins ? sum(data.flows.get(data.origins.get(i))) : data.counts[i];
            float item = max(50, weight(amount) + 10);
            result[i] = span + item / 2;
            span += item;
        }
        for (int i = 0; i < n; i++) result[i] += 54 + (extent - 88 - span) * (i + .5f) / n;
        return result;
    }
    void unwind(float t, float edge, float[] targets) {
        float p = ramp(t, .15f, .6f), separate = ramp(t, .46f, .68f);
        double half = PI * (1 - p);
        float r = min(w * .228f, 83) * .875f;
        float mid = mix(134, (54 + extent - 34) / 2, separate);
        float reach = mix(r, 55, p) + 12 * (float) sin(PI * p);
        float x = mix(w * .257f + r, edge, p);
        double rotation = PI * .5 * (1 - ramp(t, .02f, .19f));
        float radius = p < .996f ? (float) (reach / sin(min(half, PI / 2))) : 0;
        float offset = 0, width = mix(r / 7, 4, p);
        for (int k = 0; k < 3; k++) {
            int n = data.counts[k];
            if (n == 0)
                continue;
            float share = (float) n / data.total;
            float focus = active < 0 || active == k ? 1 : .19f;
            if (origin >= 0)
                focus *= 1 - .9f * ramp(t, .7f, 1);
            int col = colors[k];
            float dy = separate * (targets[k] - mid - (offset + share / 2 - .5f) * 110);
            if (p < .996f) {
                float phi = (float) (rotation + half * (2 * offset - 1));
                float angle = (float) toDegrees(phi), sweep = (float) toDegrees(half * 2 * share);
                float gap = min(1.5f * (1 - p), sweep * .12f);
                float X = x - radius, Y = mid + dy;
                arc(X, Y, radius, width + 10, angle, sweep, tint(col, .09f * focus));
                arc(X, Y, radius, width, angle + gap / 2, sweep - gap, tint(col, focus));
                arc(X, Y, radius + width * .32f, 1, angle + gap / 2, sweep - gap, tint(Color.WHITE, .4f * focus));
                if (share < .011f) {
                    double a = phi + half * share;
                    dot(X + (float) cos(a) * radius, Y + (float) sin(a) * radius, 2.4f, tint(col, focus));
                }
            } else {
                float top = mid + (offset - .5f) * 110 + dy;
                box(edge - 2, top, edge + 2, top + 110 * share, 1, tint(col, focus));
                if (110 * share < 3)
                    dot(edge, top + 55 * share, 2.5f, tint(col, focus));
            }
            offset += share;
        }
    }
    void ribbon(float left, float right, float from, float to, float h, int col, float alpha, float t) {
        float reach = ramp(t, .56f, .99f);
        if (reach <= 0)
            return;
        float x = mix(right, left, reach), a = mix(x, right, .46f), b = mix(x, right, .54f);
        float y = mix(to, from, ramp(t, .56f, .96f));
        Path path = new Path();
        path.moveTo(x, y);
        path.cubicTo(a, y, b, to, right, to);
        path.lineTo(right, to + h);
        path.cubicTo(b, to + h, a, y + h, x, y + h);
        path.close();
        if (h >= .65f) {
            gradient(x, 0, right, 0, tint(col, .6f * alpha), tint(col, .93f * alpha));
            c.drawPath(path, p);
            c.save();
            c.clipPath(path);
            float glow = mix(x, right, .37f + .22f * reach);
            mist(glow, (y + to + h) / 2, 48, color(0xfffdf0, 0xdffff4), alpha * (u.dark ? .15f : .36f));
            for (float off = 1; off < h; off += 2.55f) {
                Path fiber = new Path();
                fiber.moveTo(x, y + off);
                fiber.cubicTo(a, y + off, b, to + off, right, to + off);
                pen(tint(Color.WHITE, alpha * .24f), .58f);
                c.drawPath(fiber, p);
            }
            c.restore();
        }
        if (h < 1.2f) {
            path.reset();
            path.moveTo(x, y + h / 2);
            path.cubicTo(a, y + h / 2, b, to + h / 2, right, to + h / 2);
            pen(tint(col, alpha * .85f), .65f);
            c.drawPath(path, p);
        }
        if (h < 3) {
            dot(x, y + h / 2, 1.95f, tint(col, alpha));
            dot(right, to + h / 2, 1.95f, tint(col, alpha));
        }
        rule(x, y, x, y + h, tint(col, alpha), 2);
        rule(right, to, right, to + h, tint(col, alpha), 3);
    }
    void relations(float t) {
        float[] src = centers(true), dst = centers(false);
        float left = min(102, max(75, w * .247f)), right = w - min(98, max(69, w * .228f));
        float reveal = ramp(t, .55f, .86f);
        float[] targets = dst.clone();
        for (int k = 0; k < 3; k++) targets[k] -= weight(data.counts[k]) / 2;
        unwind(t, right, dst);
        if (t > .56f) {
            // Draw fine branches last, with stable ports on both sides of the bundle.
            for (int pass = 0; pass < 2; pass++) {
                float[] ends = targets.clone();
                for (int i = 0; i < src.length; i++) {
                    int[] row = data.flows.get(data.origins.get(i));
                    float start = src[i] - weight(sum(row)) / 2;
                    for (int k = 0; k < 3; k++) {
                        if (row[k] == 0)
                            continue;
                        float thick = weight(row[k]);
                        boolean lit = (origin < 0 || origin == i) && (active < 0 || active == k);
                        if ((pass == 1) == (thick < 1.2f))
                            ribbon(left, right, start, ends[k], thick, colors[k], lit ? 1 : .15f, t);
                        start += thick;
                        ends[k] += thick;
                    }
                }
            }
        }
        if (reveal <= 0)
            return;
        layer(reveal);
        for (int i = 0; i < src.length; i++) {
            String key = data.origins.get(i);
            int[] row = data.flows.get(key);
            int n = active < 0 ? sum(row) : row[active];
            float y = src[i];
            if (origin == i || pressed == SOURCE + i)
                box(7, y - 23, left - 6, y + 23, 10, tint(ink, .1f));
            String title = reason(key);
            if (!zh && key.equals("network")) {
                text(u.s(R.string.pv_overview_network), 14, y - 15, 10.5f, left - 23, sub, -1, 1);
                text(u.s(R.string.pv_overview_unspecified), 14, y - 4, 10.5f, left - 23, sub, -1, 0);
            } else
                text(title, 14, y - 11, 12, left - 22, sub, -1, 1);
            text(num(n), 14, y + 11, 23, left - 22, n > 0 ? ink : sub, -1, 2);
        }
        int[] visible = origin < 0 ? data.counts : detail.counts;
        int n = active < 0 ? sum(visible) : visible[active];
        String title = origin >= 0 ? reason(data.origins.get(origin))
                : active >= 0      ? name(active)
                                   : u.s(R.string.pv_overview_all);
        String result = reportCount(n);
        if (origin >= 0 && active >= 0 && sum(visible) > 0) {
            title = zh ? title + " 中" + name(active) : name(active) + " · " + title;
            double rate = 100d * n / sum(visible);
            String value = rate > 0 && rate < .1 ? "<0.1%"
                    : rate > 99.9 && rate < 100  ? ">99.9%"
                                                 : String.format(Locale.ROOT, "%.1f%%", rate);
            result = num(n) + " / " + num(sum(visible)) + " · " + value;
        }
        text(title, 16, extent - 18, 12, w * .45f, sub, -1, 1);
        text(result, w - 16, extent - 18, 12, w * .48f, ink, 1, 1);
        c.restore();
    }
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (data == null || data.total == 0)
            return;
        c = canvas;
        c.save();
        c.scale(density, density);
        w = getWidth() / density;
        bottom = route == RELATIONS ? mix(BASE, extent, ramp(phase, .1f, .86f)) : BASE;
        Path face = new Path();
        face.addRoundRect(new RectF(.6f, .6f, w - .6f, bottom - .6f), 23, 23, Path.Direction.CW);
        c.save();
        c.clipPath(face);
        gradient(12, 0, w * .68f, bottom, color(0xe7eee4, 0x253c3c), color(0xd2e2da, 0x162b2e));
        c.drawPath(face, p);
        mist(w * .08f, 30, 200, color(0xffffed, 0x609182), u.dark ? .2f : .78f);
        mist(w * .93f, 255, 182, color(0xfff5d8, 0xbb8556), u.dark ? .11f : .38f);
        mist(w * .2f, bottom, 127, colors[0], u.dark ? .05f : .08f);
        header();
        boolean relation = route == RELATIONS && phase > 0;
        float home = 1 - ramp(phase, 0, relation ? .21f : .35f);
        if (home > 0) {
            layer(home);
            ring(!relation);
            if (!relation)
                labels(0);
            c.restore();
        }
        if (relation) {
            if (home > 0) {
                layer(home);
                timeline(0);
                c.restore();
            }
            relations(phase);
            labels(phase);
        } else
            timeline(phase);
        c.restore();
        pen(tint(line, .79f), .8f);
        c.drawPath(face, p);
        if (!keys.isEmpty()) {
            float y = bottom + 32;
            text(breakdown == 0 ? u.s(R.string.pv_overview_used_sources) : u.s(R.string.pv_overview_reasons), 1, y, 19,
                    w * .62f, ink, -1, 1);
            float a = zh ? (breakdown == 0 ? 109 : 108) : breakdown == 0 ? 202 : 105;
            String value = reportCount(detail.counts[breakdown]);
            float right = min(w * .33f, 26 + value.length() * 7);
            if (w - right > a + 9)
                rule(a, y, w - right, y, tint(line, .72f), .7f);
            text(value, w - 1, y, 12, right - 6, sub, 1, 1);
            int idx = 0;
            for (String key : keys) {
                int n = parts().get(key);
                y = bottom + 70 + 44 * idx;
                boolean selected = q.outcome != null && q.outcome.equals(key);
                if (pressed == idx + REASON || selected)
                    box(0, y - 20, w, y + 20, 8, tint(colors[breakdown], .1f));
                text(reason(key), 2, y, 13, w * .465f - 13, ink, -1, 1);
                float l = w * .465f, r = w - 75, limit = l + (r - l) * n / detail.counts[breakdown];
                rule(l, y, r, y, tint(line, .45f), 2);
                gradient(l, y, limit, y, tint(colors[breakdown], .54f), colors[breakdown]);
                c.drawRoundRect(l, y - 1.9f, limit, y + 1.9f, 1.9f, 1.9f, p);
                text(num(n), w - (breakdown == 1 ? 19 : 3), y, 14, 47, ink, 1, 3);
                if (breakdown == 1)
                    caret(w - 6, y, sub);
                idx++;
            }
        }
        c.restore();
        c = null;
    }
}
