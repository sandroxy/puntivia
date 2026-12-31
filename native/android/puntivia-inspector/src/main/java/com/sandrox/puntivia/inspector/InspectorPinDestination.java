package com.sandrox.puntivia.inspector;

import java.util.Collections;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;

/** Revalidate the exact shortcut on the archive worker. Never seek to a replacement mark. */
final class InspectorPinDestination {
    final Item item;
    final InspectorReviewMark mark;
    final InspectorSavedHistory saved;
    final InspectorRecording.Capture capture;
    final InspectorMarkedPeriods intervals;
    final InspectorTrack track;
    final InspectorReviewMark.Position start;
    final int index;

    private InspectorPinDestination(Item item,InspectorReviewMark mark,InspectorSavedHistory saved,
                                    InspectorRecording.Capture capture,InspectorMarkedPeriods intervals,
                                    InspectorTrack track,InspectorReviewMark.Position start,int index) {
        this.item=item;
        this.mark=mark;
        this.saved=saved;
        this.capture=capture;
        this.intervals=intervals;
        this.track=track;
        this.start=start;
        this.index=index;
    }

    static InspectorPinDestination read(InspectorRecordingArchive db,Item item) throws Exception {
        InspectorReviewMark.Target owner=new InspectorReviewMark.Target(item.id,item.saved==null);
        InspectorPinFocus focus=db.pins.selection(owner).focus;
        if(focus==null || item.shortcut==null || !item.shortcut.mark.id.equals(focus.mark.id)) return null;
        InspectorReviewMark mark=focus.mark;
        InspectorSavedHistory saved=null;
        InspectorRecording.Capture capture=null;
        InspectorMarkedPeriods intervals=null;
        InspectorTrack track;
        int index=-1;
        if(owner.recording) {
            capture=db.read(item.id);
            if(mark.period==null) track=capture.review(db);
            else {
                intervals=new InspectorMarkedPeriods(db,capture,Collections.singletonList(mark));
                index=intervals.index(mark);
                if(index<0) return null;
                track=intervals.track(mark);
            }
        } else {
            saved=db.snapshots.read(item);
            track=saved.track;
        }
        InspectorReviewMark.Position start=track==null ? null : mark.resolve(track);
        if(mark.reading!=InspectorReviewMark.Reading.PERIOD && (start==null || track.playback==null)) return null;
        return new InspectorPinDestination(item,mark,saved,capture,intervals,track,start,index);
    }

    void open(PuntiviaInspectorActivity host) {
        if(mark.trial==null) enter(host,start);
        else new InspectorMarkDirectory(host,new InspectorReviewMark.Target(item.id,saved==null),track)
                .showTrial(this,position->enter(host,position));
    }

    private void enter(PuntiviaInspectorActivity host,InspectorReviewMark.Position position) {
        if(!host.runtime.hasConsent() || host.trackPlayer!=null || host.recordingScreen!=null ||
                host.tools.page!=InspectorTools.Page.HISTORY || item.id.equals(host.recording.protectedID())) return;
        if(saved!=null) InspectorTrackPlayer.openMarked(host,track,InspectorReviewScope.saved(saved),position);
        else InspectorRecordingScreen.openShortcut(host,this,position);
    }
}
