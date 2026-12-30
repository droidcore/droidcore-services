package online.bindb.droidcore.quikmenu;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import org.junit.Test;

public class InstallPlanTest {
    @Test public void describesEveryChoiceAndNeverInstalls() {
        for (InstallPlan.Services s : InstallPlan.Services.values()) for (boolean magisk : new boolean[]{false, true}) {
            String json = new InstallPlan(s, magisk).json();
            assertTrue(json.contains("\"services\": \"" + s.name().toLowerCase(Locale.ROOT) + "\""));
            assertTrue(json.contains("\"magisk\": " + magisk));
            assertTrue(json.contains("\"auto_install\": false"));
        }
    }
    @Test public void needsAChoice() { assertThrows(IllegalArgumentException.class, () -> new InstallPlan(null, false)); }
}
