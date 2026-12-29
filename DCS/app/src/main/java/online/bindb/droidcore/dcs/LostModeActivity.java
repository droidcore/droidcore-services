package online.bindb.droidcore.dcs;

import android.app.KeyguardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A dedicated Lost Mode notice, not an Android keyguard replacement or an overlay. */
public final class LostModeActivity extends SettingsPage {
    private static final int CREDENTIAL_REQUEST=431;
    private CorefindStore device;private AccountStore account;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean foreground,busy;
    private String pendingLostId,lastRendered="",message="";
    private final Runnable refresh=new Runnable(){@Override public void run(){
        if(!foreground)return;
        if(!snapshot().equals(lastRendered))render();
        main.postDelayed(this,1500);
    }};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);device=new CorefindStore(this);account=new AccountStore(this);
        if(b!=null)pendingLostId=b.getString("pendingLostId");
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putString("pendingLostId",pendingLostId);}
    @Override public void onResume(){super.onResume();foreground=true;render();main.removeCallbacks(refresh);main.post(refresh);}
    @Override public void onPause(){foreground=false;main.removeCallbacks(refresh);super.onPause();}
    @Override public void onDestroy(){foreground=false;main.removeCallbacks(refresh);worker.shutdownNow();super.onDestroy();}
    private String snapshot(){JSONObject lost=device.lost();return lost==null?"none":lost.toString();}
    private void centered(String value,int sp,int color,int gap){
        TextView t=text(value,sp,color);t.setGravity(Gravity.CENTER);add(body,t,gap);
    }
    private void render(){
        JSONObject lost=device.lost();lastRendered=lost==null?"none":lost.toString();
        page("DroidCore Lock");
        body.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.CENTER_VERTICAL);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_dcs);logo.setContentDescription("DroidCore");
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(96),dp(96));lp.gravity=Gravity.CENTER;lp.topMargin=dp(12);body.addView(logo,lp);
        if(lost==null){
            centered("Lost Mode is not active.",22,R.color.dc_text,20);
            centered("Normal Android screen-lock protection is unchanged.",15,R.color.dc_secondary,10);
            button("Back to Corefind",false,()->finish());return;
        }
        centered("Your device was locked.",26,R.color.dc_text,20);
        if(device.accountId().equals(account.id())){
            String name=account.username();
            if(name.length()>4)centered("Account @"+name.charAt(0)+"...."+name.substring(name.length()-2),16,R.color.dc_secondary,8);
        }
        String contact=lost.optString("contact","");if(!contact.isEmpty()&&contact.length()<=320)centered(contact,17,R.color.dc_text,16);
        String mode=lost.optString("mode");
        boolean webOk=lost.optInt("web_ok")==1,phoneOk=lost.optInt("phone_ok")==1;
        if(mode.equals("account")){
            centered("Verify the DroidCore account password on the account website to end Lost Mode.",17,R.color.dc_secondary,20);
            button("Unlock with DroidCore account",true,this::openWebsite);
        }else if(mode.equals("phone")||mode.equals("both")){
            centered(mode.equals("both")?"Verify both your account and phone credential to end Lost Mode.":"Confirm your phone PIN, pattern or password to end Lost Mode.",17,R.color.dc_secondary,20);
            if(mode.equals("both")){
                centered(webOk?"Account verified":"Account verification pending",14,webOk?R.color.dc_primary:R.color.dc_secondary,8);
                centered(phoneOk?"Phone credential verified":"Phone credential pending",14,phoneOk?R.color.dc_primary:R.color.dc_secondary,4);
            }
            if(!phoneOk)button(busy?"Verifying…":"Confirm phone credential",true,()->confirm(lost.optString("command_id")));
            if(mode.equals("both")&&!webOk)button("Unlock with DroidCore account",false,this::openWebsite);
        }
        if(mode.equals("phone"))button("Unlock with DroidCore account",false,()->{message="This Lost Mode requires the phone credential. You can manage the device from your account website.";openWebsite();});
        button("Unlock with One-time DCS Unlock token",false,()->startActivity(new Intent(this,CorefindActivity.class).putExtra("open_unlock",true)));
        if(!message.isEmpty())centered(message,14,R.color.dc_secondary,10);
        centered("This notice does not replace Android's secure screen lock. You can leave this page and manage Corefind normally.",13,R.color.dc_secondary,20);
        button("Back to Corefind",false,()->finish());
    }
    private void openWebsite(){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://bindb.online/droidcore-account/account#corefind")));}
        catch(RuntimeException e){message="Open bindb.online/droidcore-account/account in your browser.";render();}
    }
    private void confirm(String id){
        if(busy||pendingLostId!=null||!id.matches("[0-9a-f-]{36}"))return;
        KeyguardManager km=getSystemService(KeyguardManager.class);
        if(km==null||!km.isDeviceSecure()){message="Set an Android screen credential first.";render();return;}
        Intent intent=km.createConfirmDeviceCredentialIntent("DroidCore Lock","Confirm your phone credential to end Lost Mode.");
        if(intent==null){message="Android credential confirmation is unavailable.";render();return;}
        pendingLostId=id;startActivityForResult(intent,CREDENTIAL_REQUEST);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=CREDENTIAL_REQUEST)return;
        String id=pendingLostId;pendingLostId=null;if(resultCode!=RESULT_OK||id==null)return;
        JSONObject current=device.lost();if(current==null||!id.equals(current.optString("command_id")))return;
        busy=true;message="Confirming with DroidCore…";render();
        worker.execute(()->{
            String result;
            try{
                JSONObject response=AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/ack",new JSONObject().put("lost_id",id).put("phone_confirmed",true),device.token());
                device.updateLost(response.optJSONObject("lost_mode"));result="Phone credential verified.";
            }catch(AccountApi.ApiError e){result=e.getMessage();}
            catch(Exception e){result="Could not connect securely. Try again when online.";}
            final String feedback=result;runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;busy=false;message=feedback;render();
            });
        });
    }
}
