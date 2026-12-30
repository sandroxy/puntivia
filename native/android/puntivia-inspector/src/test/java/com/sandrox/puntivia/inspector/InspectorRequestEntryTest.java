package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.sandrox.puntivia.location.PuntiviaLocation;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class InspectorRequestEntryTest {
    public static final class Host extends PuntiviaInspectorActivity {
        @Override protected PuntiviaLocation provideRuntime() { throw new AssertionError("Layout must not start location"); }
    }

    @Test public void longCountsAndPreciseTimesStayLegibleWhenRowsAreReused() {
        try (var lifecycle = Robolectric.buildActivity(Host.class)) {
            Host host = lifecycle.get();
            for (Locale language : new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) {
                Configuration traits = new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.fontScale = 1.3f;
                Context context = host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui = new InspectorViews(context,InspectorDisplay.swatch("gold",false));
                host.ui = ui;
                InspectorRequestEntry row = new InspectorRequestEntry(new InspectorToolLayout(ui,ui.toolPages[0]));
                InspectorHistoryText text = new InspectorHistoryText(host);
                InspectorTrack.Reader reader = new InspectorTrack.Reader(10000);
                Map<String,String> fields = new HashMap<>();
                fields.put("recordKind","request");
                fields.put("endedAtMs","386100000");
                fields.put("callbackCount","10000");
                var request = new InspectorHistoryDatabase.Record("r",1000,"completed",fields,Collections.emptyMap(),Collections.emptyMap());
                for (int n : new int[]{0,1,10000}) {
                    for (int i=reader.reports().size(); i<n; i++) {
                        reader.accept(new InspectorHistoryDatabase.Record("s"+i,1001+i,"providerFailed",
                                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap()));
                    }
                    var card = new InspectorRequestReading.Card(request,reader,Collections.emptyList());
                    row.bind(text,card,n,true,false);
                    for (int width : new int[]{272,380}) {
                        row.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                        row.layout(0,0,row.getMeasuredWidth(),row.getMeasuredHeight());
                        check(row.getChildAt(0));
                    }
                }
                ui.dockSurface.close();
            }
        }
    }

    private static void check(View view) {
        if (view.getVisibility()!=View.VISIBLE) return;
        if (view instanceof TextView) {
            TextView text = (TextView)view;
            assertEquals(text.getText().toString(),1,text.getLineCount());
            assertTrue(text.getText().toString(),text.getPaint().measureText(text.getText().toString())
                    <= text.getWidth()-text.getPaddingLeft()-text.getPaddingRight()+1);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View child = group.getChildAt(i);
                if(child.getVisibility()!=View.VISIBLE) continue;
                assertTrue("Child "+i+" ends at "+child.getRight()+" of "+group.getWidth(),child.getRight() <= group.getWidth());
                check(child);
            }
        }
    }
}
