import online.bindb.droidcore.dcs.UpdateTrust;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.nio.charset.StandardCharsets;

public class UpdateTrustTest {
    static int checks;
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
    public static void main(String[] args)throws Exception {
        String hash="a".repeat(64),pkg="online.bindb.droidcore.dcs",name="DroidCoreServices-v0.1.2.apk";
        check(UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,pkg,name,123,hash),"valid version and package");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",16,16,pkg,name,123,hash),"reject equal versionCode");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",15,16,pkg,name,123,hash),"reject rollback");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.3",17,16,pkg,name,123,hash),"reject tag mismatch");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,"unrelated.app",name,123,hash),"reject different package");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,pkg,"../../bad.apk",123,hash),"reject arbitrary asset path");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,pkg,name,21L*1024*1024,hash),"reject excessive size");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,pkg,name,0,hash),"reject empty APK");
        check(!UpdateTrust.validCandidate("v0.1.2","0.1.2",17,16,pkg,name,123,"wrong hash"),"reject invalid digest");
        check(!UpdateTrust.validTag("v01.1.2")&&!UpdateTrust.validTag("../v0.1.2")&&!UpdateTrust.validTag("v0.1.2?x"),"reject malformed release tag");
        var generator=KeyPairGenerator.getInstance("RSA");generator.initialize(2048);var pair=generator.generateKeyPair();var attacker=generator.generateKeyPair();byte[] manifest="fixture update".getBytes(StandardCharsets.UTF_8);var signature=Signature.getInstance("SHA256withRSA");signature.initSign(pair.getPrivate());signature.update(manifest);byte[] signed=signature.sign();
        check(UpdateTrust.verifyWithKey(manifest,signed,pair.getPublic().getEncoded()),"valid fixture signature");
        check(!UpdateTrust.verifyWithKey("changed".getBytes(StandardCharsets.UTF_8),signed,pair.getPublic().getEncoded()),"reject tampered manifest");
        check(!UpdateTrust.verifyWithKey(manifest,signed,attacker.getPublic().getEncoded()),"reject other signer");
        check(!UpdateTrust.verify(manifest,signed),"reject non-release key");
        check(UpdateTrust.sha256("abc".getBytes(StandardCharsets.UTF_8)).equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),"SHA256 exact");
        System.out.println(checks+" update trust checks passed.");
    }
}
