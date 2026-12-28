package com.sandrox.puntivia.inspector;

import android.app.Dialog;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** Edge-to-edge borrowed map with a separate safe frame for controls. */
abstract class InspectorTrackWindow extends Dialog {
    final PuntiviaInspectorActivity host;
    final InspectorViews u;
    final FrameLayout canvas;
    final LinearLayout frame;

    private LinearLayout activeFrame;

    void controls(LinearLayout next) {
        next.setPadding(activeFrame.getPaddingLeft(),activeFrame.getPaddingTop(),
                activeFrame.getPaddingRight(),activeFrame.getPaddingBottom());
        activeFrame = next;
    }

    InspectorTrackWindow(PuntiviaInspectorActivity host, String tag) {
        super(host,android.R.style.Theme_Material_NoActionBar);
        this.host = host;
        u = host.ui;
        canvas = new FrameLayout(u.context);
        canvas.setBackgroundColor(u.canvas);
        canvas.setTag(tag);
        frame = u.row();
        activeFrame = frame;
        setContentView(canvas);
        Window window = getWindow();
        window.setLayout(MATCH_PARENT,MATCH_PARENT);
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(u.canvas));
        window.setStatusBarColor(Color.TRANSPARENT);
        // Older navigation bars always draw light controls, even on a light basemap.
        window.setNavigationBarColor(Build.VERSION.SDK_INT < 26 && !u.dark ? 0x66000000 : Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            window.getInsetsController().setSystemBarsAppearance(u.dark ? 0 : flags,flags);
            canvas.setOnApplyWindowInsetsListener((view,insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                activeFrame.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return WindowInsets.CONSUMED;
            });
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!u.dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
            canvas.setOnApplyWindowInsetsListener((view,insets) -> {
                activeFrame.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
                return insets.consumeSystemWindowInsets();
            });
        }
    }
}
