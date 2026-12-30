package online.bindb.droidcore.dcs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class ProfileRulesTest {
    @Test public void normalizesAcceptedNames() {
        assertEquals("Marcel", ProfileRules.validate("  Marcel  "));
        assertEquals("é", ProfileRules.validate("e\u0301"));
        assertEquals("⭐", ProfileRules.validate("⭐"));
        assertEquals("a".repeat(32), ProfileRules.validate("a".repeat(32)));
    }
    @Test public void rejectsEmptyLongAndInvisibleNames() {
        for (String bad : new String[]{null, "", "   ", "\u00a0", "x\u202ey", "x\u0000y", "a".repeat(33), "\uD800"})
            assertThrows(IllegalArgumentException.class, () -> ProfileRules.validate(bad));
    }
}
