package online.bindb.droidcore.dcs;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

final class AccountStore {
 private static final String ALIAS="dcs-account-token-v1";
 private final Context context;private final SharedPreferences p;
 AccountStore(Context c){context=c.getApplicationContext();p=c.getSharedPreferences("dcs_account",Context.MODE_PRIVATE);}
 String name(){return p.getString("display_name","");}
 String username(){return p.getString("username","");}
 String id(){return p.getString("id","");}
 boolean active(){return AccountApi.BASE_URL.equals(p.getString("endpoint", "")) && !id().isEmpty() && p.getLong("expires",0)>System.currentTimeMillis() && p.contains("token");}
 private SecretKey key() throws Exception {
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(ALIAS))return ((KeyStore.SecretKeyEntry)ks.getEntry(ALIAS,null)).getSecretKey();
  KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());return gen.generateKey();
 }
 /** Call the account service as the signed-in user. An ended session signs this phone out locally. */
 JSONObject call(String path,JSONObject body) throws Exception {
  try{return AccountApi.request(path,body,token());}
  catch(AccountApi.ApiError e){if(e.status==401){clear();CoreProvider.changed(context);throw new AccountApi.ApiError(401,context.getString(R.string.session_ended));}throw e;}
 }
 long expires(){return p.getLong("expires",0);}
 void save(JSONObject response) throws Exception {
  JSONObject a=response.getJSONObject("account");String token=response.getString("token");
  if(!token.matches("[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException("Invalid server session");
  long ttl=response.getLong("expires_in");if(ttl<1||ttl>604800)throw new IllegalArgumentException("Invalid session expiry");
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());byte[] encrypted=c.doFinal(token.getBytes(StandardCharsets.UTF_8));
  if(!p.edit().putString("endpoint",AccountApi.BASE_URL).putString("id",a.getString("id")).putString("username",a.getString("username")).putString("display_name",a.getString("display_name")).putString("token",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putString("iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP)).putLong("expires",System.currentTimeMillis()+ttl*1000).commit())throw new IllegalStateException("Could not save account");
 }
 String token() throws Exception {
  if(!active())throw new IllegalStateException("Session expired. Sign in again.");
  return tokenForRevocation();
 }
 boolean hasCredentials(){return p.contains("token");}
 String tokenForRevocation() throws Exception {
  if(!hasCredentials()||!AccountApi.BASE_URL.equals(p.getString("endpoint","")))throw new SecurityException("Stored account session unavailable");
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));return new String(c.doFinal(Base64.decode(p.getString("token",""),Base64.NO_WRAP)),StandardCharsets.UTF_8);
 }
 void refresh(JSONObject account) {
  if(!id().equals(account.optString("id")))throw new SecurityException("Account identity mismatch");
  p.edit().putString("display_name",account.optString("display_name")).putString("username",account.optString("username")).apply();
 }
 void clear(){p.edit().clear().commit();}
 void eraseRevokedCredentials() throws Exception {
  if(!p.edit().clear().commit())throw new IllegalStateException("Could not clear the local account session");
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);
 }
}
