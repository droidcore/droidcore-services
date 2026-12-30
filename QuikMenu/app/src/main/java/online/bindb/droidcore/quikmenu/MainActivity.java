package online.bindb.droidcore.quikmenu;

import android.app.Activity;
import android.os.Bundle;

public final class MainActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) getFragmentManager().beginTransaction().replace(android.R.id.content, new MenuFragment()).commit();
    }
}
