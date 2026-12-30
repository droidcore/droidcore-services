package online.bindb.droidcore.dcs;

import android.content.Intent;
import android.widget.EditText;

/** A form that takes a one-time code from the website, typed, pasted or scanned. */
abstract class CodePage extends SettingsPage {
    private static final int SCAN = 436;
    /** Text before the 43 random characters, such as "dc_activate_". */
    protected abstract String prefix();

    EditText codeField(int label) {
        EditText code = field(R.id.code, label, PASSWORD, null);
        secondary(R.string.scan_code, () -> openForResult(new Intent(this, ActivationScannerActivity.class).putExtra(ActivationScannerActivity.PREFIX, prefix()), SCAN));
        return code;
    }
    String takeCode(EditText field) {
        String value = field.getText().toString().trim();
        return value.matches(prefix() + "[A-Za-z0-9_-]{43}") ? value : invalid(field, R.string.error_code);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        String code = request == SCAN && result == RESULT_OK && data != null ? data.getStringExtra(ActivationScannerActivity.RESULT) : null;
        if (code != null) draft(R.id.code, code);
    }
}
