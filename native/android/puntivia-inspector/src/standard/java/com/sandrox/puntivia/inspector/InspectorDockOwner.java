package com.sandrox.puntivia.inspector;

import android.view.Window;

/** Standalone consumers retain native navigation with no backdrop or session resources. */
final class InspectorDockOwner implements AutoCloseable {
    InspectorDockOwner(Window window) {}
    boolean usesMapTexture() { return false; }
    InspectorDock create(InspectorViews ui) { return new InspectorDock(ui); }
    InspectorDock tasks(InspectorViews ui, int count) { return new InspectorDock(ui); }
    void foreground(boolean active) {}
    @Override public void close() {}
}
