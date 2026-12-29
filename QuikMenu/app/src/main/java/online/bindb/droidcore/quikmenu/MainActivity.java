package online.bindb.droidcore.quikmenu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
 private static final int BG=0xff11151c,CARD=0xff202936,TEXT=0xffeff4ff,MUTED=0xffaebcd0,BLUE=0xffa9c9ff;
 private static final String CORE="content://online.bindb.droidcore.dcs.core/";
 private static final int EXPORT_PLAN=42;
 private SharedPreferences prefs;
 private LinearLayout body;
 private boolean magisk;
 private InstallPlan.Services services;
 @Override public void onCreate(Bundle b) {super.onCreate(b); prefs=getSharedPreferences("quik_preferences",MODE_PRIVATE); try{services=InstallPlan.Services.valueOf(prefs.getString("services","NONE"));}catch(Exception e){services=InstallPlan.Services.NONE;} magisk=prefs.getBoolean("magisk",false); render();}
 @Override protected void onResume(){super.onResume();if(prefs!=null)render();}
 private int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
 private GradientDrawable shape(int color,int r){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(r));return b;}
 private TextView text(String s,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
 private void add(LinearLayout p,View v,int margin){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);p.addView(v,lp);}
 private LinearLayout card(String title,String detail){LinearLayout p=new LinearLayout(this);p.setOrientation(1);p.setPadding(dp(18),dp(17),dp(18),dp(17));p.setBackground(shape(CARD,20));add(p,text(title,18,TEXT,true),0);add(p,text(detail,14,MUTED,false),6);add(body,p,14);return p;}
 private void button(LinearLayout p,String label,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextSize(15);b.setTextColor(BLUE);b.setBackground(shape(0xff2b3c51,14));b.setMinHeight(dp(48));b.setOnClickListener(v->action.run());add(p,b,10);}
 private String coreStatus(){
  try(Cursor c=getContentResolver().query(Uri.parse(CORE+"status"),null,null,null,null)){
   if(c==null||!c.moveToFirst())return "DCS unavailable. Install the matching DCS APK.";
   int api=c.getInt(c.getColumnIndexOrThrow("api_version")); if(api!=1)return "Incompatible DCS service API.";
   String version=c.getString(c.getColumnIndexOrThrow("service_version"));
   String profile="No local profile";
   try(Cursor p=getContentResolver().query(Uri.parse(CORE+"profile"),null,null,null,null)){if(p!=null&&p.moveToFirst())profile=p.getString(p.getColumnIndexOrThrow("display_name"));}
   return "Connected · DCS "+version+"\n"+profile;
  }catch(SecurityException ex){return "DCS signing certificate differs. Use matching developer builds.";}catch(RuntimeException ex){return "DCS unavailable. Install the matching DCS APK.";}
 }
 private void render(){ScrollView s=new ScrollView(this);s.setBackgroundColor(BG);s.setFillViewport(true);body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(22),dp(20),dp(22),dp(24));s.addView(body);body.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(22),dp(20)+i.getSystemWindowInsetTop(),dp(22),dp(24)+i.getSystemWindowInsetBottom());return i;});
  add(body,text("DROIDCORE  /  MAX",13,BLUE,true),0);add(body,text("QuikMenu",34,TEXT,true),10);add(body,text("Your device, your choices.",15,MUTED,false),4);
  LinearLayout core=card("Core services",coreStatus());button(core,"DroidCore Settings",()->{try{startActivity(new Intent().setClassName("online.bindb.droidcore.dcs","online.bindb.droidcore.dcs.MainActivity"));}catch(RuntimeException ex){toast("DroidCore Settings is not installed");}});
  LinearLayout tools=card("Quick tools","Open the real Android settings or view recovery/bootloader instructions.");button(tools,"Developer options",()->openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));button(tools,"Device information",()->openSettings(Settings.ACTION_DEVICE_INFO_SETTINGS));button(tools,"Recovery",()->rebootGuide("recovery"));button(tools,"Fastboot",()->rebootGuide("bootloader"));
  LinearLayout packs=card("Optional packages","Choose one services stack. These choices do not install anything automatically.");
  RadioGroup group=new RadioGroup(this);group.setOrientation(1);String[] labels={"None (pure DroidCore)","microG","MindTheGapps"};InstallPlan.Services[] values=InstallPlan.Services.values();
  for(int n=0;n<values.length;n++){RadioButton b=new RadioButton(this);b.setId(View.generateViewId());b.setText(labels[n]);b.setTextColor(TEXT);b.setTag(values[n]);group.addView(b);if(values[n]==services)b.setChecked(true);}group.setOnCheckedChangeListener((g,id)->{View v=g.findViewById(id);if(v!=null){services=(InstallPlan.Services)v.getTag();save();}});add(packs,group,10);
  CheckBox m=new CheckBox(this);m.setText("Magisk (optional)");m.setTextColor(TEXT);m.setChecked(magisk);m.setOnCheckedChangeListener((v,checked)->{magisk=checked;save();});add(packs,m,5);
  add(packs,text("Download and installation are unavailable until the signed package catalog and compatible release packages are configured.",14,MUTED,false),8);button(packs,"Export installation plan",this::exportPlan);
  card("Package security","No remote trust keys or package URLs configured yet. A production catalog must verify metadata signatures and package hashes. Never flash an unverified ZIP.");
  add(body,text("Developer preview · 0.1.0",12,MUTED,false),20);setContentView(s);
 }
 private void save(){prefs.edit().putString("services",services.name()).putBoolean("magisk",magisk).apply();}
 private void openSettings(String action){try{startActivity(new Intent(action));}catch(RuntimeException ex){toast("This settings screen is unavailable on your ROM.");}}
 private void rebootGuide(String mode){String command="adb reboot "+mode;String label=mode.equals("recovery")?"Recovery":"Fastboot";new AlertDialog.Builder(this).setTitle(label).setMessage("This ordinary APK cannot reboot the device into "+label+". Connect to your computer with authorized USB debugging. Save your work, then run:\n\n"+command+"\n\nThe command only reboots; it does not flash anything.").setNegativeButton("Close",null).setPositiveButton("Copy command",(d,w)->{ClipboardManager cm=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("ADB command",command));toast("Command copied");}).show();}
 private void exportPlan(){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,"droidcore-install-plan.json");try{startActivityForResult(i,EXPORT_PLAN);}catch(RuntimeException ex){toast("Document picker unavailable");}}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==EXPORT_PLAN&&result==RESULT_OK&&data!=null&&data.getData()!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){if(out==null)throw new java.io.IOException("No output");out.write(new InstallPlan(services,magisk).json().getBytes(StandardCharsets.UTF_8));toast("Plan saved");}catch(Exception ex){toast("Could not save plan");}}}
 private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
