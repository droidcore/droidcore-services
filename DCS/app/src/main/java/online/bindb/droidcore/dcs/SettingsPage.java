package online.bindb.droidcore.dcs;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One Settings screen. Subclasses describe their content in {@link #build()}.
 * See DESIGN.md for the rules this class implements.
 */
abstract class SettingsPage extends Activity {
    /** Background work. The returned step runs on the main thread and updates the retained model. */
    interface Job { Runnable run() throws Exception; }

    /** State that outlives rotation. Never written to disk, so it may hold typed passwords. */
    private static final class Retained {
        final Handler main = new Handler(Looper.getMainLooper());
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final SparseArray<String> drafts = new SparseArray<>();
        final List<Runnable> waiting = new ArrayList<>();
        Object model;
        SettingsPage page;
        String error;
        int running, scroll;

        void deliver(Runnable result) {
            if (page != null) result.run();
            else waiting.add(result);
        }
    }

    private static final int CONFIRM_OWNER = 432;
    private static final int MAX_WIDTH = 720;

    private Retained kept;
    private String pendingOwner;
    private ScrollView scroll;
    private LinearLayout body, group;
    private ProgressBar progress;
    private TextView heading, barTitle;
    private final List<EditText> fields = new ArrayList<>();
    private final SparseArray<TextView> problems = new SparseArray<>();
    private final List<View> actions = new ArrayList<>();

    /** Add this screen's content. Called again whenever its state changes. */
    protected abstract void build();
    /** A job started with this tag finished and the screen was redrawn. */
    protected void onDone(String tag, boolean ok) {}
    /** The phone's owner passed {@link #confirmOwner}. */
    protected void onOwnerConfirmed(String tag) {}

    // --- Lifecycle -------------------------------------------------------

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        kept = (Retained) getLastNonConfigurationInstance();
        if (kept == null) kept = new Retained();
        if (state != null) pendingOwner = state.getString("pendingOwner");
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(getWindow().getDecorView().getSystemUiVisibility()
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    @Override protected void onStart() {
        super.onStart();
        kept.page = this;
        render();
        List<Runnable> ready = new ArrayList<>(kept.waiting);
        kept.waiting.clear();
        for (Runnable result : ready) result.run();
    }
    @Override protected void onStop() {
        super.onStop();
        remember();
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        if (kept.page == this) kept.page = null;
        // Started requests finish on the server either way, so let them end normally.
        if (!isChangingConfigurations()) kept.worker.shutdown();
    }
    @Override public Object onRetainNonConfigurationInstance() {
        remember();
        kept.page = null;
        return kept;
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pendingOwner", pendingOwner);
    }

    /** The screen's own state object, kept across rotation. */
    @SuppressWarnings("unchecked")
    <M> M model(Supplier<M> create) {
        if (kept.model == null) kept.model = create.get();
        return (M) kept.model;
    }

    // --- Background work -------------------------------------------------

    boolean busy() { return kept.running > 0; }
    boolean failed() { return kept.error != null; }
    String error() { return kept.error == null ? "" : kept.error; }

    void run(String tag, Job job) {
        if (busy() || kept.worker.isShutdown()) return;
        Retained r = kept;
        r.error = null;
        r.running++;
        showBusy();
        String unreachable = getString(R.string.error_unreachable);
        r.worker.execute(() -> {
            Runnable apply = null;
            String error = null;
            try {
                apply = job.run();
            } catch (AccountApi.ApiError | IllegalArgumentException e) {
                error = e.getMessage();
            } catch (Exception e) {
                error = unreachable;
            }
            Runnable then = apply;
            String message = error;
            r.main.post(() -> r.deliver(() -> {
                r.running--;
                r.error = message;
                if (then != null) then.run();
                SettingsPage page = r.page;
                if (page.isFinishing() || page.isDestroyed()) return;
                page.render();
                page.onDone(tag, message == null);
            }));
        });
    }
    void showError(String message) {
        kept.error = message;
        render();
    }
    private void showBusy() {
        if (progress == null) return;
        progress.setVisibility(busy() ? View.VISIBLE : View.INVISIBLE);
        for (View v : actions) v.setEnabled(!busy());
    }

    // --- Page scaffolding ------------------------------------------------

    private void remember() {
        for (EditText f : fields) kept.drafts.put(f.getId(), f.getText().toString());
        if (scroll != null) kept.scroll = scroll.getScrollY();
    }

    /** Rebuild the content, keeping typed text, scroll position and focus. */
    void render() {
        if (kept == null || kept.page != this) return;
        remember();
        Object focused = keyOf(getCurrentFocus());
        Object read = keyOf(accessibilityFocus(body));
        fields.clear();
        actions.clear();
        group = null;

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(getColor(R.color.dc_bg));
        shell.addView(toolbar(), new LinearLayout.LayoutParams(-1, dp(56)));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setContentDescription(getString(R.string.loading));
        shell.addView(progress, new LinearLayout.LayoutParams(-1, dp(4)));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        FrameLayout center = new FrameLayout(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, dp(24));
        int screen = getResources().getConfiguration().screenWidthDp;
        center.addView(body, new FrameLayout.LayoutParams(screen > MAX_WIDTH ? dp(MAX_WIDTH) : -1, -2, Gravity.CENTER_HORIZONTAL));
        scroll.addView(center);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        heading = text(getTitle(), 36, R.color.dc_text);
        heading.setPadding(edge(), dp(24), edge(), dp(16));
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        markHeading(heading);
        body.addView(heading);
        if (kept.error != null) banner(kept.error, true);
        build();
        endGroup();

        shell.setOnApplyWindowInsetsListener((v, i) -> applyInsets(shell, i));
        setContentView(shell);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> collapse(y));
        int position = kept.scroll;
        scroll.post(() -> {
            scroll.scrollTo(0, position);
            collapse(scroll.getScrollY());
        });
        restoreFocus(focused, read);
        showBusy();
    }
    private View toolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), 0, dp(16), 0);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setImageTintList(ColorStateList.valueOf(getColor(R.color.dc_text)));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription(getString(R.string.navigate_up));
        back.setBackgroundResource(resolve(android.R.attr.selectableItemBackgroundBorderless));
        back.setFocusable(true);
        back.setAccessibilityDelegate(asButton());
        back.setOnClickListener(v -> goBack());
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        barTitle = text(getTitle(), 20, R.color.dc_text);
        barTitle.setMaxLines(1);
        barTitle.setPadding(dp(12), 0, 0, 0);
        barTitle.setAlpha(0);
        barTitle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(barTitle, new LinearLayout.LayoutParams(0, -2, 1));
        return bar;
    }
    void goBack() { finish(); }

    private void collapse(int y) {
        float target = y > heading.getHeight() - dp(24) ? 1 : 0;
        if (barTitle.getTag() != null && (float) barTitle.getTag() == target) return;
        barTitle.setTag(target);
        if (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()) barTitle.animate().alpha(target).setDuration(120);
        else barTitle.setAlpha(target);
    }
    private WindowInsets applyInsets(View shell, WindowInsets i) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int keyboard = i.getInsets(WindowInsets.Type.ime()).bottom;
            shell.setPadding(bars.left, bars.top, bars.right, keyboard);
            scroll.setPadding(0, 0, 0, keyboard > 0 ? 0 : bars.bottom);
        } else {
            shell.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
        }
        return i;
    }

    private static Object keyOf(View v) { return v == null ? null : v.getTag(); }
    private static View accessibilityFocus(View v) {
        if (v == null) return null;
        if (v.isAccessibilityFocused()) return v;
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) {
            View found = accessibilityFocus(((ViewGroup) v).getChildAt(n));
            if (found != null) return found;
        }
        return null;
    }
    /** Rebuilding the page would otherwise send TalkBack back to the top. Only focus it already had is restored. */
    @SuppressLint("AccessibilityFocus")
    private void restoreFocus(Object focused, Object read) {
        View f = focused == null ? null : body.findViewWithTag(focused);
        if (f != null) f.requestFocus();
        View r = read == null ? null : body.findViewWithTag(read);
        if (r != null) r.post(() -> r.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    // --- Content ---------------------------------------------------------

    void paragraph(CharSequence value) {
        endGroup();
        TextView t = text(value, 14, R.color.dc_secondary);
        t.setPadding(edge(), dp(8), edge(), dp(12));
        body.addView(t);
    }
    void paragraph(int value) { paragraph(getString(value)); }

    void category(int title) {
        endGroup();
        TextView label = text(getString(title), 14, R.color.dc_primary);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(edge(), dp(24), edge(), dp(8));
        markHeading(label);
        body.addView(label);
    }

    /** An actionable preference. Pass icon 0 on sub-pages, as Settings does. */
    View row(int icon, CharSequence title, CharSequence summary, Runnable action) {
        LinearLayout row = rowFrame(title, summary);
        if (icon != 0) {
            ImageView image = new ImageView(this);
            image.setImageResource(icon);
            image.setImageTintList(ColorStateList.valueOf(getColor(R.color.dc_on_container)));
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(getColor(R.color.dc_container));
            image.setBackground(circle);
            image.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
            lp.setMarginEnd(dp(16));
            row.addView(image, 0, lp);
        }
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        row.setAccessibilityDelegate(asButton());
        actions.add(row);
        return row;
    }
    View row(int title, CharSequence summary, Runnable action) { return row(0, getString(title), summary, action); }

    /** Read-only information. */
    void info(CharSequence title, CharSequence summary) { rowFrame(title, summary).setFocusable(false); }
    void info(int title, CharSequence summary) { info(getString(title), summary); }

    void toggle(int title, int summary, boolean on, Consumer<Boolean> change) {
        LinearLayout row = rowFrame(getString(title), getString(summary));
        Switch control = new Switch(this);
        control.setChecked(on);
        control.setClickable(false);
        control.setFocusable(false);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(16));
        row.addView(control, lp);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            control.toggle();
            change.accept(control.isChecked());
        });
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(((CompoundButton) control).isChecked());
            }
        });
        actions.add(row);
    }

    private LinearLayout rowFrame(CharSequence title, CharSequence summary) {
        if (group == null) {
            group = new LinearLayout(this);
            group.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(16), 0, dp(16), dp(8));
            body.addView(group, lp);
        }
        LinearLayout row = new LinearLayout(this);
        row.setTag(title.toString());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        boolean two = summary != null && summary.length() > 0;
        row.setMinimumHeight(dp(two ? 72 : 56));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(text(title, 18, R.color.dc_text));
        if (two) copy.addView(text(summary, 14, R.color.dc_secondary));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (group.getChildCount() > 0) lp.topMargin = dp(2);
        group.addView(row, lp);
        return row;
    }
    /** Give grouped rows their shape once the first and last are known. */
    private void endGroup() {
        if (group == null) return;
        int last = group.getChildCount() - 1;
        for (int n = 0; n <= last; n++) {
            View row = group.getChildAt(n);
            float top = dp(n == 0 ? 20 : 4), bottom = dp(n == last ? 20 : 4);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(getColor(R.color.dc_surface));
            shape.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            row.setBackground(row.isClickable() ? ripple(shape) : shape);
        }
        group = null;
    }

    void banner(String message, boolean error) {
        endGroup();
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(edge(), dp(12), edge(), dp(12));
        int color = error ? R.color.dc_error : R.color.dc_primary;
        ImageView icon = new ImageView(this);
        icon.setImageResource(error ? R.drawable.ic_error : R.drawable.ic_info);
        icon.setImageTintList(ColorStateList.valueOf(getColor(color)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(24), dp(24));
        lp.setMarginEnd(dp(16));
        box.addView(icon, lp);
        TextView t = text(message, 14, error ? R.color.dc_error : R.color.dc_text);
        box.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(box);
        if (error) box.post(() -> t.announceForAccessibility(message));
    }

    Button primary(int label, Runnable action) {
        Button b = button(label, R.color.dc_on_primary, action);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(getColor(R.color.dc_primary));
        pill.setCornerRadius(dp(28));
        b.setBackground(ripple(pill));
        b.setPadding(dp(24), dp(16), dp(24), dp(16));
        b.setTextSize(16);
        b.setMinHeight(dp(56));
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginStart(edge());
        return b;
    }
    Button secondary(int label, Runnable action) { return button(label, R.color.dc_primary, action); }
    Button destructive(int label, Runnable action) { return button(label, R.color.dc_error, action); }
    private Button button(int label, int color, Runnable action) {
        endGroup();
        Button b = new Button(this);
        b.setTag(getString(label));
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
            new int[]{getColor(color) & 0x00FFFFFF | 0x80000000, getColor(color)}));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setStateListAnimator(null);
        GradientDrawable clear = new GradientDrawable();
        clear.setColor(Color.TRANSPARENT);
        clear.setCornerRadius(dp(28));
        b.setBackground(ripple(clear));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        // The label, not the invisible button edge, lines up with the text above.
        lp.setMarginStart(edge() - dp(12));
        lp.setMarginEnd(edge());
        lp.topMargin = dp(12);
        body.addView(b, lp);
        actions.add(b);
        return b;
    }

    // --- Forms -----------------------------------------------------------

    static final int TEXT = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
    static final int CODE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
    static final int PASSWORD = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;

    /** A labelled text field. Its id keeps typed text across redraws. */
    EditText field(int id, int label, int type, String autofill) {
        endGroup();
        TextView name = text(getString(label), 14, R.color.dc_secondary);
        name.setPadding(edge(), dp(16), edge(), dp(6));
        name.setLabelFor(id);
        body.addView(name);
        EditText e = new EditText(this);
        e.setId(id);
        e.setTag(getString(label));
        e.setSingleLine(true);
        e.setInputType(type);
        e.setSaveEnabled(false);
        e.setTextColor(getColor(R.color.dc_text));
        e.setTextSize(16);
        e.setMinimumHeight(dp(56));
        e.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable box = new GradientDrawable();
        box.setColor(getColor(R.color.dc_field));
        box.setCornerRadius(dp(16));
        e.setBackground(box);
        TextView problem = text("", 14, R.color.dc_error);
        problem.setPadding(edge(), dp(6), edge(), 0);
        problem.setVisibility(View.GONE);
        problems.put(id, problem);
        Runnable outline = () -> {
            boolean wrong = problem.getVisibility() == View.VISIBLE;
            box.setStroke(e.isFocused() || wrong ? dp(2) : 0, getColor(wrong ? R.color.dc_error : R.color.dc_primary));
        };
        e.setOnFocusChangeListener((v, on) -> outline.run());
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence t, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable t) {
                problem.setVisibility(View.GONE);
                outline.run();
            }
        });
        if (Build.VERSION.SDK_INT >= 26) {
            if (autofill == null) e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            else e.setAutofillHints(autofill);
        }
        e.setText(kept.drafts.get(id, ""));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(edge(), 0, edge(), 0);
        body.addView(e, lp);
        body.addView(problem);
        fields.add(e);
        return e;
    }
    /** Set what a field shows the next time the screen is drawn. */
    void draft(int id, String value) {
        kept.drafts.put(id, value);
        for (EditText f : fields) if (f.getId() == id) f.setText(value);
    }
    /** Read a password once and remove it from the screen and from memory. */
    String takePassword(EditText field) {
        String value = field.getText().toString();
        if (value.length() < 12 || value.length() > 128) return invalid(field, R.string.error_password_length);
        draft(field.getId(), "");
        return value;
    }
    String takeUsername(EditText field) {
        String value = field.getText().toString().trim();
        return value.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{2,31}") ? value : invalid(field, R.string.error_username);
    }
    /** Show an error on the field itself, and return null so callers can stop. */
    String invalid(EditText field, int message) {
        TextView problem = problems.get(field.getId());
        problem.setText(message);
        problem.setVisibility(View.VISIBLE);
        field.clearFocus();
        field.requestFocus();
        problem.announceForAccessibility(getString(message));
        return null;
    }

    // --- Dialogs and system screens --------------------------------------

    void confirm(int title, CharSequence message, int action, Runnable yes) {
        present(new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(action, (d, w) -> yes.run()).create());
    }
    /** Some platform themes capitalize dialog buttons, but Settings does not. */
    void present(AlertDialog dialog) {
        dialog.show();
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            if (dialog.getButton(which) != null) dialog.getButton(which).setAllCaps(false);
        }
    }

    /** Ask for the phone's own screen lock before a sensitive local change. */
    void confirmOwner(int purpose, String tag) {
        if (pendingOwner != null) return;
        KeyguardManager km = getSystemService(KeyguardManager.class);
        // Without a screen lock there is nothing to confirm with, and the owner must not be trapped.
        if (km == null || !km.isDeviceSecure()) { onOwnerConfirmed(tag); return; }
        Intent intent = km.createConfirmDeviceCredentialIntent(getString(R.string.confirm_owner), getString(purpose));
        pendingOwner = tag;
        if (intent == null || !openForResult(intent, CONFIRM_OWNER)) pendingOwner = null;
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CONFIRM_OWNER) return;
        String tag = pendingOwner;
        pendingOwner = null;
        // Results arrive before onStart, so wait until the screen is attached again.
        if (result == RESULT_OK && tag != null) kept.main.post(() -> { if (!isFinishing() && !isDestroyed()) onOwnerConfirmed(tag); });
    }
    boolean openForResult(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            toast(R.string.error_no_screen);
            return false;
        }
    }
    void open(Intent intent) {
        try { startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException e) { toast(R.string.error_no_screen); }
    }
    void open(Class<? extends Activity> page) { startActivity(new Intent(this, page)); }
    void browse(String url) { open(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
    void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    void copy(int label, String value, boolean secret) {
        ClipData clip = ClipData.newPlainText(getString(label), value);
        if (secret && Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        // Android 13 and later show their own confirmation.
        if (Build.VERSION.SDK_INT < 33) toast(R.string.copied);
    }

    // --- Drawing helpers -------------------------------------------------

    LinearLayout body() { endGroup(); return body; }
    int dp(float x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    int edge() { return dp(Build.VERSION.SDK_INT >= 31 ? 24 : 16); }
    TextView text(CharSequence value, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        return t;
    }
    private Drawable ripple(GradientDrawable shape) {
        GradientDrawable mask = (GradientDrawable) shape.getConstantState().newDrawable().mutate();
        mask.setColor(Color.WHITE);
        TypedValue v = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.colorControlHighlight, v, true);
        return new RippleDrawable(ColorStateList.valueOf(v.resourceId != 0 ? getColor(v.resourceId) : v.data), shape, mask);
    }
    private int resolve(int attribute) {
        TypedValue v = new TypedValue();
        getTheme().resolveAttribute(attribute, v, true);
        return v.resourceId;
    }
    private static void markHeading(TextView v) { if (Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true); }
    private static View.AccessibilityDelegate asButton() {
        return new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        };
    }
}
