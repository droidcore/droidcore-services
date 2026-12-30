package online.bindb.droidcore.dcs;

/** Licences for DroidCore and the code and artwork inside it. */
public final class LicensesActivity extends SettingsPage {
    @Override protected void build() {
        row(0, getString(R.string.services_title), getString(R.string.license_droidcore), () -> browse(ServicesActivity.PROJECT + "/blob/main/LICENSE"));
        row(0, "ZXing core 3.5.3", getString(R.string.license_zxing), () -> browse("https://github.com/zxing/zxing/blob/zxing-3.5.3/LICENSE"));
        row(R.string.license_robot, getString(R.string.license_robot_text), () -> browse("https://creativecommons.org/licenses/by/3.0/"));
    }
}
