package online.bindb.droidcore.dcs;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** JSON over HTTPS to the one DroidCore account service. */
final class AccountApi {
    static final String BASE_URL = BuildConfig.ACCOUNT_API;
    static final String WEBSITE = "https://bindb.online/droidcore-account/account";
    private static final int MAX_RESPONSE = 65536;

    /** The service answered and refused. The message is safe to show. */
    static final class ApiError extends Exception {
        final int status;
        ApiError(int status, String text) {
            super(text);
            this.status = status;
        }
    }

    private AccountApi() {}

    static JSONObject request(String path, JSONObject body, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URI(BASE_URL + path).toURL().openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", "application/json");
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            }
            int status = c.getResponseCode();
            if (status >= 300 && status < 400) throw new ApiError(status, "DroidCore sent an unexpected reply.");
            InputStream raw = status >= 400 ? c.getErrorStream() : c.getInputStream();
            JSONObject result = parse(raw, status);
            if (status < 200 || status >= 300) throw new ApiError(status, result.optString("error", "DroidCore refused the request."));
            return result;
        } finally {
            c.disconnect();
        }
    }

    private static JSONObject parse(InputStream raw, int status) throws Exception {
        if (raw == null) throw new ApiError(status, "DroidCore sent an empty reply.");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = raw) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (data.size() + n > MAX_RESPONSE) throw new ApiError(status, "DroidCore sent an unexpected reply.");
                data.write(buffer, 0, n);
            }
        }
        try {
            return new JSONObject(data.toString("UTF-8"));
        } catch (org.json.JSONException e) {
            throw new ApiError(status, "DroidCore sent an unexpected reply.");
        }
    }
}
