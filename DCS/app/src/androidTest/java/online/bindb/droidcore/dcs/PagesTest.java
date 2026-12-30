package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Every screen opens, survives recreation and keeps DESIGN.md's basic rules. No server needed. */
@RunWith(AndroidJUnit4.class)
public class PagesTest {
    private static final List<Class<? extends Activity>> SIGNED_OUT = List.of(MainActivity.class, AccountActivity.class, StoreActivity.class, CorefindActivity.class,
        PrivacyActivity.class, ServicesActivity.class, UpdateActivity.class, LicensesActivity.class, SelfDestructActivity.class, SetupActivity.class, LostModeActivity.class,
        ProfileActivity.class, SessionsActivity.class, AppsActivity.class, DeveloperActivity.class);
    private static final List<Class<? extends Activity>> SIGNED_IN = List.of(MainActivity.class, AccountActivity.class, AccountInfoActivity.class, DeleteAccountActivity.class,
        CorefindEnrollActivity.class, PrivacyActivity.class, SelfDestructActivity.class);
    private final Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before public void reset() {
        new AccountStore(c).clear();
        new CorefindStore(c).clear();
        c.getSharedPreferences("dcs_setup", Context.MODE_PRIVATE).edit().clear().putBoolean("offered", true).commit();
    }
    @After public void leaveSignedOut() { reset(); }

    private static void walk(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        out.add(v);
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) walk(((ViewGroup) v).getChildAt(n), out);
    }
    private static List<View> views(Activity a) {
        List<View> all = new ArrayList<>();
        walk(a.findViewById(android.R.id.content), all);
        return all;
    }
    private static String words(View v) {
        List<View> all = new ArrayList<>();
        walk(v, all);
        StringBuilder text = new StringBuilder();
        for (View x : all) {
            if (x.getContentDescription() != null) text.append(x.getContentDescription());
            if (x instanceof TextView) text.append(((TextView) x).getText());
        }
        return text.toString();
    }
    private static void check(Activity a) {
        int minimum = Math.round(48 * a.getResources().getDisplayMetrics().density) - 1;
        String where = a.getClass().getSimpleName() + ": ";
        for (View v : views(a)) {
            if (v.isClickable()) {
                assertTrue(where + "small target " + words(v), v.getHeight() >= minimum && v.getWidth() >= minimum);
                if (!(v instanceof EditText)) assertTrue(where + "control without a name", words(v).length() > 0);
            }
            if (v instanceof TextView && !(v instanceof EditText) && ((TextView) v).getLayout() != null && ((TextView) v).getMaxLines() > 1) {
                TextView t = (TextView) v;
                assertTrue(where + "clipped: " + t.getText(), t.getLayout().getHeight() <= t.getHeight() - t.getPaddingTop() - t.getPaddingBottom() + 1);
            }
        }
    }
    private static void open(Class<? extends Activity> page) {
        try (ActivityScenario<? extends Activity> s = ActivityScenario.launch(page)) {
            s.onActivity(PagesTest::check);
            s.recreate();
            s.onActivity(PagesTest::check);
        }
    }
    @Test public void signedOutScreens() { for (Class<? extends Activity> p : SIGNED_OUT) open(p); }
    @Test public void signedInScreens() throws Exception {
        new AccountStore(c).save(StoresTest.session(1000));
        for (Class<? extends Activity> p : SIGNED_IN) if (p != CorefindEnrollActivity.class || CorefindStore.supported()) open(p);
    }
    @Test public void typedTextSurvivesRecreationButIsNeverSaved() {
        try (ActivityScenario<AccountActivity> s = ActivityScenario.launch(AccountActivity.class)) {
            s.onActivity(a -> {
                ((EditText) a.findViewById(R.id.username)).setText("someone");
                ((EditText) a.findViewById(R.id.password)).setText("a typed password");
                assertTrue("not in saved state", !a.findViewById(R.id.password).isSaveEnabled());
            });
            s.recreate();
            s.onActivity(a -> {
                assertEquals("someone", ((EditText) a.findViewById(R.id.username)).getText().toString());
                assertEquals("a typed password", ((EditText) a.findViewById(R.id.password)).getText().toString());
            });
        }
    }
    @Test public void setupKeepsItsStep() {
        try (ActivityScenario<SetupActivity> s = ActivityScenario.launch(SetupActivity.class)) {
            s.onActivity(a -> press(a, R.string.setup_start));
            s.recreate();
            s.onActivity(a -> {
                assertEquals(c.getString(R.string.setup_about), a.getTitle().toString());
                a.onBackPressed();
                assertEquals(c.getString(R.string.setup_welcome), a.getTitle().toString());
            });
        }
        assertTrue("leaving setup never marks it as done", !SetupActivity.done(c));
    }
    @Test public void setupIsOfferedOnce() {
        c.getSharedPreferences("dcs_setup", Context.MODE_PRIVATE).edit().clear().commit();
        assertTrue(SetupActivity.shouldOffer(c));
        assertTrue(!SetupActivity.shouldOffer(c));
    }
    private static void press(Activity a, int label) {
        for (View v : views(a)) if (v.isClickable() && words(v).equals(a.getString(label))) { v.performClick(); return; }
        assertNotNull("missing " + a.getString(label), null);
    }
}
