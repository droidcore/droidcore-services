package online.bindb.droidcore.dcs;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The apps that belong to DroidCore but aren't part of the phone's system: F-Droid, Messages and Video.
 * Each download must carry its publisher's own signature. Android always asks before it installs one.
 */
final class Suite {
    enum App {
        FDROID("org.fdroid.fdroid", R.string.app_fdroid, R.string.app_fdroid_summary, 24, "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"),
        MESSAGES("com.droidcore.messagecore", R.string.app_messages, R.string.app_messages_summary, 29, UpdateTrust.APP_SIGNER),
        VIDEO("com.droidcore.corevid", R.string.app_video, R.string.app_video_summary, 29, UpdateTrust.APP_SIGNER);

        final String id, signer;
        final int name, summary, minSdk;
        App(String id, int name, int summary, int minSdk, String signer) {
            this.id = id;
            this.name = name;
            this.summary = summary;
            this.minSdk = minSdk;
            this.signer = signer;
        }
    }
    static final String INSTALLED = "online.bindb.droidcore.dcs.INSTALLED";
    private static final long MAX_APK = 80L * 1024 * 1024;
    private static final String FDROID_APK = "https://f-droid.org/F-Droid.apk";
    private Suite() {}

    static boolean fits(App app) { return Build.VERSION.SDK_INT >= app.minSdk; }
    static boolean installed(Context c, String id) {
        try {
            c.getPackageManager().getPackageInfo(id, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
    /** Installed and signed by its real publisher. Only then may it receive a repository key. */
    static boolean genuine(Context c, App app) {
        try {
            return app.signer.equals(UpdateClient.signer(c.getPackageManager().getPackageInfo(app.id, UpdateClient.flags())));
        } catch (Exception e) {
            return false;
        }
    }

    // --- Download --------------------------------------------------------

    static boolean trustedHost(URL url) {
        return UpdateClient.validHost(url) || "https".equals(url.getProtocol()) && url.getUserInfo() == null && (url.getPort() == -1 || url.getPort() == 443) && "f-droid.org".equals(url.getHost());
    }
    /** The newest official release with a file for one of these processors, or null. */
    static String newest(JSONArray releases, String[] abis, String project, String file) throws org.json.JSONException {
        Pattern version = Pattern.compile("v(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})");
        long best = -1;
        String address = null;
        for (int n = 0; n < releases.length(); n++) {
            JSONObject release = releases.getJSONObject(n);
            String tag = release.optString("tag_name");
            Matcher m = version.matcher(tag);
            JSONArray assets = release.optJSONArray("assets");
            if (release.optBoolean("draft") || assets == null || !m.matches()) continue;
            long value = Long.parseLong(m.group(1)) * 100000000L + Long.parseLong(m.group(2)) * 10000L + Long.parseLong(m.group(3));
            if (value <= best) continue;
            search:
            for (String abi : abis) {
                String wanted = file + "-" + tag + "-" + abi + ".apk";
                for (int i = 0; i < assets.length(); i++) if (wanted.equals(assets.getJSONObject(i).optString("name"))) {
                    best = value;
                    address = "https://github.com/droidcore/" + project + "/releases/download/" + tag + "/" + wanted;
                    break search;
                }
            }
        }
        return address;
    }
    private static String newest(Context c, String project, String file) throws Exception {
        byte[] list;
        // GitHub answers 404 for a project that isn't public yet.
        try { list = UpdateClient.read("https://api.github.com/repos/droidcore/" + project + "/releases?per_page=10", 512 * 1024); }
        catch (java.io.FileNotFoundException e) { return null; }
        return newest(new JSONArray(new String(list, StandardCharsets.UTF_8)), Build.SUPPORTED_ABIS, project, file);
    }
    /** Downloads and checks one app. No account, device or usage information is sent. */
    static File download(Context c, App app) throws Exception {
        String address = app == App.FDROID ? FDROID_APK : app == App.MESSAGES ? newest(c, "messagecore", "DroidCoreMessages") : newest(c, "corevid", "DroidCoreVideo");
        if (address == null) throw new IllegalArgumentException(c.getString(R.string.apps_no_file));
        File dir = new File(c.getCacheDir(), "suite");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No cache folder");
        File file = new File(dir, app.id + ".apk");
        fetch(address, file);
        PackageInfo info = c.getPackageManager().getPackageArchiveInfo(file.getPath(), UpdateClient.flags());
        if (info == null || !app.id.equals(info.packageName) || !app.signer.equals(UpdateClient.signer(info))) {
            file.delete();
            throw new IllegalArgumentException(c.getString(R.string.apps_wrong_signature));
        }
        return file;
    }
    private static void fetch(String address, File file) throws IOException {
        URL url = new URL(address);
        for (int hops = 0; hops < 5; hops++) {
            if (!trustedHost(url)) throw new IOException("Untrusted host");
            HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "DroidCore-Update/1");
            try {
                int status = c.getResponseCode();
                if (status >= 300 && status < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(url, c.getHeaderField("Location"));
                    continue;
                }
                if (status != 200) throw new IOException("HTTP " + status);
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(file)) { copy(in, out); }
                return;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }
    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(buffer)) != -1; ) {
            total += n;
            if (total > MAX_APK) throw new IOException("Too large");
            out.write(buffer, 0, n);
        }
    }

    // --- Install ---------------------------------------------------------

    /** Hands a checked file to Android. The answer arrives as an {@link #INSTALLED} broadcast inside this app. */
    static void install(Context c, App app, File file) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.id);
        params.setSize(file.length());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("base.apk", 0, file.length())) {
                copy(in, out);
                session.fsync(out);
            }
            // Android fills in the result, so this one has to be mutable. It can only reach this app.
            Intent done = new Intent(INSTALLED).setPackage(c.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        } finally {
            file.delete();
        }
    }

    // --- F-Droid ---------------------------------------------------------

    /** Opens F-Droid with a repository filled in. F-Droid shows it and asks before adding it. */
    static Intent repository(String address, String fingerprint, String ticket) {
        String user = ticket == null ? "" : "droidcore:" + ticket + "@";
        return new Intent(Intent.ACTION_VIEW, Uri.parse("fdroidrepos://" + user + address.substring("https://".length()) + "?fingerprint=" + fingerprint));
    }
}
