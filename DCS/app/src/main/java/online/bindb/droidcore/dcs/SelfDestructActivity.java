package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import org.json.JSONObject;
import java.io.File;

/** Owner-initiated decommissioning. Never accepts a remote command or wipes device data. */
public final class SelfDestructActivity extends SettingsPage {
    private static final String PHRASE="REMOVE DROIDCORE";
    private boolean busy,ready;
    private String status="Revocation has not been requested.";
    @Override public void onCreate(Bundle b){super.onCreate(b);render();}
    private boolean system(){return (getApplicationInfo().flags&ApplicationInfo.FLAG_SYSTEM)!=0;}
    private void render(){page("Selfdestruct");description("Permanently revoke this phone's DroidCore enrollment and session, erase local DroidCore credentials and profile, stop Corefind, and remove DroidCore. Your online account, other devices, Android PIN, apps and personal files remain unchanged.");
        section("Removal status");description(status);
        if(!busy&&!ready)button("Revoke and remove DroidCore",true,this::confirm);
        if(ready){section("Finish removal");
            if(system()){
                description("DroidCore is a system app. Use its original installation method: remove the module in Magisk if installed systemlessly, or install the matching signed generic removal ZIP from recovery for a supported direct ext4 installation. For a ROM-integrated build, use the maintainer's removal process. If you installed an APK update, uninstall updates in Android App Info before using the recovery removal ZIP. Android App Info can also disable the package. No app can safely delete a protected system APK itself.");
                button("View removal package and guide",true,()->open(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/droidcore/droidcore-services/releases/tag/v0.1.1"))));
                button("Open Android App Info",false,()->appInfo(getPackageName()));
            }else button("Open Android uninstall screen",true,()->appInfo(getPackageName()));
            button("QuikMenu app info",false,()->appInfo("online.bindb.droidcore.quikmenu"));
        }
        if(CorefindStore.admin(this)&&!busy)button("Android Device Administrator settings",false,()->open(new Intent(Settings.ACTION_SECURITY_SETTINGS)));
    }
    private void open(Intent intent){try{startActivity(intent);}catch(RuntimeException e){status="Android could not open this screen. Use Settings manually.";render();}}
    private void appInfo(String pkg){open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)));}
    private void confirm(){if(busy)return;EditText input=new EditText(this);input.setSingleLine(true);input.setSaveEnabled(false);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);input.setHint(PHRASE);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Revoke and remove DroidCore?").setMessage("This ends Corefind protection and signs this phone out. An internet connection is required to confirm server revocation. Type REMOVE DROIDCORE to continue.").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(!PHRASE.equals(input.getText().toString())){input.setError("Type the confirmation phrase exactly");return;}input.setText("");dialog.dismiss();confirmOwner("Confirm before revoking and removing DroidCore from this phone.",this::revoke);}));dialog.show();
    }
    private static void revokeToken(String path,String token)throws Exception {
        try{JSONObject response=AccountApi.request(AccountApi.BASE_URL,path,new JSONObject(),token);if(!response.optBoolean("ok"))throw new SecurityException("Server did not confirm revocation");}
        catch(AccountApi.ApiError e){if(e.status!=401)throw e;/* Invalid or expired credentials are already unusable. */}
    }
    private void revoke(){if(busy)return;busy=true;status="Confirming revocation with DroidCore…";render();new Thread(()->{
        // Each successful stage is cleared only after server confirmation, so a failed network request can be retried.
        try{
            CorefindStore device=new CorefindStore(this);AccountStore account=new AccountStore(this);
            if(device.hasCredentials())revokeToken("/v1/corefind/unenroll",device.token());
            CorefindStore.localStop(this);device.eraseRevokedCredentials();
            if(account.hasCredentials())revokeToken("/v1/logout",account.tokenForRevocation());
            account.eraseRevokedCredentials();new CoreProfile(this).clear();UpdateJob.set(this,false);
            revokeUriPermission(UpdateFileProvider.URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            new File(new File(getCacheDir(),"verified-update"),UpdateClient.APK).delete();CoreProvider.changed(this);
            runOnUiThread(()->{if(isDestroyed())return;busy=false;ready=true;status="This phone is revoked, signed out and its local DroidCore credentials are removed. Finish uninstalling through Android or the matching recovery package.";render();});
        }catch(Exception e){runOnUiThread(()->{if(isDestroyed())return;busy=false;status="Could not verify or complete every removal step. Connect to the internet and retry. Any earlier confirmed revocation remains in effect; no unrelated data was removed.";render();});}
    }).start();}
}
