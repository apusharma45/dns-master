package com.slowdns.client;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.Switch;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int PROFILES = 0;
    private static final int HOME = 1;
    private static final int LOG = 2;
    private static final int INK = Color.rgb(25, 43, 39);
    private static final int MUTED = Color.rgb(73, 95, 86);
    private static final int GREEN = Color.rgb(20, 99, 79);
    private static final int SURFACE = Color.rgb(246, 249, 247);
    private static final int SELECTED = Color.rgb(223, 237, 230);

    private static final String[] TABS = {"Profiles", "Home", "Log"};
    private static final String[] KEYS = {"name", "host", "port", "dns", "ns", "key", "user"};
    private static final String[] LABELS = {
        "Profile name", "SSH host", "SSH port", "DNS resolver",
        "SlowDNS NS", "SlowDNS public key", "SSH username"
    };
    private static final String[] DEFAULTS = {
        "SG3", "sg3.vpnjantit.com", "22", "58.145.191.174",
        "ns-sg3.vpnjantit.com", "", ""
    };

    private List<String> shownEvents = Collections.emptyList();
    private static final int VPN_CONSENT = 42;
    private static final int NOTIFICATION_CONSENT = 43;
    private SlowVpnService.Options pendingConsent;
    private final EditText[] fields = new EditText[KEYS.length];
    private final Button[] tabs = new Button[TABS.length];
    private final ScrollView[] pages = new ScrollView[TABS.length];
    private SharedPreferences profile;
    private LinearLayout logEntries;
    private TextView homeProfile;
    private TextView homeEndpoint;
    private int page = HOME;
    private EditText passwordField;
    private Button connectButton;
    private TextView connectionStatus;
    private ImageButton settingsButton;
    private final android.os.Handler monitor = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() {
            refreshServiceState();
            monitor.postDelayed(this, 500);
        }
    };
    private boolean canSwipe;
    private float startX;
    private float startY;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        profile = getSharedPreferences("slowdns_profile", MODE_PRIVATE);
        getWindow().setStatusBarColor(SURFACE);
        getWindow().setNavigationBarColor(SURFACE);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        LinearLayout root = column();
        root.setBackgroundColor(SURFACE);
        setContentView(root);
        TextView title = text("SlowDNS", 24, INK, true);
        title.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, dp(16), 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        settingsButton = new ImageButton(this);
        settingsButton.setImageResource(com.slowdns.client.R.drawable.ic_settings);
        settingsButton.setContentDescription("Connection settings");
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        settingsButton.setBackgroundResource(ripple.resourceId);
        settingsButton.setOnClickListener(view -> showSettings());
        header.addView(settingsButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        android.widget.FrameLayout content = new android.widget.FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout[] bodies = {buildProfiles(), buildHome(), buildLog()};
        for (int i = 0; i < pages.length; i++) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.addView(bodies[i]);
            content.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -1));
            pages[i] = scroll;
        }

        LinearLayout navigation = new LinearLayout(this);
        navigation.setPadding(dp(12), dp(4), dp(12), dp(8));
        for (int i = 0; i < tabs.length; i++) {
            final int destination = i;
            tabs[i] = button(TABS[i], SELECTED, INK, () -> show(destination));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, dp(48), 1);
            layout.setMargins(dp(3), 0, dp(3), 0);
            navigation.addView(tabs[i], layout);
        }
        root.addView(navigation);
        updateProfile();
        show(state == null ? HOME : state.getInt("page", HOME));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page);
    }

    private LinearLayout buildHome() {
        LinearLayout body = body();
        LinearLayout summary = card();
        summary.addView(text("Selected profile", 14, MUTED, false));
        homeProfile = text("", 21, INK, true);
        homeEndpoint = text("", 15, MUTED, false);
        summary.addView(homeProfile);
        summary.addView(homeEndpoint);
        summary.addView(button("Edit profile", SELECTED, INK, () -> show(PROFILES)),
            new LinearLayout.LayoutParams(-1, dp(48)));
        body.addView(summary);

        LinearLayout hero = card();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        connectionStatus = text("Disconnected", 28, INK, true);
        connectionStatus.setGravity(Gravity.CENTER);
        hero.addView(connectionStatus);
        TextView subtitle = text("SlowDNS over SSH", 15, MUTED, false);
        subtitle.setGravity(Gravity.CENTER);
        hero.addView(subtitle);
        connectButton = button("Connect", GREEN, Color.WHITE, this::toggleConnection);
        LinearLayout.LayoutParams connectLayout = new LinearLayout.LayoutParams(-1, dp(58));
        connectLayout.setMargins(0, dp(24), 0, dp(12));
        hero.addView(connectButton, connectLayout);
        LinearLayout.LayoutParams heroLayout = new LinearLayout.LayoutParams(-1, -2);
        heroLayout.setMargins(0, dp(16), 0, 0);
        body.addView(hero, heroLayout);
        return body;
    }

    private void showSettings() {
        SharedPreferences preferences = getSharedPreferences("slowdns_settings", MODE_PRIVATE);
        ConnectionSettings current = SlowVpnService.loadSettings(this);
        LinearLayout form = body();
        Switch keepAlive = new Switch(this);
        keepAlive.setText("SSH keep-alive");
        keepAlive.setChecked(current.keepAlive());
        form.addView(keepAlive, new LinearLayout.LayoutParams(-1, dp(52)));
        Switch wakeLock = new Switch(this);
        wakeLock.setText("Wake lock (screen-off connection)");
        wakeLock.setChecked(current.wakeLock());
        form.addView(wakeLock, new LinearLayout.LayoutParams(-1, dp(52)));
        EditText retryLimit = addField(form, "Retry limit (0 = unlimited)",
            Integer.toString(current.retryLimit()), InputType.TYPE_CLASS_NUMBER);
        EditText retryWait = addField(form, "Retry wait (seconds)",
            Integer.toString(current.retryWaitSeconds()), InputType.TYPE_CLASS_NUMBER);
        form.addView(text("Retry wait stays fixed. The retry count resets after 30 seconds connected. "
            + "Saved changes apply on your next connection.", 13, MUTED, false));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle("Connection settings").setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(view -> {
                int limit;
                int wait;
                try {
                    limit = Integer.parseInt(retryLimit.getText().toString().trim());
                    if (limit < 0 || limit > 100) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    retryLimit.setError("Enter 0 to 100");
                    return;
                }
                try {
                    wait = Integer.parseInt(retryWait.getText().toString().trim());
                    if (wait < 1 || wait > 60) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    retryWait.setError("Enter 1 to 60 seconds");
                    return;
                }
                preferences.edit().putBoolean("keep_alive", keepAlive.isChecked())
                    .putBoolean("wake_lock", wakeLock.isChecked())
                    .putInt("retry_limit", limit).putInt("retry_wait_seconds", wait).apply();
                addEvent("Connection settings saved; apply on next connection");
                dialog.dismiss();
            }));
        dialog.show();
    }

    private LinearLayout buildProfiles() {
        LinearLayout body = body();
        body.addView(text("Profiles", 28, INK, true));
        LinearLayout form = card();
        for (int i = 0; i < fields.length; i++) {
            int type = i == 2 ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT;
            fields[i] = addField(form, LABELS[i], value(i), type);
        }
        passwordField = addField(form, "SSH password", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(text("Password stays on this screen for the current session.", 13, MUTED, false));
        form.addView(button("Save profile", GREEN, Color.WHITE, this::saveProfile),
            new LinearLayout.LayoutParams(-1, dp(50)));
        body.addView(form);
        return body;
    }

    private LinearLayout buildLog() {
        LinearLayout body = body();
        body.addView(text("Connection log", 28, INK, true));
        body.addView(button("Clear log", SELECTED, INK, () -> {
            SlowVpnService.clearLog();
            updateLog();
        }), new LinearLayout.LayoutParams(-1, dp(48)));
        logEntries = card();
        body.addView(logEntries);
        return body;
    }

    private EditText addField(LinearLayout form, String label, String value, int type) {
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        input.setSingleLine();
        input.setInputType(type);
        input.setText(value);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        TextView caption = text(label, 14, MUTED, false);
        caption.setLabelFor(input.getId());
        form.addView(caption);
        form.addView(input, new LinearLayout.LayoutParams(-1, dp(48)));
        return input;
    }

    private String value(int index) {
        return profile.getString(KEYS[index], DEFAULTS[index]);
    }

    private void saveProfile() {
        for (int i = 0; i < 2; i++) {
            if (fields[i].getText().toString().trim().isEmpty()) {
                fields[i].setError("Required");
                fields[i].requestFocus();
                return;
            }
        }
        String port = fields[2].getText().toString().trim();
        try {
            int number = Integer.parseInt(port);
            if (number < 1 || number > 65535) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            fields[2].setError("Enter a port from 1 to 65535");
            fields[2].requestFocus();
            return;
        }
        SharedPreferences.Editor editor = profile.edit();
        for (int i = 0; i < fields.length; i++) {
            editor.putString(KEYS[i], fields[i].getText().toString().trim());
        }
        editor.apply();
        updateProfile();
        addEvent("Profile saved");
        show(HOME);
    }

    private void toggleConnection() {
        if (SlowVpnService.active()) {
            startService(new Intent(this, SlowVpnService.class).setAction(SlowVpnService.STOP));
            return;
        }
        if (pendingConsent != null) return;
        String host = value(1);
        int port = Integer.parseInt(value(2));
        String resolver = value(3);
        if (resolver.contains(":") && !resolver.startsWith("[")) resolver = "[" + resolver + "]";
        if (!resolver.contains(":") || resolver.endsWith("]")) resolver += ":53";
        String ns = value(4);
        String key = value(5);
        String user = value(6);
        String password = passwordField.getText().toString();
        if (value(3).isEmpty() || ns.isEmpty() || user.isEmpty() || password.isEmpty()
            || !key.matches("[0-9a-fA-F]{64}")) {
            addEvent("Save the resolver, NS, full SlowDNS public key and SSH username. Enter the SSH password.");
            show(PROFILES);
            android.widget.Toast.makeText(this, "Complete the profile fields and enter the password.",
                android.widget.Toast.LENGTH_LONG).show();
            return;
        }

        pendingConsent = new SlowVpnService.Options(value(0), host, port, resolver, ns, key,
            user, password);
        Intent consent = VpnService.prepare(this);
        if (consent == null) startVpn();
        else startActivityForResult(consent, VPN_CONSENT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != VPN_CONSENT) return;
        if (result == RESULT_OK && pendingConsent != null) {
            startVpn();
        } else {
            pendingConsent = null;
            addEvent(result == RESULT_OK ? "VPN permission granted. Re-enter the password and tap Connect."
                : "VPN permission was declined");
        }
    }

    private void startVpn() {
        if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
            && !profile.getBoolean("notification_requested", false)) {
            profile.edit().putBoolean("notification_requested", true).apply();
            requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS},
                NOTIFICATION_CONSENT);
            return;
        }
        SlowVpnService.queue(pendingConsent);
        pendingConsent = null;
        try {
            startForegroundService(new Intent(this, SlowVpnService.class).setAction(SlowVpnService.START));
            addEvent("Connect requested");
            show(LOG);
        } catch (RuntimeException failure) {
            SlowVpnService.dropRequest();
            addEvent("Android could not start the VPN service");
            show(LOG);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == NOTIFICATION_CONSENT && pendingConsent != null) {
            if (results.length == 0 || results[0] != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                addEvent("VPN notifications are disabled. Enable them in Android app notification settings.");
            }
            startVpn();
        }
    }

    private void refreshServiceState() {
        String status = SlowVpnService.status();
        if (!android.text.TextUtils.equals(connectionStatus.getText(), status)) connectionStatus.setText(status);
        String action = SlowVpnService.active() ? (status.equals("Connected") ? "Disconnect" : "Cancel") : "Connect";
        if (!android.text.TextUtils.equals(connectButton.getText(), action)) connectButton.setText(action);
        connectButton.setEnabled(!SlowVpnService.stopping());
        if (page == LOG && !shownEvents.equals(SlowVpnService.logSnapshot())) updateLog();
    }

    @Override protected void onStart() {
        super.onStart();
        monitor.post(refresh);
    }

    @Override protected void onStop() {
        monitor.removeCallbacks(refresh);
        super.onStop();
    }

    private void updateProfile() {
        homeProfile.setText(value(0));
        homeEndpoint.setText(value(1) + ":" + value(2));
    }

    private void addEvent(String message) {
        SlowVpnService.log(message);
        if (page == LOG) updateLog();
    }

    private void updateLog() {
        shownEvents = SlowVpnService.logSnapshot();
        logEntries.removeAllViews();
        if (shownEvents.isEmpty()) {
            logEntries.addView(text("Connection events will appear here.", 15, MUTED, false));
        }
        for (String event : shownEvents) {
            TextView line = text(event, 15, INK, false);
            line.setPadding(0, dp(8), 0, dp(8));
            logEntries.addView(line);
        }
    }

    private void show(int destination) {
        if (destination != page && getCurrentFocus() instanceof EditText) {
            View focus = getCurrentFocus();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        page = destination;
        settingsButton.setVisibility(page == HOME ? View.VISIBLE : View.INVISIBLE);
        for (int i = 0; i < pages.length; i++) {
            boolean selected = i == page;
            pages[i].setVisibility(selected ? View.VISIBLE : View.GONE);
            tabs[i].setSelected(selected);
            tabs[i].setBackgroundTintList(ColorStateList.valueOf(selected ? SELECTED : SURFACE));
        }
        if (page == LOG) updateLog();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            canSwipe = event.getPointerCount() == 1 && !(getCurrentFocus() instanceof EditText);
            startX = event.getX();
            startY = event.getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
            || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            canSwipe = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP && canSwipe) {
            float dx = event.getX() - startX;
            float dy = event.getY() - startY;
            canSwipe = false;
            if (Math.abs(dx) > dp(55) && Math.abs(dx) > 1.4f * Math.abs(dy)) {
                int destination = page + (dx < 0 ? 1 : -1);
                if (destination >= PROFILES && destination <= LOG) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    show(destination);
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout body() {
        LinearLayout layout = column();
        layout.setPadding(dp(20), dp(12), dp(20), dp(24));
        return layout;
    }

    private LinearLayout card() {
        LinearLayout layout = column();
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.WHITE);
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), Color.rgb(219, 229, 224));
        layout.setBackground(background);
        return layout;
    }

    private TextView text(String content, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private Button button(String label, int background, int foreground, Runnable onClick) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(foreground);
        button.setBackgroundTintList(ColorStateList.valueOf(background));
        button.setOnClickListener(view -> onClick.run());
        return button;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
