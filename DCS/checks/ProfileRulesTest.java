import online.bindb.droidcore.dcs.ProfileRules;
public class ProfileRulesTest {
  static int count=0;
  static void eq(String expected,String input) { if(!expected.equals(ProfileRules.validate(input))) throw new AssertionError(input); count++; }
  static void bad(String input) { try { ProfileRules.validate(input); throw new AssertionError("Accepted invalid data"); } catch(IllegalArgumentException expected) { count++; } }
  public static void main(String[] args) {
    eq("Marcel","  Marcel  "); eq("é","e\u0301"); eq("⭐","⭐"); eq("a".repeat(32),"a".repeat(32));
    bad(null);bad("");bad("   ");bad("\u00a0");bad("x\u202ey");bad("x\u0000y");bad("a".repeat(33));bad("\uD800");
    System.out.println(count + " profile validation checks passed");
  }
}
