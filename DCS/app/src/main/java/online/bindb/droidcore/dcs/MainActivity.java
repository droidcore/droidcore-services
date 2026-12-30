package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;

/** Settings dashboard entry, discovered only when installed as a system package. */
public final class MainActivity extends SettingsPage {
    @Override public void onCreate(Bundle b) {super.onCreate(b);if(b==null&&!SetupActivity.done(this)&&!new AccountStore(this).active()){startActivity(new Intent(this,SetupActivity.class));}}
    @Override public void onResume(){super.onResume();render();}
    private void render(){
        page("DroidCore Settings");description("Manage your DroidCore experience.");
        AccountStore account=new AccountStore(this);CoreProfile profile=new CoreProfile(this);
        section("Getting started");row("about","DroidCore setup","Account and public base mirror",()->startActivity(new Intent(this,SetupActivity.class)));
        section("Your account");row("account","DroidCore Account",account.active()?account.name()+" · @"+account.username():"Sign in to DroidCore",()->startActivity(new Intent(this,AccountActivity.class)));
        row("store","Store",account.active()?"Activate and manage repository access":"Sign in to activate",()->startActivity(new Intent(this,StoreActivity.class)));
        row("device","Corefind",new CorefindStore(this).active()?"Manage enrolled device and protection":"Find, ring and lock this device",()->startActivity(new Intent(this,CorefindActivity.class)));
        section("On this device");row("device","Local profile",profile.exists()?profile.name():"Optional offline profile",()->profileDialog(profile));
        row("privacy","Privacy","Account and device data",()->new AlertDialog.Builder(this).setTitle("Privacy").setMessage("Your account is hosted by DroidCore. Your password is never saved on this device. Session tokens are protected by Android Keystore. Local profiles remain on your device. This service does not collect analytics.").setPositiveButton("Done",null).show());
        section("Device removal");row("logout","Selfdestruct","Revoke this phone and remove DroidCore only",()->startActivity(new Intent(this,SelfDestructActivity.class)));
        section("About");row("refresh","DroidCore updates","Check verified public releases",()->startActivity(new Intent(this,UpdateActivity.class)));row("about","DroidCore Services", "Version "+BuildConfig.VERSION_NAME,()->new AlertDialog.Builder(this).setTitle("DroidCore Services").setMessage("Version "+BuildConfig.VERSION_NAME+"\nCore API v1\nAccount services for DroidCore. Installed separately from Google Play services.").setPositiveButton("Done",null).show());
    }
    private void profileDialog(CoreProfile profile){EditText input=new EditText(this);input.setSingleLine(true);input.setText(profile.name());input.setHint("Display name");AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Local profile").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",null);if(profile.exists())builder.setNeutralButton("Remove",(d,w)->new AlertDialog.Builder(this).setTitle("Remove local profile?").setMessage("This does not delete your DroidCore account.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(x,y)->{profile.clear();CoreProvider.changed(this);render();}).show());AlertDialog dialog=builder.create();dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{profile.save(input.getText().toString());CoreProvider.changed(this);dialog.dismiss();render();}catch(RuntimeException e){input.setError(e.getMessage());}}));dialog.show();}
}
