package online.bindb.droidcore.dcs;

import android.Manifest;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class CorefindActivity extends SettingsPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CorefindStore device;private AccountStore account;private boolean busy;private TextView feedback;
    private static final int SCAN_ACTIVATION=436;
    private EditText pendingScanField;private boolean pendingScanUnlock,openUnlock;
    private static final String[] CHOICES={"Remove DroidCore Immutables","Remove DroidCore Security Locks","Remove DroidCore Entirely (danger zone)"};
    private static final String[] ACTIONS={"remove_immutables","remove_security","remove_entirely"};
    @Override public void onCreate(Bundle b){super.onCreate(b);device=new CorefindStore(this);account=new AccountStore(this);openUnlock=b==null&&getIntent().getBooleanExtra("open_unlock",false);}
    @Override protected void onResume(){super.onResume();render();if(device.active()&&CorefindStore.notifications(this))startCorefind();if(openUnlock){openUnlock=false;unlockDialog();}}
    @Override protected void onDestroy(){super.onDestroy();worker.shutdownNow();}
    private void render(){
        page("Corefind");
        description("Find your device from bindb.online/droidcore-account/account. An enrolled device receives ring and lock requests when online. No location tracking or hardware serial is collected.");
        section("Device");row("device",Build.MANUFACTURER+" "+Build.MODEL,"Product name: "+Build.PRODUCT+" · Product ID: "+Build.DEVICE,null);
        if(Build.VERSION.SDK_INT<30||Build.VERSION.SDK_INT>37){description("Corefind requires Android SDK 30–37.");feedback=text("",14,R.color.dc_error);add(body,feedback,12);return;}
        JSONObject lost=device.lost();
        if(lost!=null)row("privacy","DroidCore Lock","Lost Mode is active · View the dedicated screen",()->startActivity(new Intent(this,LostModeActivity.class)));
        section("Protection");
        row("privacy","DroidCore protection",CorefindStore.admin(this)?(CorefindStore.secure(this)?"Device Administrator enabled · screen lock available":"Administrator enabled; set an Android PIN or password to enable lock"):"Optional Android Device Administrator",this::adminDialog);
        if(!CorefindStore.notifications(this))row("device","Notifications","Required for the visible Corefind service",this::notifications);
        section("DroidCore Account");
        if(device.active()){
            row("account","Enrolled device",device.deviceId(),null);
            description("The persistent Corefind notification indicates that the device listener is running. Network interruptions, battery limits, or force-stop can delay commands.");
            row("privacy","Unlock DCS","Use a one-time website unlock token and account password",this::unlockDialog);
            row("logout","Disable Corefind on this device","Stop the listener and remove its Device Administrator",()->new AlertDialog.Builder(this).setTitle("Disable Corefind?").setMessage("Lost-device ring and lock will stop. This works locally even if the server is unavailable; the website can remove a stale device.").setNegativeButton("Cancel",null).setPositiveButton("Disable",(d,w)->confirmOwner("Confirm before disabling Corefind.",()->perform(()->CorefindStore.stopAndUnenroll(this),"Corefind disabled."))).show());
        }else if(!account.active()){
            row("account","Sign in to DroidCore","An account is required for enrollment",()->startActivity(new Intent(this,AccountActivity.class)));
        }else{
            description("Enrollment shares the displayed product details and online status with your DroidCore account. Ring uses your alarm sound. Lock requires the Android administrator and an existing secure screen lock. You can deactivate both at any time.");
            button("Enable Corefind",true,this::enrollDialog);
        }
        feedback=text("",14,R.color.dc_error);add(body,feedback,12);
    }
    private void notifications(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},430);
        else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);render();}
    private void adminDialog(){
        if(CorefindStore.admin(this)){
            new AlertDialog.Builder(this).setTitle("Deactivate DroidCore protection?").setMessage("Android will no longer allow Corefind to lock the screen. Ring can stay enabled. This does not change your Android PIN or factory reset protection.").setNegativeButton("Cancel",null).setPositiveButton("Deactivate",(d,w)->confirmOwner("Confirm before deactivating DroidCore protection.",()->{CorefindStore.removeAdmin(this);render();})).show();
        }else{
            Intent i=new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,CorefindStore.adminComponent(this)).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,"Corefind needs only the screen-lock policy. Android allows you to deactivate this administrator at any time.");
            try{startActivity(i);}catch(RuntimeException e){feedback.setText("This device does not offer Device Administrator.");}
        }
    }
    private EditText secretField(String hint){EditText e=new EditText(this);e.setSaveEnabled(false);e.setSingleLine(true);e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);e.setHint(hint);return e;}
    private void enrollDialog(){
        if(busy||device.active()||!account.active())return;
        if(!CorefindStore.notifications(this)){notifications();return;}
        EditText ticket=secretField("Activation ticket"),pw=secretField("Current account password");LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(20),dp(8),dp(20),0);box.addView(ticket);box.addView(scanButton(ticket,false));box.addView(pw);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Enroll this device?").setMessage("Generate an activation ticket on the signed-in DroidCore Account website → Corefind. Your account will be able to ring this device and, if enabled, lock its screen. An ongoing notification will stay visible. You can turn it off on this phone anytime.").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Enable",null).create();
        dialog.setOnDismissListener(x->pendingScanField=null);
        dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String activation=ticket.getText().toString().trim();if(!activation.matches("dc_activate_[A-Za-z0-9_-]{43}")){ticket.setError("Enter a valid website activation ticket");return;}
            String password=pw.getText().toString();if(password.length()<12||password.length()>128){pw.setError("Enter your account password");return;}
            ticket.setText("");pw.setText("");dialog.dismiss();
            perform(()->{
                JSONObject payload=new JSONObject().put("model",Build.MODEL).put("product_name",Build.PRODUCT).put("product_id",Build.DEVICE).put("manufacturer",Build.MANUFACTURER).put("sdk",Build.VERSION.SDK_INT).put("admin",CorefindStore.lockEnabled(this)).put("password",password).put("activation_ticket",activation).put("consent",true);
                JSONObject response=AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/enroll",payload,account.token());
                try{device.save(account.id(),response);}catch(Exception e){try{AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/unenroll",new JSONObject(),response.getString("device_token"));}catch(Exception ignored){}throw e;}
            },"Corefind enabled.");
        }));dialog.show();
    }
    private Button scanButton(EditText field,boolean unlock){
        Button b=new Button(this);b.setText("Scan QR code");b.setAllCaps(false);
        b.setOnClickListener(v->{pendingScanField=field;pendingScanUnlock=unlock;try{startActivityForResult(new Intent(this,ActivationScannerActivity.class).putExtra("unlock",unlock),SCAN_ACTIVATION);}catch(RuntimeException e){pendingScanField=null;field.setError("Camera unavailable; paste or enter the token.");}});
        return b;
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=SCAN_ACTIVATION)return;
        EditText field=pendingScanField;boolean unlock=pendingScanUnlock;pendingScanField=null;
        if(field!=null&&resultCode==RESULT_OK&&data!=null){
            String ticket=data.getStringExtra("qr_ticket");
            if(ticket!=null&&ticket.matches(unlock?"dc_unlock_[A-Za-z0-9_-]{43}":"dc_activate_[A-Za-z0-9_-]{43}")){field.setText(ticket);field.setError(null);}
        }
    }
    private void unlockDialog(){
        if(busy||!device.active())return;
        EditText code=secretField("One-time unlock token"),password=secretField("Account password");LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(20),dp(8),dp(20),0);box.addView(code);box.addView(scanButton(code,true));box.addView(password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Unlock DCS").setMessage("Generate a one-time token for this device on the DroidCore Account website. This only releases DroidCore protections; it never unlocks the Android screen.").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();
        dialog.setOnDismissListener(x->pendingScanField=null);
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String token=code.getText().toString().trim(),pw=password.getText().toString();
            if(!token.matches("dc_unlock_[A-Za-z0-9_-]{43}")){code.setError("Enter a valid website unlock token");return;}
            if(pw.length()<12||pw.length()>128){password.setError("Enter the account password");return;}
            code.setText("");password.setText("");dialog.dismiss();
            new AlertDialog.Builder(this).setTitle("Choose removal action").setItems(CHOICES,(x,which)->new AlertDialog.Builder(this).setTitle(CHOICES[which]).setMessage(which==0?"Deactivate DroidCore's Device Administrator. Corefind ring remains enabled.":which==1?"Disable Corefind and its administrator. Android's PIN, encryption and factory reset protection remain unchanged.":"Disable Corefind and administrator; then remove DroidCore using the original installation method. System apps cannot safely be deleted by an app.").setNegativeButton("Cancel",null).setPositiveButton("Confirm",(y,z)->consume(token,pw,which)).show()).setNegativeButton("Cancel",null).show();
        }));dialog.show();
    }
    private void consume(String token,String password,int which){
        perform(()->{
            AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/consume-unlock",new JSONObject().put("unlock_token",token).put("password",password).put("action",ACTIONS[which]),device.token());
            if(which==0)CorefindStore.removeAdmin(this);else CorefindStore.localStop(this);
        },which==0?"DroidCore administrator deactivated.":"DroidCore protection removed.",which==2?this::removalInstructions:null);
    }
    private void removalInstructions(){
        boolean system=(getApplicationInfo().flags&ApplicationInfo.FLAG_SYSTEM)!=0;
        new AlertDialog.Builder(this).setTitle("Remove DroidCore entirely").setMessage(system?"DroidCore protection has been released. If installed systemlessly, remove the DroidCore module in Magisk and reboot. If built into the ROM or directly installed in recovery, remove it using the matching maintenance/recovery process or a clean compatible ROM. Do not delete system files or disable AVB. Your Android unlock credentials remain unchanged.":"DroidCore protection has been released. Use Android App Info to uninstall DroidCore Services, and uninstall QuikMenu separately if desired.").setNegativeButton("Done",null).setPositiveButton("App info",(d,w)->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())))).show();
    }
    private void startCorefind(){try{startForegroundService(new Intent(this,CorefindService.class));}catch(RuntimeException e){if(feedback!=null)feedback.setText("Could not start Corefind. Check notification and background settings.");}}
    private interface Job{void run()throws Exception;}
    private void perform(Job job,String success){perform(job,success,null);}
    private void perform(Job job,String success,Runnable after){
        if(busy)return;busy=true;feedback.setText("Connecting…");worker.execute(()->{
            String error=null;try{job.run();}catch(AccountApi.ApiError e){error=e.getMessage();}catch(Exception e){error="Could not complete the request securely.";}
            final String result=error;runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;render();feedback.setText(result==null?success:result);feedback.setTextColor(c(result==null?R.color.dc_primary:R.color.dc_error));if(result==null){if(device.active())startCorefind();if(after!=null)after.run();}});
        });
    }
}
