package com.sandrox.puntivia.inspector;

import java.util.function.BiConsumer;

/** The player retains the view the user opened, never a new query or a copy of every raw payload. */
final class InspectorRequestReview {
    final InspectorSavedHistory.Draft draft;
    private final InspectorHistoryPage.Visit visit;
    private boolean resolved;
    private InspectorReviewMark.Target target;

    InspectorRequestReview(InspectorSavedHistory.Draft draft,InspectorHistoryPage.Visit visit) {
        this.draft=draft;
        this.visit=visit;
    }

    // Only compare large batches when a snapshot of the same request and size exists.
    void resolve(PuntiviaInspectorActivity host,BiConsumer<InspectorReviewMark.Target,Exception> done) {
        if(resolved) { done.accept(target,null); return; }
        host.recording.access(db->db.snapshots.related(draft.record).stream().anyMatch(item->item.entries==draft.summary.count),
                (possible,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error!=null) { done.accept(null,error); return; }
            if(!possible) { resolved=true; done.accept(target,null); return; }
            host.history.collect(draft,(batch,issue)->{
                if(!host.runtime.hasConsent()) return;
                if(issue!=null) { done.accept(null,issue); return; }
                host.recording.access(db->db.snapshots.matching(batch),(key,failure)->{
                    if(!host.runtime.hasConsent()) return;
                    if(failure==null) {
                        resolved=true;
                        if(key!=null) target=new InspectorReviewMark.Target(key,false);
                    }
                    done.accept(target,failure);
                });
            });
        });
    }

    void save(PuntiviaInspectorActivity host,InspectorReviewMark mark,String name,BiConsumer<InspectorReviewMark.Target,Exception> done) {
        // Re-read on confirmation. New reports beyond the ceiling are irrelevant. Evicted ones are not.
        host.history.collect(draft,(batch,issue)->{
            if(!host.runtime.hasConsent()) return;
            if(issue!=null) { done.accept(null,issue); return; }
            host.recording.access(db->db.snapshots.saveMarked(batch,mark,name),(result,error)->{
                if(!host.runtime.hasConsent()) return;
                if(error==null) {
                    target=new InspectorReviewMark.Target(result.id,false);
                    resolved=true;
                    visit.snapshot=result.id;
                    visit.comparing=false;
                    host.recording.libraryChanged();
                }
                done.accept(target,error);
            });
        });
    }
}
