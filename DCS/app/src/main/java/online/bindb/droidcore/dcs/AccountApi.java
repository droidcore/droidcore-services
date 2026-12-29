package online.bindb.droidcore.dcs;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

final class AccountApi {
 static final String BASE_URL = "https://bindb.online/droidcore-account";
 static String endpoint(String value) {
  if(!BASE_URL.equals(value)) throw new IllegalArgumentException("Invalid DroidCore service endpoint.");
  return BASE_URL;
 }
 static final class ApiError extends Exception {final int status;ApiError(int status,String text){super(text);this.status=status;}}
 static JSONObject request(String base,String path,JSONObject body,String token) throws Exception {
  String safe=endpoint(base);HttpURLConnection c=(HttpURLConnection)new URI(safe+path).toURL().openConnection();
  c.setConnectTimeout(8000);c.setReadTimeout(10000);c.setInstanceFollowRedirects(false);c.setRequestProperty("Accept","application/json");
  if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
  try{
   if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}}
   int status=c.getResponseCode();if(status>=300&&status<400)throw new ApiError(status,"Server redirects are not accepted.");
   InputStream raw=status>=400?c.getErrorStream():c.getInputStream();if(raw==null)throw new ApiError(status,"Empty account response.");
   byte[] buf=new byte[4096]; ByteArrayOutputStream data=new ByteArrayOutputStream();try(InputStream in=raw){int n;while((n=in.read(buf))!=-1){if(data.size()+n>65536)throw new ApiError(status,"Invalid account response size.");data.write(buf,0,n);}}
   JSONObject result;try{result=new JSONObject(data.toString("UTF-8"));}catch(Exception e){throw new ApiError(status,"Account server returned an invalid response.");}
   if(status<200||status>=300)throw new ApiError(status,result.optString("error","Account request failed."));return result;
  }finally{c.disconnect();}
 }
}
