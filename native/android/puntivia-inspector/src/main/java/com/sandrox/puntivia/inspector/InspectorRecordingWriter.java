package com.sandrox.puntivia.inspector;

import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.*;

/** Serializes consecutive callbacks into batches. Failed batches remain queued for an explicit retry. */
final class InspectorRecordingWriter {
    private static final Executor queue = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final File file;
    private InspectorRecordingArchive archive;
    private final ArrayList<Event> pending = new ArrayList<>();
    private boolean scheduled, blocked, near;
    private final InspectorRecording owner;

    InspectorRecordingWriter(File file, InspectorRecording owner) { this.file=file; this.owner=owner; }

    private InspectorRecordingArchive open() throws java.io.IOException {
        if (archive==null) archive=new InspectorRecordingArchive(file, MAX_BYTES);
        return archive;
    }

    interface Work<T> { T run(InspectorRecordingArchive archive) throws Exception; }
    interface Result<T> { void receive(T value, Exception failure); }

    <T> void perform(Work<T> work, Result<T> callback) {
        queue.execute(() -> {
            try {
                T result=work.run(open());
                main.post(() -> callback.receive(result,null));
            } catch (Exception failure) { main.post(() -> callback.receive(null,failure)); }
        });
    }

    void latest() {
        queue.execute(() -> {
            try {
                InspectorRecording.Capture capture = open().latest();
                boolean warning = near = archive.nearLimit();
                main.post(() -> owner.loaded(this,capture,warning,null));
            } catch (Exception error) { main.post(() -> owner.loaded(this,null,false,error)); }
        });
    }

    void submit(String id, Event event) {
        queue.execute(() -> {
            pending.add(event);
            if (blocked || scheduled) return;
            scheduled=true;
            queue.execute(() -> flush(id,false));
        });
    }

    void retry(String id) { queue.execute(() -> flush(id,true)); }

    private void flush(String id, boolean retry) {
        scheduled=false;
        if (pending.isEmpty() || (blocked && !retry)) return;
        try {
            Kind last = pending.get(pending.size()-1).kind;
            boolean warning = open().append(id,pending);
            pending.clear();
            blocked=false;
            if (retry || warning!=near || last==Kind.END || last==Kind.FULL) {
                near=warning;
                main.post(() -> owner.written(this,id,warning,last==Kind.END || last==Kind.FULL,null));
            }
        } catch (Exception error) {
            blocked=true;
            main.post(() -> owner.written(this,id,false,false,error));
        }
    }

    boolean delete(InspectorRecordingArchive db,String id,int entries,String protectedID) throws java.io.IOException {
        near=db.delete(id,entries,protectedID);
        return near;
    }

    void rename(String id, String title) {
        queue.execute(() -> {
            try {
                open().rename(id,title);
                main.post(() -> owner.renamed(this,id,title,null));
            } catch (Exception error) { main.post(() -> owner.renamed(this,id,title,error)); }
        });
    }

    void release(String id) {
        queue.execute(() -> {
            try { flush(id,false); }
            finally {
                pending.clear();
                if (archive!=null) archive.close();
                archive=null;
            }
        });
    }
}
