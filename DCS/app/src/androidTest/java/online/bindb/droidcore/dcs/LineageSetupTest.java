package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.UiDevice;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The Setup Wizard step appears only on a phone that is being set up, and always lets the wizard go on. */
@RunWith(AndroidJUnit4.class)
public class LineageSetupTest {
    private final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private void provisioned(boolean done) throws Exception {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand("settings put global device_provisioned " + (done ? 1 : 0));
        assertEquals(!done, LineageSetup.running(c));
        LineageSetup.prepare(c);
    }
    private boolean offered() { return !c.getPackageManager().queryIntentActivities(new Intent(LineageSetup.ACTION), 0).isEmpty(); }
    private Intent step() { return new Intent(LineageSetup.ACTION).setPackage(c.getPackageName()); }
    private static View find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText()) && v.isClickable()) return v;
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) {
            View found = find(((ViewGroup) v).getChildAt(n), text);
            if (found != null) return found;
        }
        return null;
    }
    private void press(ActivityScenario<Activity> s, int label) {
        s.onActivity(a -> assertTrue(c.getString(label), find(a.getWindow().getDecorView(), c.getString(label)).performClick()));
    }

    @Before public void signedOut() { new AccountStore(c).clear(); }
    @After public void finish() throws Exception {
        provisioned(true);
        c.getSharedPreferences("dcs_setup", Context.MODE_PRIVATE).edit().clear().putBoolean("offered", true).commit();
    }

    @Test public void stepExistsOnlyDuringSetup() throws Exception {
        provisioned(true);
        assertFalse(offered());
        provisioned(false);
        assertTrue(offered());
        provisioned(true);
        assertFalse(offered());
    }
    @Test public void everythingCanBeSkipped() throws Exception {
        provisioned(false);
        // Not closed: the page ends itself, and closing it again only waits for a timeout.
        ActivityScenario<Activity> s = ActivityScenario.launchActivityForResult(step());
        press(s, R.string.setup_skip_all);
        assertEquals(Activity.RESULT_OK, s.getResult().getResultCode());
    }
    @Test public void walkThroughWithoutAccount() throws Exception {
        provisioned(false);
        // Not closed: the page ends itself, and closing it again only waits for a timeout.
        ActivityScenario<Activity> s = ActivityScenario.launchActivityForResult(step());
        press(s, R.string.setup_start);
        press(s, R.string.next);
        press(s, R.string.setup_skip);
        press(s, R.string.next);
        press(s, R.string.setup_continue);
        assertEquals(Activity.RESULT_OK, s.getResult().getResultCode());
    }
    @Test public void backReturnsToThePreviousWizardPage() throws Exception {
        provisioned(false);
        // Not closed: the page ends itself, and closing it again only waits for a timeout.
        ActivityScenario<Activity> s = ActivityScenario.launchActivityForResult(step());
        s.onActivity(Activity::onBackPressed);
        assertEquals(Activity.RESULT_CANCELED, s.getResult().getResultCode());
    }
}
