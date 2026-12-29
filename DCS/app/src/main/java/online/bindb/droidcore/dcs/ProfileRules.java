package online.bindb.droidcore.dcs;

import java.text.Normalizer;

public final class ProfileRules {
    private ProfileRules() {}
    public static String validate(String input) {
        if (input == null) throw new IllegalArgumentException("Enter a display name.");
        String name = Normalizer.normalize(input.trim(), Normalizer.Form.NFC);
        int count = name.codePointCount(0, name.length());
        if (count < 1 || count > 32 || name.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)))
            throw new IllegalArgumentException("Use 1–32 visible characters.");
        if (name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE))
            throw new IllegalArgumentException("Control and invisible formatting characters are not allowed.");
        return name;
    }
}
