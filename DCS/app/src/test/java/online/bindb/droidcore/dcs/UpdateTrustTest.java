package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import org.junit.Test;

public class UpdateTrustTest {
    private static final String HASH = "a".repeat(64), PACKAGE = "online.bindb.droidcore.dcs", APK = "DroidCoreServices-v0.1.2.apk";

    private static boolean valid(String version, long code, String name, String apk, long size, String hash) {
        return UpdateTrust.validCandidate("v0.1.2", version, code, 16, name, apk, size, hash);
    }
    @Test public void acceptsOnlyTheNewerMatchingRelease() {
        assertTrue(valid("0.1.2", 17, PACKAGE, APK, 123, HASH));
        assertFalse("same version", valid("0.1.2", 16, PACKAGE, APK, 123, HASH));
        assertFalse("downgrade", valid("0.1.2", 15, PACKAGE, APK, 123, HASH));
        assertFalse("tag mismatch", valid("0.1.3", 17, PACKAGE, APK, 123, HASH));
        assertFalse("other app", valid("0.1.2", 17, "unrelated.app", APK, 123, HASH));
        assertFalse("path in name", valid("0.1.2", 17, PACKAGE, "../../bad.apk", 123, HASH));
        assertFalse("too large", valid("0.1.2", 17, PACKAGE, APK, 21L * 1024 * 1024, HASH));
        assertFalse("empty", valid("0.1.2", 17, PACKAGE, APK, 0, HASH));
        assertFalse("bad hash", valid("0.1.2", 17, PACKAGE, APK, 123, "wrong hash"));
    }
    @Test public void rejectsMalformedTags() {
        for (String tag : new String[]{"v01.1.2", "../v0.1.2", "v0.1.2?x", null}) assertFalse(UpdateTrust.validTag(tag));
    }
    @Test public void verifiesSignatures() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair signer = generator.generateKeyPair(), attacker = generator.generateKeyPair();
        byte[] manifest = "fixture update".getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(signer.getPrivate());
        s.update(manifest);
        byte[] signed = s.sign();
        assertTrue(UpdateTrust.verifyWithKey(manifest, signed, signer.getPublic().getEncoded()));
        assertFalse("tampered", UpdateTrust.verifyWithKey("changed".getBytes(StandardCharsets.UTF_8), signed, signer.getPublic().getEncoded()));
        assertFalse("other signer", UpdateTrust.verifyWithKey(manifest, signed, attacker.getPublic().getEncoded()));
        assertFalse("not the release key", UpdateTrust.verify(manifest, signed));
    }
    @Test public void hashes() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateTrust.sha256("abc".getBytes(StandardCharsets.UTF_8)));
    }
}
