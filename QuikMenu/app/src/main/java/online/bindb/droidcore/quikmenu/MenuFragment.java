package online.bindb.droidcore.quikmenu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.preference.PreferenceFragment;
import android.provider.Settings;
import android.view.View;
import android.widget.ListView;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Shortcuts and an optional install plan, as ordinary Android preferences. */
@SuppressWarnings("deprecation") // The platform preferences avoid bundling AndroidX for one screen.
public final class MenuFragment extends PreferenceFragment {
    private static final String DCS = "online.bindb.droidcore.dcs";
    private static final int EXPORT = 42;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getPreferenceManager().setSharedPreferencesName("quik_preferences");
        addPreferencesFromResource(R.xml.menu);
        on("core", () -> open(new Intent().setClassName(DCS, DCS + ".MainActivity")));
        on("developer", () -> open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
        on("device", () -> open(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)));
        on("recovery", () -> restartGuide(getString(R.string.recovery), "adb reboot recovery"));
        on("bootloader", () -> restartGuide(getString(R.string.fastboot), "adb reboot bootloader"));
        on("export", this::export);
    }
    @Override public void onViewCreated(View view, Bundle state) {
        super.onViewCreated(view, state);
        ListView list = view.findViewById(android.R.id.list);
        list.setDivider(null);
        list.setClipToPadding(false);
        // Android 15 and later draw the page under the title and navigation bars. Earlier versions report zero here.
        int left = list.getPaddingLeft(), top = list.getPaddingTop(), right = list.getPaddingRight(), bottom = list.getPaddingBottom();
        list.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(left + i.getSystemWindowInsetLeft(), top + i.getSystemWindowInsetTop(), right + i.getSystemWindowInsetRight(), bottom + i.getSystemWindowInsetBottom());
            if (list.getFirstVisiblePosition() == 0) list.setSelection(0);
            return i;
        });
        list.requestApplyInsets();
    }
    @Override public void onResume() {
        super.onResume();
        findPreference("core").setSummary(core());
    }
    private void on(String key, Runnable action) {
        findPreference(key).setOnPreferenceClickListener(p -> {
            action.run();
            return true;
        });
    }

    /** DroidCore Services answers only apps signed with the same key. */
    private String core() {
        try (Cursor c = query("status")) {
            if (c == null || !c.moveToFirst()) return getString(R.string.core_missing);
            if (c.getInt(c.getColumnIndexOrThrow("api_version")) != 1) return getString(R.string.core_version);
            String version = c.getString(c.getColumnIndexOrThrow("service_version"));
            try (Cursor p = query("profile")) {
                return p != null && p.moveToFirst() ? getString(R.string.core_named, version, p.getString(p.getColumnIndexOrThrow("display_name"))) : getString(R.string.core_connected, version);
            }
        } catch (SecurityException e) {
            return getString(R.string.core_signer);
        } catch (RuntimeException e) {
            return getString(R.string.core_missing);
        }
    }
    private Cursor query(String table) { return getActivity().getContentResolver().query(Uri.parse("content://" + DCS + ".core/" + table), null, null, null, null); }

    private void open(Intent intent) {
        try { startActivity(intent); }
        catch (RuntimeException e) { toast(R.string.unavailable); }
    }
    private void restartGuide(String target, String command) {
        AlertDialog dialog = new AlertDialog.Builder(getActivity()).setTitle(target).setMessage(getString(R.string.restart_message, target, command))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.copy, (d, w) -> {
                getActivity().getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(target, command));
                toast(R.string.copied);
            }).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setAllCaps(false);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setAllCaps(false);
    }
    private void export() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "droidcore-install-plan.json"), EXPORT);
        } catch (RuntimeException e) {
            toast(R.string.unavailable);
        }
    }
    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT || result != Activity.RESULT_OK || data == null || data.getData() == null) return;
        SharedPreferences saved = getPreferenceManager().getSharedPreferences();
        String plan = new InstallPlan(InstallPlan.Services.valueOf(saved.getString("services", "NONE")), saved.getBoolean("magisk", false)).json();
        try (OutputStream out = getActivity().getContentResolver().openOutputStream(data.getData(), "wt")) {
            out.write(plan.getBytes(StandardCharsets.UTF_8));
            toast(R.string.plan_saved);
        } catch (Exception e) {
            toast(R.string.plan_failed);
        }
    }
    private void toast(int text) { Toast.makeText(getActivity(), text, Toast.LENGTH_LONG).show(); }
}
