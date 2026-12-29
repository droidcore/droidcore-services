package online.bindb.droidcore.quikmenu;

public final class InstallPlan {
 public enum Services { NONE, MICROG, MINDTHEGAPPS }
 private final Services services;
 private final boolean magisk;
 public InstallPlan(Services services, boolean magisk) {
  if(services==null) throw new IllegalArgumentException("Select one services option");
  this.services=services; this.magisk=magisk;
 }
 public String json() {
  return "{\n  \"schema\": 1,\n  \"purpose\": \"manual-install-plan\",\n  \"edition\": \"max\",\n  \"services\": \""+services.name().toLowerCase(java.util.Locale.ROOT)+"\",\n  \"magisk\": "+magisk+",\n  \"auto_install\": false\n}\n";
 }
}
