package online.bindb.droidcore.dcs;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Optional first-run setup, independent of the ROM's SetupWizard.
 * A real account login creates the ordinary encrypted local session.
 * A skip is always available and no private Store ticket is issued silently.
 */
public final class SetupActivity extends SettingsPage {
    static final String BASE_REPO="https://bindb.online/droidcore-account/repo/base/repo";
    static final String BASE_FINGERPRINT="18BB0D66124EDFD3A4A0A3482A87063808090A1C4E47BE121F8BCCECB3DCE408";
    private static final String PREF="dcs_setup";
    private static final int ACCOUNT=501;
    static boolean done(Context context){return context.getSharedPreferences(PREF,MODE_PRIVATE).getBoolean("completed",false);}
    @Override public void onCreate(Bundle b){super.onCreate(b);render();}
    @Override public void onResume(){super.onResume();render();}
    private void render(){
        page("Welcome to DroidCore");
        description("Set up your DroidCore account and get the public base repository. This setup is optional and can be reopened in DroidCore Settings.");
        AccountStore account=new AccountStore(this);
        section("DroidCore Account");
        if(account.active()){
            row("account","Signed in",account.name()+" · @"+account.username(),null);
            description("Your account session is saved securely. You do not need to sign in again inside DroidCore.");
        }else{
            description("Sign in or create an account. Your password is never stored on your phone.");
            button("Sign in or create account",true,()->startActivityForResult(new Intent(this,AccountActivity.class).putExtra("setup",true),ACCOUNT));
        }
        section("Public base mirror");
        row("store","DroidCore Base","Only DroidCore Services · no account required",()->copy("DroidCore Base",BASE_REPO));
        row("privacy","Verify repository fingerprint",BASE_FINGERPRINT,()->copy("DroidCore Base signing fingerprint",BASE_FINGERPRINT));
        description("Add the copied URL to F-Droid. Verify the repository fingerprint before accepting it. No repository is silently added and no private Store access is activated.");
        button(account.active()?"Finish setup":"Skip for now",account.active(),this::complete);
    }
    private void copy(String label,String value){
        ClipboardManager cb=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        if(cb!=null)cb.setPrimaryClip(ClipData.newPlainText(label,value));
        Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();
    }
    private void complete(){getSharedPreferences(PREF,MODE_PRIVATE).edit().putBoolean("completed",true).apply();finish();}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==ACCOUNT&&resultCode==RESULT_OK&&new AccountStore(this).active())render();
    }
}
