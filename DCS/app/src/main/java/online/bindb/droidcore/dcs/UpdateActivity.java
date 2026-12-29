package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

/** Explicit user confirmation before handing the verified APK to Android's installer. */
public final class UpdateActivity extends SettingsPage {
    private boolean busy; private String status="Check for a newer verified public release."; private UpdateClient.Candidate candidate;
    @Override public void onCreate(Bundle b){super.onCreate(b);render();}
    private void render(){page("DroidCore updates");description("Installed: "+BuildConfig.VERSION_NAME+"\nUpdates come from signed public GitHub releases. Android will always ask before installing.");
        if(Build.VERSION.SDK_INT<30||!UpdateClient.releaseSigned(this)){description("This build uses a different signing channel. Public updates cannot replace a private or debug build.");return;}
        section("Update status");description(status);
        if(!busy){button("Check for updates",true,this::check);if(candidate!=null)button("Download and install "+candidate.version,true,this::confirm);}
        section("Automatic checks");boolean enabled=UpdateJob.enabled(this);row("refresh",enabled?"Automatic checks: on":"Automatic checks: off","Daily notification when a verified update is available",()->{if(!enabled&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},441);return;}UpdateJob.set(this,!enabled);render();});
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==441&&g.length>0&&g[0]==android.content.pm.PackageManager.PERMISSION_GRANTED){UpdateJob.set(this,true);render();}}
    private void check(){if(busy)return;busy=true;candidate=null;status="Checking release signatures…";render();new Thread(()->{try{UpdateClient.Candidate found=UpdateClient.check(this);runOnUiThread(()->{if(isDestroyed())return;candidate=found;busy=false;status=found==null?"No newer verified public update found.":"Verified update available: "+found.version;render();});}catch(Exception e){failure(e);}}).start();}
    private void failure(Exception e){runOnUiThread(()->{if(isDestroyed())return;busy=false;status="Update unavailable: "+(e.getMessage()==null?"verification failed":e.getMessage());render();});}
    private void confirm(){final UpdateClient.Candidate selected=candidate;if(selected==null||busy)return;
        new AlertDialog.Builder(this).setTitle("Install DroidCore "+selected.version+"?").setMessage("The update is signed and replaces only the DroidCore Services app. Account data and Android system files are not changed by the updater. Android will ask for installation confirmation.").setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->download(selected)).show();}
    private void download(UpdateClient.Candidate selected){if(busy)return;if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
        new AlertDialog.Builder(this).setTitle("Android installation permission").setMessage("Allow installation from DroidCore in Android Settings, then return and tap Download again. You can turn this permission off afterwards.").setNegativeButton("Cancel",null).setPositiveButton("Open Settings",(d,w)->{try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}catch(RuntimeException e){status="Android could not open installation permissions.";render();}}).show();return;}
        busy=true;status="Downloading and verifying…";render();new Thread(()->{try{UpdateClient.download(this,selected);runOnUiThread(()->{if(isDestroyed())return;busy=false;status="Verified. Confirm the update in Android's installer.";render();try{Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFileProvider.URI,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);}catch(RuntimeException e){status="Android could not open the package installer.";render();}});}catch(Exception e){failure(e);}}).start();}
}
