package online.bindb.droidcore.dcs;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import com.droidcore.corefind.lockedscreen.LostScreen;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

final class CorefindStore {
    private static final String ALIAS="dcs-corefind-device-v1";
    private final Context context;private final SharedPreferences p;
    CorefindStore(Context c){context=c.getApplicationContext();p=context.getSharedPreferences("corefind",Context.MODE_PRIVATE);}
    boolean hasCredentials(){return p.contains("token");}
    boolean active(){return p.contains("token")&&p.getString("device_id","").matches("[0-9a-f-]{36}");}
    String accountId(){return p.getString("account_id","");}
    String deviceId(){return p.getString("device_id","");}
    private SecretKey key() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return ((KeyStore.SecretKeyEntry)ks.getEntry(ALIAS,null)).getSecretKey();
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());return g.generateKey();
    }
    void save(String account,JSONObject response)throws Exception{
        String id=response.getString("device_id"),token=response.getString("device_token");
        if(!id.matches("[0-9a-f-]{36}")||!token.matches("dc_device_[A-Za-z0-9_-]{43}"))throw new SecurityException("Invalid device enrollment");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] encrypted=cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        if(!p.edit().putString("account_id",account).putString("device_id",id).putString("token",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).commit())throw new IllegalStateException("Could not save device enrollment");
    }
    String token()throws Exception{
        if(!active())throw new IllegalStateException("Corefind is not enrolled");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(p.getString("token",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    JSONObject lost(){try{return new JSONObject(p.getString("lost_mode",""));}catch(Exception e){return null;}}
    void updateLost(JSONObject state){
        if(!active()||state==null){p.edit().remove("lost_mode").apply();LostScreen.clear(context);return;}
        String id=state.optString("command_id"),mode=state.optString("mode");
        if(id.matches("[0-9a-f-]{36}")&&(mode.equals("account")||mode.equals("phone")||mode.equals("both")))p.edit().putString("lost_mode",state.toString()).apply();
    }
    void clear(){p.edit().clear().commit();LostScreen.clear(context);}
    void eraseRevokedCredentials() throws Exception {
        LostScreen.clear(context);
        if(!p.edit().clear().commit())throw new IllegalStateException("Could not clear local device enrollment");
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);
    }
    static ComponentName adminComponent(Context c){return new ComponentName(c,CorefindAdmin.class);}
    static boolean admin(Context c){DevicePolicyManager d=c.getSystemService(DevicePolicyManager.class);return d!=null&&d.isAdminActive(adminComponent(c));}
    static boolean secure(Context c){KeyguardManager k=c.getSystemService(KeyguardManager.class);return k!=null&&k.isDeviceSecure();}
    static boolean lockEnabled(Context c){return admin(c)&&secure(c);}
    static boolean notifications(Context c){NotificationManager n=c.getSystemService(NotificationManager.class);if(n==null||!n.areNotificationsEnabled())return false;if(android.os.Build.VERSION.SDK_INT>=26){android.app.NotificationChannel ch=n.getNotificationChannel("corefind_device");if(ch!=null&&ch.getImportance()==NotificationManager.IMPORTANCE_NONE)return false;}return true;}
    /** Matches what the account service accepts. */
    static boolean supported(){return android.os.Build.VERSION.SDK_INT>=30&&android.os.Build.VERSION.SDK_INT<=37;}
    static String phoneName(){
        String maker=android.os.Build.MANUFACTURER,model=android.os.Build.MODEL;
        if(model.toLowerCase(java.util.Locale.ROOT).startsWith(maker.toLowerCase(java.util.Locale.ROOT)))return model;
        return maker.isEmpty()||maker.equalsIgnoreCase("unknown")?model:Character.toUpperCase(maker.charAt(0))+maker.substring(1)+" "+model;
    }
    /** True after the first request, because Android ignores repeated ones and settings are needed. */
    static boolean askedNotifications(Context c){SharedPreferences q=c.getSharedPreferences("dc_prompts",Context.MODE_PRIVATE);boolean asked=q.getInt("notifications",0)>=2;q.edit().putInt("notifications",q.getInt("notifications",0)+1).apply();return asked;}
    static void removeAdmin(Context c){DevicePolicyManager d=c.getSystemService(DevicePolicyManager.class);if(d!=null&&d.isAdminActive(adminComponent(c)))d.removeActiveAdmin(adminComponent(c));}
    static void localStop(Context c){new CorefindStore(c).clear();c.stopService(new Intent(c,CorefindService.class));removeAdmin(c);}
    static void stopAndUnenroll(Context c){
        CorefindStore s=new CorefindStore(c);String token=null;
        try{if(s.active())token=s.token();}catch(Exception ignored){}
        // Stop locally first even if the server is unreachable. The website can remove a stale device.
        localStop(c);
        if(token!=null)try{AccountApi.request("/v1/corefind/unenroll",new JSONObject(),token);}catch(Exception ignored){}
    }
}
