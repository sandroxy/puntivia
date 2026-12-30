package com.sandrox.puntivia.inspector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** Display-only geometry and receipt density. Never used to compute distances or reconstruct an observation. */
final class InspectorRecordingPreview {
    static final int BINS = 64;
    static final int ERROR = 64, PAUSE = 128;
    final Double distance;
    final byte[] data;

    InspectorRecordingPreview(Double distance, byte[] data) throws IOException {
        if (data.length < BINS*2 || data.length % 2 != 0) throw new IOException("Invalid recording preview");
        this.distance = distance;
        this.data = data;
    }

    InspectorRecordingPreview(InspectorRecording.Capture capture) {
        this(capture.started, capture.frozen, capture.reports, capture.path, capture.pauses);
    }

    InspectorRecordingPreview(long started, long until, List<InspectorTrackReports.Entry> reports,
            List<InspectorTrack.Vertex> path, List<long[]> pauses) {
        distance = path.isEmpty() ? null : path.get(path.size()-1).distance;
        byte[] ticks = new byte[BINS*2];
        long span = Math.max(1,until-started);
        for (InspectorTrackReports.Entry report : reports) {
            int i = bin(report.received-started,span)*2;
            if ("accepted".equals(report.category)) {
                if ((ticks[i]&63) < 63) ticks[i]++;
            } else if ("discarded".equals(report.category)) {
                if ((ticks[i+1]&255) < 255) ticks[i+1]++;
            } else ticks[i] |= ERROR;
        }
        for (long[] pause : pauses) {
            int end = bin(pause[1]-started,span);
            for (int i=bin(pause[0]-started,span); i<=end; i++) ticks[i*2] |= PAUSE;
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream(ticks.length + 64);
        output.write(ticks,0,ticks.length);
        sketch(path,output);
        data = output.toByteArray();
    }

    private static int bin(long elapsed, long span) {
        return Math.min(BINS-1,(int)(BINS*Math.max(0,elapsed)/(double)span));
    }

    // Local north-up projection, with a minimum 24 m horizontal field to contain tiny oscillations.
    // X and Y are in half-points. The high bit of Y starts a new stroke, even at a coincident cut.
    private static void sketch(List<InspectorTrack.Vertex> path, ByteArrayOutputStream output) {
        if (path.isEmpty()) return;
        double[] x = new double[path.size()];
        double west=0, east=0, north=-90, south=90;
        for (int i=0; i<path.size(); i++) {
            InspectorTrack.Vertex v=path.get(i);
            if (i>0) x[i] = x[i-1] + Math.IEEEremainder(v.point.longitude-path.get(i-1).point.longitude,360);
            west=Math.min(west,x[i]);
            east=Math.max(east,x[i]);
            north=Math.max(north,v.point.latitude);
            south=Math.min(south,v.point.latitude);
        }
        double cosine=Math.cos(Math.toRadians((north+south)/2));
        double scale=Math.min(160*111195.0/24,Math.min(160/((east-west)*cosine),120/(north-south)));
        int prevX=-1, prevY=-1;
        for (int i=0; i<path.size(); i++) {
            InspectorTrack.Vertex v=path.get(i);
            int u=(int)Math.round(80+(x[i]-(east+west)/2)*cosine*scale);
            int w=(int)Math.round(60+((north+south)/2-v.point.latitude)*scale);
            if (u==prevX && w==prevY) continue;
            output.write(u);
            output.write(w | (i==0 || v.link!=InspectorTrack.Link.CONTINUOUS ? 128 : 0));
            prevX=u;
            prevY=w;
        }
    }

    int points() { return data.length/2-BINS; }
    int x(int index) { return data[(BINS+index)*2]&255; }
    int y(int index) { return data[(BINS+index)*2+1]&127; }
    boolean starts(int index) { return data[(BINS+index)*2+1]<0; }
}
