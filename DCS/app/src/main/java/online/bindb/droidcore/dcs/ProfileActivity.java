package online.bindb.droidcore.dcs;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.net.Uri;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** Profile picture and display name. */
public final class ProfileActivity extends AccountPage {
    private static final int PICK = 610;
    private static final class Model { boolean loaded; Bitmap picture; }
    private Model m() { return model(Model::new); }

    @Override protected boolean loaded() { return m().loaded; }
    @Override protected void load() { exchange("load", null); }
    private void exchange(String tag, JSONObject change) {
        Model m = m();
        run(tag, () -> {
            JSONObject profile = account.call("/v1/profile", change);
            account.refresh(profile.getJSONObject("account"));
            CoreProvider.changed(this);
            byte[] jpeg = profile.isNull("avatar_jpeg") ? null : Base64.decode(profile.getString("avatar_jpeg"), Base64.DEFAULT);
            Bitmap picture = jpeg == null ? null : BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            return () -> {
                m.picture = picture;
                m.loaded = true;
                draft(R.id.display_name, account.name());
            };
        });
    }
    @Override protected void content() {
        ImageView image = new ImageView(this);
        if (m().picture != null) {
            image.setImageBitmap(m().picture);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        } else {
            image.setImageResource(R.drawable.ic_account);
            image.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.dc_secondary)));
            image.setPadding(dp(20), dp(20), dp(20), dp(20));
        }
        image.setBackgroundColor(getColor(R.color.dc_field));
        image.setContentDescription(getString(m().picture == null ? R.string.no_picture : R.string.your_picture));
        image.setClipToOutline(true);
        image.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(88), dp(88));
        lp.gravity = Gravity.START;
        lp.setMargins(edge(), dp(8), edge(), 0);
        body().addView(image, lp);
        secondary(m().picture == null ? R.string.add_picture : R.string.change_picture, () -> openForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK));
        if (m().picture != null) destructive(R.string.remove_picture, () -> send("picture_removed", "avatar_jpeg", JSONObject.NULL));
        EditText name = field(R.id.display_name, R.string.display_name, TEXT, null);
        primary(R.string.save, () -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty() || value.codePointCount(0, value.length()) > 32) invalid(name, R.string.error_display_name);
            else send("saved", "display_name", value);
        });
    }
    private void send(String tag, String key, Object value) {
        try { exchange(tag, new JSONObject().put(key, value)); }
        catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri picked = data.getData();
        Model m = m();
        String unreadable = getString(R.string.error_picture);
        run("saved", () -> {
            String jpeg;
            try { jpeg = Avatar.encode(getContentResolver(), picked); }
            catch (Exception | OutOfMemoryError e) { throw new IllegalArgumentException(unreadable); }
            account.call("/v1/profile", new JSONObject().put("avatar_jpeg", jpeg));
            byte[] bytes = Base64.decode(jpeg, Base64.DEFAULT);
            Bitmap picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            return () -> m.picture = picture;
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (ok && !tag.equals("load")) toast(tag.equals("saved") ? R.string.saved : R.string.picture_removed);
    }
}
