package online.bindb.droidcore.dcs;

import android.content.Intent;
import android.os.Bundle;

/** DroidCore Settings, opened from its tile in Android Settings. */
public final class MainActivity extends SettingsPage {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Offer setup once. Afterwards it is only a row on this page.
        if (state == null && SetupActivity.shouldOffer(this)) open(SetupActivity.class);
    }
    private void developer() {
        if (DeveloperActivity.enabled(this)) return;
        DeveloperActivity.enable(this, true);
        toast(R.string.developer_on);
        render();
    }
    @Override protected void build() {
        AccountStore account = new AccountStore(this);
        CorefindStore device = new CorefindStore(this);
        if (!account.active()) {
            paragraph(account.hasCredentials() ? R.string.home_expired : R.string.home_signed_out);
            primary(R.string.sign_in, () -> open(AccountActivity.class));
        }
        category(R.string.home_services);
        row(R.drawable.ic_account, getString(R.string.account_title), account.active() ? account.name() + "\n@" + account.username() : getString(R.string.not_signed_in), () -> open(AccountActivity.class));
        row(R.drawable.ic_store, getString(R.string.store_title), getString(R.string.home_store), () -> open(StoreActivity.class));
        row(R.drawable.ic_device, getString(R.string.corefind_title), getString(device.lost() != null ? R.string.corefind_lost_on : !device.active() ? R.string.off : CorefindStore.notifications(this) ? R.string.on : R.string.corefind_paused), () -> open(CorefindActivity.class));
        category(R.string.home_system);
        row(R.drawable.ic_privacy, getString(R.string.privacy_title), getString(R.string.home_privacy), () -> open(PrivacyActivity.class));
        row(R.drawable.ic_settings_droidcore, getString(R.string.services_about_title), getString(R.string.version, BuildConfig.VERSION_NAME), () -> open(ServicesActivity.class)).setOnTouchListener(new Hold(5000, this::developer));
        if (DeveloperActivity.enabled(this)) row(R.drawable.ic_settings_droidcore, getString(R.string.developer_title), getString(R.string.developer_summary), () -> open(DeveloperActivity.class));
        if (!SetupActivity.done(this)) row(R.drawable.ic_info, getString(R.string.setup_title), getString(R.string.home_setup), () -> startActivity(new Intent(this, SetupActivity.class)));
    }
}
