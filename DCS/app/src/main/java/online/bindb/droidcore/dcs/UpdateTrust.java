package online.bindb.droidcore.dcs;

import android.util.Base64;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Locale;

/** Trust anchors are public only. No signing material exists in the APK. */
public final class UpdateTrust {
    public static final String APP_SIGNER = "d3de2bef394be249c6ec67a48976adf2d937a8412953e4ade6de0638972d2b98";
    private static final String OTA_PUBLIC_KEY = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAknz6cpPIscbSSWNcbALt1O6gvBFIPeuyYdVu8JJ8ztKUmmplVMDgbnfDfYSOk3xJp4zdLO02hLhQnOI9hxVSVVQsaDA6H2eSpPsMLMdJijCcmHoXnbyKVIf1yARpKCnTmc1mU9z2x9QU/KWfYcuzeDglg7022sqHLJdks6pI9AD3eBN+Cz4oi0WmTKgDprRN6Uk7ozqZB2kgeWSNzv7pH7ZqfRSsDH7cmq861FQCrUR0snr16J/uGEUh/ccq2CyIKC9gsJ+CfKxLcQ8d66UIwKinvXWI7FCBoCMeFsLvcgzaG9B6M99pUP5k3L9j3ues8jJHjY2dTsOky3FqCPJoD7TaSSku3yc+7CuJEFp0iuqDfmcCvc7kdeESADpjX/HRIOGzqxZJICdBHffhOcrYUClZbu+SwfgGU/yzbdiUY3RXh+7BCooi5IFZwVEMkvdNsPkzWVk9EShuKKx3UCE/G4CUT+VpW/MMB1mpK1sbzOa6kRCC1f/UFSWkzQt3iMYtAgMBAAE=";
    private UpdateTrust() {}
    public static boolean validTag(String tag) {
        return tag != null && tag.matches("v(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})");
    }
    public static boolean validHash(String h) { return h != null && h.matches("[0-9a-f]{64}"); }
    public static boolean validCandidate(String tag,String version,long code,long current,String pkg,String name,long size,String hash) {
        return validTag(tag) && tag.substring(1).equals(version) && code>current && code>0 && code<=Integer.MAX_VALUE &&
            "online.bindb.droidcore.dcs".equals(pkg) && ("DroidCoreServices-"+tag+".apk").equals(name) &&
            size>0 && size<=20L*1024*1024 && validHash(hash);
    }
    public static boolean verify(byte[] bytes,byte[] sig) throws Exception {
        return verifyWithKey(bytes,sig,Base64.decode(OTA_PUBLIC_KEY,Base64.NO_WRAP));
    }
    public static boolean verifyWithKey(byte[] bytes,byte[] sig,byte[] key) throws Exception {
        Signature verifier=Signature.getInstance("SHA256withRSA");
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key)));
        verifier.update(bytes);try{return verifier.verify(sig);}catch(java.security.SignatureException invalid){return false;}
    }
    public static String hex(byte[] b) {StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v & 255));return s.toString();}
    public static String sha256(byte[] b) throws Exception {return hex(MessageDigest.getInstance("SHA-256").digest(b));}
}
