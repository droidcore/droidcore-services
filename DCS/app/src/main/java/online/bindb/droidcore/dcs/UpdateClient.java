package online.bindb.droidcore.dcs;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;

/** No account token, identity, or device metadata is sent to GitHub. */
final class UpdateClient {
    private static final String REPO="https://github.com/droidcore/droidcore-services/releases/download/";
    private static final String LIST="https://api.github.com/repos/droidcore/droidcore-services/releases?per_page=10";
    static final String APK="verified-dcs-update.apk";
    static final class Candidate {
        final String tag,version,name,hash; final long code,size;
        Candidate(String t,JSONObject j) throws Exception {tag=t;version=j.getString("version");name=j.getString("apk");hash=j.getString("sha256");code=j.getLong("versionCode");size=j.getLong("size");}
    }
    static boolean releaseSigned(Context c) {
        try{return UpdateTrust.APP_SIGNER.equals(signer(c.getPackageManager().getPackageInfo(c.getPackageName(),flags())));}catch(Exception e){return false;}
    }
    static long current(Context c)throws Exception {PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    static int flags(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
    static String signer(PackageInfo p)throws Exception {
        if(p==null)return "";
        android.content.pm.Signature[] signatures=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):p.signatures;
        return signatures!=null&&signatures.length==1?UpdateTrust.sha256(signatures[0].toByteArray()):"";
    }
    static boolean validHost(URL url) {
        String h=url.getHost();return "https".equals(url.getProtocol())&&url.getUserInfo()==null&&(url.getPort()==-1||url.getPort()==443)&&
            ("api.github.com".equals(h)||"github.com".equals(h)||"release-assets.githubusercontent.com".equals(h)||"objects.githubusercontent.com".equals(h)||"github-releases.githubusercontent.com".equals(h));
    }
    static byte[] read(String address,int max)throws Exception {
        URL url=new URL(address);
        for(int hops=0;hops<5;hops++){
            if(!validHost(url))throw new IOException("Untrusted update host");
            HttpsURLConnection con=(HttpsURLConnection)url.openConnection();con.setInstanceFollowRedirects(false);con.setConnectTimeout(12000);con.setReadTimeout(20000);con.setRequestProperty("User-Agent","DroidCore-Update/1");
            try {
                int status=con.getResponseCode();if(status>=300&&status<400){String location=con.getHeaderField("Location");if(location==null)throw new IOException("Missing redirect");url=new URL(url,location);continue;}
                if(status==404)throw new java.io.FileNotFoundException();
                if(status!=200)throw new IOException("Update server returned HTTP "+status);
                long length=con.getContentLengthLong();if(length>max)throw new IOException("Update exceeds limit");
                try(InputStream in=con.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>max)throw new IOException("Update exceeds limit");out.write(buf,0,n);}return out.toByteArray();
                }
            }finally{con.disconnect();}
        }throw new IOException("Too many redirects");
    }
    static Candidate check(Context c)throws Exception {
        if(!releaseSigned(c))throw new SecurityException("This installer is not on the public release signing channel.");
        long current=current(c);Candidate best=null;JSONArray releases=new JSONArray(new String(read(LIST,512*1024),StandardCharsets.UTF_8));
        for(int i=0;i<Math.min(releases.length(),10);i++){
            JSONObject r=releases.getJSONObject(i);String tag=r.getString("tag_name");if(r.optBoolean("draft")||!UpdateTrust.validTag(tag))continue;
            JSONArray assets=r.optJSONArray("assets");boolean manifest=false,sig=false,apk=false;if(assets==null)continue;
            for(int j=0;j<assets.length();j++){
                JSONObject a=assets.getJSONObject(j);if(!"uploaded".equals(a.optString("state")))continue;String n=a.optString("name");
                if(n.equals("dcs-update.json"))manifest=true;else if(n.equals("dcs-update.sig"))sig=true;else if(n.equals("DroidCoreServices-"+tag+".apk"))apk=true;
            }
            if(!manifest||!sig||!apk)continue;
            byte[] data=read(REPO+tag+"/dcs-update.json",16384),signature=read(REPO+tag+"/dcs-update.sig",4096);
            if(!UpdateTrust.verify(data,signature))throw new IllegalArgumentException("The release signature is not valid. Nothing was installed.");
            JSONObject m=new JSONObject(new String(data,StandardCharsets.UTF_8));Candidate found=new Candidate(tag,m);
            if(m.optInt("schema")!=1||!UpdateTrust.validCandidate(tag,found.version,found.code,current,m.optString("package"),found.name,found.size,found.hash))continue;
            if(best==null||found.code>best.code)best=found;
        }return best;
    }
    static File download(Context c,Candidate candidate)throws Exception {
        if(!releaseSigned(c)||candidate.code<=current(c))throw new SecurityException("Update channel or version mismatch");
        byte[] apk=read(REPO+candidate.tag+"/"+candidate.name,(int)candidate.size);
        if(apk.length!=candidate.size||!UpdateTrust.sha256(apk).equals(candidate.hash))throw new IllegalArgumentException("The download does not match the signed release. Nothing was installed.");
        File dir=new File(c.getCacheDir(),"verified-update");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Cannot create update cache");
        File dest=new File(dir,APK),temp=File.createTempFile("dcs-",".apk",dir);
        try {
            try(FileOutputStream out=new FileOutputStream(temp)){out.write(apk);out.getFD().sync();}
            PackageInfo p=c.getPackageManager().getPackageArchiveInfo(temp.getAbsolutePath(),flags());
            long code=p==null?-1:Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
            if(p==null||!c.getPackageName().equals(p.packageName)||code!=candidate.code||!candidate.version.equals(p.versionName)||!UpdateTrust.APP_SIGNER.equals(signer(p)))throw new IllegalArgumentException("The app in this release has the wrong name, version or signature. Nothing was installed.");
            if(!temp.renameTo(dest))throw new IOException("Cannot stage update");return dest;
        }finally{temp.delete();}
    }
}
