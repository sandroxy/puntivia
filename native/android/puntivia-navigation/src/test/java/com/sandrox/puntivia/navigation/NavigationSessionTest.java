package com.sandrox.puntivia.navigation;

import android.app.Activity;
import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.PuntiviaLocation;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28, instrumentedPackages = "com.baidu.location")
public final class NavigationSessionTest {
    private static LocationProblem rejected(Activity host, PuntiviaLocation runtime, NavigationSession.Mode mode) {
        return assertThrows(LocationProblem.class, () ->
                new NavigationSession(host, runtime, mode, event -> fail("A rejected session must not deliver events")));
    }

    @Test public void privacyPrecedesAnyMapOrNavigationSetup() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            PuntiviaLocation runtime = PuntiviaLocation.configure(host);
            for (NavigationSession.Mode mode : NavigationSession.Mode.values()) {
                LocationProblem problem = rejected(host, runtime, mode);
                assertEquals("consentRequired", problem.code);
                assertEquals("privacy", problem.stage);
            }
        }
    }

    @Test public void missingCredentialsDoNotReserveTheProcessEngine() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            PuntiviaLocation runtime = PuntiviaLocation.configure(host);
            runtime.setConsent(true);
            try {
                for (NavigationSession.Mode mode : NavigationSession.Mode.values()) {
                    LocationProblem problem = rejected(host, runtime, mode);
                    assertEquals("missingKey", problem.code);
                    assertEquals("configuration", problem.stage);
                }
            } finally { runtime.setConsent(false); }
            assertEquals("consentRequired", rejected(host, runtime, NavigationSession.Mode.WALKING).code);
        }
    }
}
