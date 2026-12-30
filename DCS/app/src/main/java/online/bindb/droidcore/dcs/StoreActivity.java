package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Account-bound repository activation. Store tickets are shown once and never stored or logged by DCS. */
public final class StoreActivity extends SettingsPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AccountStore account;private JSONObject status,terms;private String freshTicket,problem;private boolean busy;
    @Override public void onCreate(Bundle b){super.onCreate(b);account=new AccountStore(this);render();if(account.active())refresh();}
    @Override public void onResume(){super.onResume();if(account!=null){if(!account.active()){freshTicket=null;status=null;terms=null;render();}else refresh();}}
    @Override protected void onDestroy(){super.onDestroy();freshTicket=null;worker.shutdownNow();}
    private JSONObject request(String path,JSONObject body)throws Exception{return AccountApi.request(AccountApi.BASE_URL,path,body,account.token());}
    private void updateStatus(JSONObject next){status=next;if(!next.optBoolean("active_current_session",next.optBoolean("active")))freshTicket=null;}
    private void refresh(){run(()->{updateStatus(request("/v1/store/status",null));terms=request("/v1/store/terms",null);});}
    private void render(){page("DroidCore Store");description("DroidCore Base is public. Activate your private Store separately if needed.");
        section("Public base mirror");row("store","DroidCore Base","DroidCore Services only · no login",()->copy("Public DroidCore mirror",SetupActivity.BASE_REPO,false));row("privacy","Repository fingerprint",SetupActivity.BASE_FINGERPRINT,()->copy("DroidCore Base fingerprint",SetupActivity.BASE_FINGERPRINT,false));
        section("Private Store");
        if(!account.active()){section("Your account");row("account","Sign in to DroidCore","An active account is required.",()->startActivity(new Intent(this,AccountActivity.class)));return;}
        if(problem!=null)add(body,text(problem,14,R.color.dc_error),16);
        if(busy){description("Connecting…");return;}
        if(status==null||terms==null){button("Refresh",true,this::refresh);return;}
        section("Repository access");
        if(!status.optBoolean("available")){row("store","Catalog unavailable","No catalog is assigned to this account yet.",null);button("Refresh",false,this::refresh);return;}
        boolean active=status.optBoolean("active");row("store",active?"Activated":"Not activated",active?"A Store ticket is active on your account":"Accept the Store terms to generate a ticket.",null);
        if(freshTicket!=null){section("Your Store ticket");row("device","Repository URL",status.optString("repo_url"),()->copy("DroidCore repository URL",status.optString("repo_url"),false));row("account","Username","droidcore",()->copy("DroidCore repository username","droidcore",false));button("Copy F-Droid repo URL",true,()->copy("Private F-Droid repository URL", "https://droidcore:"+freshTicket+"@bindb.online/droidcore-account/repo/",true));button("Copy Store ticket",false,()->copy("DroidCore Store ticket",freshTicket,true));description("Paste the private URL directly into F-Droid’s Add repository field. If your client has separate credentials, use droidcore and your Store ticket. Do not share either the URL or ticket.");row("privacy","Verify repository fingerprint","8A:EF:FF:2C:04:69:F7:73:04:80:18:FA:FA:6C:64:91:88:E2:90:70:C7:F1:FF:D8:64:EB:58:4E:83:47:45:AB",()->copy("DroidCore preview fingerprint","8A:EF:FF:2C:04:69:F7:73:04:80:18:FA:FA:6C:64:91:88:E2:90:70:C7:F1:FF:D8:64:EB:58:4E:83:47:45:AB",false));}
        if(active){description("Only one active Store ticket is allowed per account. Revoke the current ticket before generating a replacement.");button("Revoke Store ticket",false,()->new AlertDialog.Builder(this).setTitle("Revoke Store ticket?").setMessage("This revokes Store access for the ticket on all devices using it. Installed apps are not removed.").setNegativeButton("Cancel",null).setPositiveButton("Revoke",(d,w)->run(()->{request("/v1/store/revoke",new JSONObject());freshTicket=null;updateStatus(request("/v1/store/status",null));})).show());}
        else button("Generate Store ticket",true,this::acceptTerms);
        button("Refresh status",false,this::refresh);
    }
    private void acceptTerms(){if(terms==null||busy||status==null||status.optBoolean("active"))return;new AlertDialog.Builder(this).setTitle("DroidCore Store terms").setMessage(terms.optString("text")+"\n\nTerms version: "+terms.optString("version")).setNegativeButton("Cancel",null).setPositiveButton("Accept & generate ticket",(d,w)->run(()->{JSONObject next=request("/v1/store/activate",new JSONObject().put("accepted",true).put("terms_version",terms.getString("version")));String key=next.optString("ticket",next.optString("auth_key"));if(!key.matches("dc_repo_[A-Za-z0-9_-]{43}"))throw new IllegalStateException("Invalid Store ticket");freshTicket=key;updateStatus(request("/v1/store/status",null));})).show();}
    private void copy(String label,String value,boolean sensitive){if(value==null||value.isEmpty())return;ClipboardManager manager=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);ClipData clip=ClipData.newPlainText(label,value);if(sensitive&&Build.VERSION.SDK_INT>=33){PersistableBundle data=new PersistableBundle();data.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);clip.getDescription().setExtras(data);}manager.setPrimaryClip(clip);Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();}
    interface Job{void run()throws Exception;}
    private void run(Job task){if(busy)return;busy=true;problem=null;render();worker.execute(()->{String error=null;try{task.run();}catch(AccountApi.ApiError e){if(e.status==401&&account.active()){account.clear();CoreProvider.changed(this);freshTicket=null;}else if(e.status==409&&account.active()){try{updateStatus(request("/v1/store/status",null));}catch(Exception ignored){}}error=e.getMessage();}catch(Exception e){error="Could not connect to Store securely. Check your internet connection.";}String message=error;runOnUiThread(()->{if(isDestroyed()||isFinishing())return;busy=false;problem=message;render();});});}
}
