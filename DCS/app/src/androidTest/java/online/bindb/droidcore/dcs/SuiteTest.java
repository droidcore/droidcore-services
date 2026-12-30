package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Which files are chosen, who may be asked, and the hidden developer settings. */
@RunWith(AndroidJUnit4.class)
public class SuiteTest {
    private final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before @After public void reset() {
        DeveloperActivity.enable(c, false);
        new AccountStore(c).clear();
        c.getSharedPreferences("dcs_setup", Context.MODE_PRIVATE).edit().putBoolean("offered", true).commit();
    }
    private static JSONObject release(String tag, boolean draft, String... files) throws Exception {
        JSONArray assets = new JSONArray();
        for (String f : files) assets.put(new JSONObject().put("name", f));
        return new JSONObject().put("tag_name", tag).put("draft", draft).put("assets", assets);
    }
    @Test public void picksTheNewestFileForThisProcessor() throws Exception {
        JSONArray all = new JSONArray()
            .put(release("v0.9.0", false, "DroidCoreMessages-v0.9.0-arm64-v8a.apk", "DroidCoreMessages-v0.9.0-armeabi-v7a.apk"))
            .put(release("v0.10.0", false, "DroidCoreMessages-v0.10.0-arm64-v8a.apk"))
            .put(release("v3.0.0", true, "DroidCoreMessages-v3.0.0-arm64-v8a.apk"))
            .put(release("nightly", false, "DroidCoreMessages-nightly-arm64-v8a.apk"))
            .put(release("v2.0.0", false, "DroidCoreMessages-v1.0.0-arm64-v8a.apk"));
        assertTrue(Suite.newest(all, new String[]{"arm64-v8a", "armeabi-v7a"}, "messagecore", "DroidCoreMessages").endsWith("/v0.10.0/DroidCoreMessages-v0.10.0-arm64-v8a.apk"));
        assertTrue(Suite.newest(all, new String[]{"armeabi-v7a"}, "messagecore", "DroidCoreMessages").endsWith("/v0.9.0/DroidCoreMessages-v0.9.0-armeabi-v7a.apk"));
        assertNull(Suite.newest(all, new String[]{"riscv64"}, "messagecore", "DroidCoreMessages"));
    }
    @Test public void onlyKnownHosts() throws Exception {
        assertTrue(Suite.trustedHost(new URL("https://f-droid.org/F-Droid.apk")));
        assertTrue(Suite.trustedHost(new URL("https://github.com/a")));
        for (String bad : new String[]{"http://f-droid.org/a", "https://f-droid.org.example.com/a", "https://x@f-droid.org/a", "https://f-droid.org:8443/a", "https://example.com/a"}) assertFalse(bad, Suite.trustedHost(new URL(bad)));
    }
    @Test public void theKeyTravelsInsideTheLink() {
        Intent i = Suite.repository("https://bindb.online/droidcore-account/repo", "AB", "dc_repo_x");
        assertEquals("fdroidrepos://droidcore:dc_repo_x@bindb.online/droidcore-account/repo?fingerprint=AB", i.getDataString());
        assertEquals("fdroidrepos://bindb.online/a?fingerprint=AB", Suite.repository("https://bindb.online/a", "AB", null).getDataString());
    }
    @Test public void chatSignInNeedsAnAccount() {
        Bundle ask = new Bundle();
        Bundle reply = c.getContentResolver().call(android.net.Uri.parse("content://" + CoreProvider.AUTHORITY), "chat_enroll", null, ask);
        assertEquals(401, reply.getInt("status"));
        assertNull(reply.getString("token"));
        assertThrows(IllegalArgumentException.class, () -> c.getContentResolver().call(android.net.Uri.parse("content://" + CoreProvider.AUTHORITY), "token", null, ask));
    }
    @Test public void holdingAboutForFiveSecondsShowsDeveloperSettings() {
        UiDevice d = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        String about = c.getString(R.string.services_about_title), developer = c.getString(R.string.developer_title);
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            UiObject2 row = find(d, about);
            press(row, 2000);
            assertFalse("Two seconds are not enough", DeveloperActivity.enabled(c));
            d.wait(Until.hasObject(By.text(c.getString(R.string.services_version))), 5000);
            d.pressBack();
            press(find(d, about), 5600);
            assertTrue(DeveloperActivity.enabled(c));
            find(d, developer);
            assertNull("Holding doesn't also open the page", d.findObject(By.text(c.getString(R.string.services_channel))));
        }
    }
    private static void press(UiObject2 row, long time) {
        android.graphics.Point p = row.getVisibleCenter();
        long down = SystemClock.uptimeMillis();
        touch(down, down, android.view.MotionEvent.ACTION_DOWN, p);
        SystemClock.sleep(time);
        touch(down, SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, p);
        SystemClock.sleep(600);
    }
    private static void touch(long down, long now, int action, android.graphics.Point p) {
        android.view.MotionEvent e = android.view.MotionEvent.obtain(down, now, action, p.x, p.y, 0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }
    private static UiObject2 find(UiDevice d, String text) {
        for (int n = 0; n < 6; n++) {
            UiObject2 o = d.wait(Until.findObject(By.text(text)), 1200);
            if (o != null) return o;
            d.swipe(d.getDisplayWidth() / 2, d.getDisplayHeight() * 2 / 3, d.getDisplayWidth() / 2, d.getDisplayHeight() / 3, 20);
        }
        throw new AssertionError("Not on screen: " + text);
    }
}
