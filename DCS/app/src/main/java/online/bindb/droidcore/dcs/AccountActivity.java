package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AccountActivity extends SettingsPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private AccountStore store;private boolean busy,register;
    private EditText user,pass,display;private TextView feedback;
    @Override public void onCreate(Bundle b){super.onCreate(b);store=new AccountStore(this);render();}
    @Override protected void onDestroy(){super.onDestroy();worker.shutdownNow();}
    private void render(){
        page("DroidCore Account");
        if(store.active()){
            section("Signed in");row("account",store.name(),"@"+store.username(),null);
            section("Account access");row("refresh","Refresh account","Check your session",()->perform(()->store.refresh(AccountApi.request(AccountApi.BASE_URL,"/v1/me",null,store.token()).getJSONObject("account"))));
            row("privacy","Change password","Sign out all other account sessions",this::passwordDialog);
            row("logout","Sign out","Remove your session from this device",()->new AlertDialog.Builder(this).setTitle("Sign out?").setMessage("Your account and data will remain on the server. Corefind on this device will be disabled.").setNegativeButton("Cancel",null).setPositiveButton("Sign out",(d,w)->{Runnable logout=()->perform(()->{try{AccountApi.request(AccountApi.BASE_URL,"/v1/logout",new JSONObject(),store.token());}catch(AccountApi.ApiError e){if(e.status!=401)throw e;}CorefindStore.stopAndUnenroll(this);store.clear();});if(new CorefindStore(this).active())confirmOwner("Confirm before signing out and disabling Corefind.",logout);else logout.run();}).show());
        }else{
            description(register?"Create your account to use DroidCore services.":"Sign in to make the most of DroidCore services.");
            if(register)display=field("Display name (optional)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            user=field("Username",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            pass=field(register?"Password (at least 12 characters)":"Password",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            button(register?"Create account":"Sign in",true,this::submit);
            button(register?"Already have an account? Sign in":"Create an account",false,()->{if(!busy){register=!register;render();}});
            description("DroidCore Account is independent of your Google and BinDB accounts.");
        }
        feedback=text("",14,R.color.dc_error);add(body,feedback,12);
    }
    private void passwordDialog(){
        android.widget.LinearLayout box=new android.widget.LinearLayout(this);box.setOrientation(1);box.setPadding(dp(20),dp(10),dp(20),0);
        EditText old=new EditText(this),next=new EditText(this),confirm=new EditText(this);
        for(EditText f:new EditText[]{old,next,confirm}){f.setSingleLine(true);f.setSaveEnabled(false);f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);box.addView(f);}
        old.setHint("Current password");next.setHint("New password");confirm.setHint("Confirm new password");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Change password").setMessage("Other account sessions and their Store tickets will be revoked. Corefind enrollments stay connected.").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Change",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String a=old.getText().toString(),b=next.getText().toString();if(b.length()<12||b.length()>128||!b.equals(confirm.getText().toString())){confirm.setError("Use matching 12–128 character passwords");return;}old.setText("");next.setText("");confirm.setText("");dialog.dismiss();perform(()->AccountApi.request(AccountApi.BASE_URL,"/v1/account/password",new JSONObject().put("current_password",a).put("new_password",b),store.token()));}));
        dialog.show();
    }
    private void submit(){if(busy)return;String username=user.getText().toString().trim(),password=pass.getText().toString(),name=register?display.getText().toString().trim():"";if(!username.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}")){user.setError("Use 3–32 letters, numbers or supported symbols");return;}if(password.length()<12||password.length()>128){pass.setError("Use 12–128 characters");return;}if(name.codePointCount(0,name.length())>32){display.setError("Use at most 32 characters");return;}final boolean making=register;pass.setText("");perform(()->{JSONObject body=new JSONObject().put("username",username).put("password",password);if(making&&!name.isEmpty())body.put("display_name",name);store.save(AccountApi.BASE_URL,AccountApi.request(AccountApi.BASE_URL,making?"/v1/register":"/v1/login",body,null));});}
    interface Job{void run()throws Exception;}
    private void perform(Job task){if(busy)return;busy=true;feedback.setText("Connecting…");feedback.setTextColor(c(R.color.dc_secondary));worker.execute(()->{String error=null;try{task.run();}catch(AccountApi.ApiError e){if(e.status==401&&store.active())store.clear();error=e.getMessage();}catch(IllegalArgumentException e){error=e.getMessage();}catch(Exception e){error="Could not connect securely. Check your internet connection and try again.";}final String msg=error;runOnUiThread(()->{if(isFinishing()||isDestroyed())return;busy=false;CoreProvider.changed(this);if(msg==null&&store.active()&&getIntent().getBooleanExtra("setup",false)){setResult(RESULT_OK);finish();return;}if(msg==null||(!store.active()&&user==null)){render();if(msg!=null)feedback.setText(msg);}else{feedback.setTextColor(c(R.color.dc_error));feedback.setText(msg);}});});}
}
