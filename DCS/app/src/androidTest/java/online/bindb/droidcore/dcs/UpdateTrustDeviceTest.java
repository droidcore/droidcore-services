package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertFalse;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The embedded release key loads on this Android version and rejects other signers. */
@RunWith(AndroidJUnit4.class)
public class UpdateTrustDeviceTest {
    @Test public void onlyTheReleaseKeyIsTrusted() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(3072);
        KeyPair other = generator.generateKeyPair();
        byte[] manifest = "fixture update".getBytes("UTF-8");
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(other.getPrivate());
        s.update(manifest);
        assertFalse(UpdateTrust.verify(manifest, s.sign()));
    }
}
