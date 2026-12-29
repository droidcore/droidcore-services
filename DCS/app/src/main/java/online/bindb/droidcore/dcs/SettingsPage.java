package online.bindb.droidcore.dcs;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A standalone native Settings surface with Android system palette and font scaling. */
abstract class SettingsPage extends Activity {
    LinearLayout body;
    private static final int OWNER_CONFIRM_REQUEST=432;
    private Runnable pendingOwnerAction;
    /** Confirm sensitive local changes using the phone's real credential, not an app overlay. */
    void confirmOwner(String purpose,Runnable action){
        if(pendingOwnerAction!=null)return;
        KeyguardManager km=getSystemService(KeyguardManager.class);
        // No secure credential means there is no native remote-lock protection.
        // Permit local disable/recovery rather than require an unavailable credential.
        if(km==null||!km.isDeviceSecure()){action.run();return;}
        Intent intent=km.createConfirmDeviceCredentialIntent("Confirm your phone credential",purpose);
        if(intent==null){new AlertDialog.Builder(this).setTitle("Confirmation unavailable").setMessage("Use Android Settings to manage Device Administrator and recover access.").setPositiveButton("OK",null).show();return;}
        pendingOwnerAction=action;
        try{startActivityForResult(intent,OWNER_CONFIRM_REQUEST);}catch(RuntimeException e){pendingOwnerAction=null;new AlertDialog.Builder(this).setTitle("Confirmation unavailable").setMessage("Use Android Settings to manage Device Administrator.").setPositiveButton("OK",null).show();}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=OWNER_CONFIRM_REQUEST)return;
        Runnable action=pendingOwnerAction;pendingOwnerAction=null;
        if(resultCode==RESULT_OK&&action!=null&&!isFinishing()&&!isDestroyed())action.run();
    }
    int dp(float x) { return Math.round(x*getResources().getDisplayMetrics().density); }
    int c(int id) { return getColor(id); }
    GradientDrawable shape(int color, int radius) { GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d; }
    android.graphics.drawable.Drawable clickable(int color,int radius) { return new RippleDrawable(ColorStateList.valueOf(0x22000000),shape(color,radius),shape(0xffffffff,radius)); }
    TextView text(String value,int sp,int color) { TextView t=new TextView(this);t.setText(value);t.setTextColor(c(color));t.setTextSize(sp);t.setLineSpacing(dp(2),1f);return t; }
    void add(LinearLayout p,View v,int gap) { LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);p.addView(v,lp); }
    void page(String title) {
        LinearLayout shell=new LinearLayout(this);shell.setOrientation(1);shell.setBackgroundColor(c(R.color.dc_bg));
        shell.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(6),0,dp(16),0);
        ImageView back=new ImageView(this);back.setImageResource(R.drawable.ic_back);back.setImageTintList(ColorStateList.valueOf(c(R.color.dc_text)));back.setScaleType(ImageView.ScaleType.CENTER);back.setContentDescription("Navigate up");back.setBackground(clickable(c(R.color.dc_bg),24));back.setOnClickListener(v->finish());bar.addView(back,new LinearLayout.LayoutParams(dp(54),dp(56)));shell.addView(bar,new LinearLayout.LayoutParams(-1,dp(56)));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(20),dp(8),dp(20),dp(24));scroll.addView(body);shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView heading=text(title,32,R.color.dc_text);heading.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));add(body,heading,4);setContentView(shell);shell.requestApplyInsets();
    }
    void description(String value) { add(body,text(value,15,R.color.dc_secondary),12); }
    void section(String title) { TextView label=text(title,14,R.color.dc_primary);label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);label.setPadding(dp(12),0,0,dp(7));add(body,label,26); }
    void row(String icon,String title,String subtitle,Runnable action) {
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(14),dp(14),dp(14));row.setMinimumHeight(dp(70));row.setBackground(clickable(c(R.color.dc_surface),20));
        ImageView badge=new ImageView(this);int image;switch(icon){case "account":image=R.drawable.ic_account;break;case "device":image=R.drawable.ic_device;break;case "privacy":image=R.drawable.ic_privacy;break;case "store":image=R.drawable.ic_store;break;case "refresh":image=R.drawable.ic_refresh;break;case "logout":image=R.drawable.ic_logout;break;default:image=R.drawable.ic_settings_droidcore;}badge.setImageResource(image);badge.setImageTintList(ColorStateList.valueOf(c(R.color.dc_primary)));badge.setScaleType(ImageView.ScaleType.CENTER);badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(badge,new LinearLayout.LayoutParams(dp(36),dp(40)));
        LinearLayout copy=new LinearLayout(this);copy.setOrientation(1);copy.setPadding(dp(12),0,dp(6),0);add(copy,text(title,17,R.color.dc_text),0);if(!subtitle.isEmpty())add(copy,text(subtitle,13,R.color.dc_secondary),3);row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        if(action!=null){TextView arrow=text("›",24,R.color.dc_secondary);row.addView(arrow);row.setOnClickListener(v->action.run());row.setFocusable(true);}add(body,row,5);
    }
    void button(String label, boolean primary,Runnable action) {
        Button btn=new Button(this);btn.setText(label);btn.setAllCaps(false);btn.setTextSize(15);btn.setTextColor(c(primary?R.color.dc_on_primary:R.color.dc_primary));btn.setMinHeight(dp(52));btn.setBackground(clickable(c(primary?R.color.dc_primary:R.color.dc_surface),26));btn.setOnClickListener(v->action.run());add(body,btn,12);
    }
    EditText field(String label,int type) {
        TextView title=text(label,14,R.color.dc_secondary);add(body,title,20);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(type);e.setSaveEnabled(false);e.setTextColor(c(R.color.dc_text));e.setTextSize(16);e.setPadding(dp(16),dp(12),dp(16),dp(12));e.setMinimumHeight(dp(56));GradientDrawable bg=shape(c(R.color.dc_surface),14);bg.setStroke(dp(1),c(R.color.dc_border));e.setBackground(bg);e.setContentDescription(label);add(body,e,5);return e;
    }
}
