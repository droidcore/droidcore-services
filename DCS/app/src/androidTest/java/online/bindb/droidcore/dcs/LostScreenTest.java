package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.droidcore.corefind.lockedscreen.LostScreen;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Needs an emulator with a swipe or secure lock screen. */
@RunWith(AndroidJUnit4.class)
public class LostScreenTest {
    private static final String ID = "00000000-0000-4000-8000-000000000001", MESSAGE = "Please call 555 0100";
    private final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final UiDevice phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());

    @Before public void allowed() throws Exception {
        if (android.os.Build.VERSION.SDK_INT >= 33) phone.executeShellCommand("pm grant " + c.getPackageName() + " android.permission.POST_NOTIFICATIONS");
        LostScreen.clear(c);
    }
    @After public void end() throws Exception {
        LostScreen.clear(c);
        phone.wakeUp();
        phone.executeShellCommand("wm dismiss-keyguard");
    }
    private boolean shown(long wait) { return phone.wait(Until.hasObject(By.text(MESSAGE)), wait); }

    @Test public void messageCoversTheLockScreenAndEndsAtOnce() throws Exception {
        phone.sleep();
        Thread.sleep(1500);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> LostScreen.show(c, ID, MESSAGE));
        assertTrue("message", shown(8000));
        assertTrue("display stayed off", phone.isScreenOn());
        assertTrue("page", phone.hasObject(By.text(c.getString(com.droidcore.corefind.lockedscreen.R.string.lost_screen_owner))));
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> LostScreen.clear(c));
        assertTrue("still shown", phone.wait(Until.gone(By.text(MESSAGE)), 5000));
    }
    @Test public void backLeadsToTheNormalLockScreen() throws Exception {
        phone.sleep();
        Thread.sleep(1500);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> LostScreen.show(c, ID, MESSAGE));
        String owner = c.getString(com.droidcore.corefind.lockedscreen.R.string.lost_screen_owner);
        assertNotNull(phone.wait(Until.findObject(By.text(owner)), 8000));
        phone.pressBack();
        assertTrue(phone.wait(Until.gone(By.text(owner)), 5000));
    }
    @Test public void clearingCorefindClearsTheMessage() throws Exception {
        LostScreen.show(c, ID, MESSAGE);
        assertTrue(LostScreen.active(c));
        new CorefindStore(c).updateLost((JSONObject) null);
        assertFalse(LostScreen.active(c));
        LostScreen.show(c, ID, MESSAGE);
        new CorefindStore(c).clear();
        assertFalse(LostScreen.active(c));
    }
}
