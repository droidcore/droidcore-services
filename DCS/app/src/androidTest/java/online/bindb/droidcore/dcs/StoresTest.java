package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Credentials on a real Android Keystore. */
@RunWith(AndroidJUnit4.class)
public class StoresTest {
    private static final String TOKEN = "t".repeat(43), DEVICE = "11111111-2222-3333-4444-555555555555";
    private final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before @After public void reset() {
        new AccountStore(c).clear();
        new CorefindStore(c).clear();
    }
    static JSONObject session(long seconds) throws Exception {
        return new JSONObject().put("token", TOKEN).put("expires_in", seconds)
            .put("account", new JSONObject().put("id", "a-1").put("username", "tester").put("display_name", "Test Person"));
    }
    @Test public void sessionIsEncryptedAndRestored() throws Exception {
        new AccountStore(c).save(session(1000));
        AccountStore again = new AccountStore(c);
        assertTrue(again.active());
        assertEquals(TOKEN, again.token());
        assertFalse(c.getSharedPreferences("dcs_account", Context.MODE_PRIVATE).getAll().toString().contains(TOKEN));
    }
    @Test public void expiredSessionIsNotUsed() throws Exception {
        AccountStore store = new AccountStore(c);
        store.save(session(1));
        Thread.sleep(1200);
        assertFalse(store.active());
        assertTrue("home explains why it is signed out", store.hasCredentials());
        assertThrows(IllegalStateException.class, store::token);
    }
    @Test public void malformedSessionsAreRejected() throws Exception {
        AccountStore store = new AccountStore(c);
        assertThrows(IllegalArgumentException.class, () -> store.save(session(1000).put("token", "short")));
        assertThrows(IllegalArgumentException.class, () -> store.save(session(9999999)));
        assertFalse(store.active());
    }
    @Test public void sessionForAnotherServerIsNotSent() throws Exception {
        new AccountStore(c).save(session(1000));
        c.getSharedPreferences("dcs_account", Context.MODE_PRIVATE).edit().putString("endpoint", "https://example.invalid").commit();
        assertFalse(new AccountStore(c).active());
        assertThrows(Exception.class, () -> new AccountStore(c).tokenForRevocation());
    }
    @Test public void corefindKeepsOnlyValidEnrollmentAndLostState() throws Exception {
        CorefindStore store = new CorefindStore(c);
        String token = "dc_device_" + "d".repeat(43);
        assertThrows(SecurityException.class, () -> store.save("a-1", new JSONObject().put("device_id", "../x").put("device_token", token)));
        store.save("a-1", new JSONObject().put("device_id", DEVICE).put("device_token", token));
        assertEquals(token, store.token());
        store.updateLost(new JSONObject().put("command_id", "bad").put("mode", "account"));
        assertNull(store.lost());
        store.updateLost(new JSONObject().put("command_id", DEVICE).put("mode", "account"));
        assertEquals("account", store.lost().getString("mode"));
        CorefindStore.localStop(c);
        assertFalse(store.active());
        assertNull(store.lost());
    }
}
