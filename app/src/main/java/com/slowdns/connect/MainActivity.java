package com.slowdns.connect;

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
import android.widget.RadioButton;
import android.widget.CheckBox;
import android.widget.Switch;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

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
    private List<String> shownEvents = Collections.emptyList();
    private static final int VPN_CONSENT = 42;
    private static final int NOTIFICATION_CONSENT = 43;
    private static final int IMPORT_CONFIG = 44;
    private static final int EXPORT_CONFIG = 45;
    private SlowVpnService.Options pendingConsent;
    private final Button[] tabs = new Button[TABS.length];
    private final View[] pages = new View[TABS.length];
    private android.widget.FrameLayout content;
    private int transitionGeneration;
    private SharedPreferences uiPreferences;
    private ProfileStore profileStore;
    private ProfileBook profileBook;
    private ProfileFileTasks fileTasks;
    private ArrayList<String> exportIds;
    private boolean exportPasswords;
    private LinearLayout profileRows;
    private LinearLayout logEntries;
    private TextView homeProfile;
    private TextView homeEndpoint;
    private int page = HOME;
    private Button connectButton;
    private TextView connectionStatus;
    private TextView connectionHint;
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
        uiPreferences = getSharedPreferences("slowdns_ui", MODE_PRIVATE);
        profileStore = new ProfileStore(this);
        Object retained = getLastNonConfigurationInstance();
        fileTasks = retained instanceof ProfileFileTasks tasks ? tasks : new ProfileFileTasks();
        if (state != null) {
            exportIds = state.getStringArrayList("export_ids");
            exportPasswords = state.getBoolean("export_passwords");
        }
        try {
            profileBook = profileStore.load();
        } catch (java.io.IOException | java.security.GeneralSecurityException failure) {
            LinearLayout error = body();
            error.addView(text("Could not open saved profiles. Your data has been kept.", 18, INK, true));
            error.addView(button("Try again", GREEN, Color.WHITE, this::recreate));
            if (SlowVpnService.active()) error.addView(button("Disconnect VPN", SELECTED, INK,
                () -> startService(new Intent(this, SlowVpnService.class).setAction(SlowVpnService.STOP))));
            setContentView(error);
            return;
        }
        getWindow().setStatusBarColor(SURFACE);
        getWindow().setNavigationBarColor(SURFACE);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        LinearLayout root = column();
        root.setBackgroundColor(SURFACE);
        setContentView(root);
        TextView title = text("SlowDNS Connect", 24, INK, true);
        title.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, dp(16), 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        settingsButton = new ImageButton(this);
        settingsButton.setImageResource(com.slowdns.connect.R.drawable.ic_settings);
        settingsButton.setContentDescription("Connection settings");
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
        settingsButton.setBackgroundResource(ripple.resourceId);
        settingsButton.setOnClickListener(view -> showSettings());
        header.addView(settingsButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        content = new android.widget.FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout[] bodies = {buildProfiles(), buildHome(), buildLog()};
        for (int i = 0; i < pages.length; i++) {
            if (i == LOG) pages[i] = bodies[i];
            else {
                ScrollView scroll = new ScrollView(this);
                scroll.setFillViewport(true);
                scroll.addView(bodies[i]);
                pages[i] = scroll;
            }
            content.addView(pages[i], new android.widget.FrameLayout.LayoutParams(-1, -1));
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
        fileTasks.attach(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page);
        state.putStringArrayList("export_ids", exportIds);
        state.putBoolean("export_passwords", exportPasswords);
    }

    private LinearLayout buildHome() {
        LinearLayout body = body();
        LinearLayout summary = card();
        GradientDrawable profileBackground = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[] {Color.rgb(14, 58, 48), Color.rgb(24, 105, 81)});
        profileBackground.setCornerRadius(dp(22));
        profileBackground.setStroke(dp(1), Color.rgb(39, 119, 94));
        summary.setBackground(profileBackground);
        summary.setElevation(dp(3));
        summary.setPadding(dp(20), dp(18), dp(16), dp(20));
        TextView caption = text("SELECTED PROFILE", 11, Color.rgb(181, 216, 200), true);
        caption.setLetterSpacing(0.12f);
        summary.addView(caption);
        LinearLayout details = new LinearLayout(this);
        details.setGravity(Gravity.CENTER_VERTICAL);
        details.setPadding(0, dp(14), 0, 0);
        android.widget.ImageView server = new android.widget.ImageView(this);
        server.setImageResource(R.drawable.ic_server);
        server.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable avatar = new GradientDrawable();
        avatar.setColor(Color.argb(25, 255, 255, 255));
        avatar.setCornerRadius(dp(14));
        server.setBackground(avatar);
        details.addView(server, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout names = column();
        names.setPadding(dp(12), 0, dp(8), 0);
        homeProfile = text("", 22, Color.WHITE, true);
        homeEndpoint = text("", 13, Color.rgb(197, 225, 210), false);
        names.addView(homeProfile);
        names.addView(homeEndpoint);
        details.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageView arrow = new android.widget.ImageView(this);
        arrow.setImageResource(R.drawable.ic_chevron);
        details.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
        summary.addView(details);
        summary.setContentDescription("Choose connection profile");
        summary.setOnClickListener(view -> show(PROFILES));
        body.addView(summary);

        LinearLayout hero = column();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dp(32), 0, dp(12));
        android.widget.FrameLayout halo = new android.widget.FrameLayout(this);
        GradientDrawable haloBackground = new GradientDrawable();
        haloBackground.setShape(GradientDrawable.OVAL);
        haloBackground.setColor(Color.rgb(229, 240, 233));
        haloBackground.setStroke(dp(1), Color.rgb(205, 225, 213));
        halo.setBackground(haloBackground);
        hero.addView(halo, new LinearLayout.LayoutParams(dp(208), dp(208)));
        connectButton = button("Connect", GREEN, Color.WHITE, this::toggleConnection);
        connectButton.setId(R.id.connect_button);
        connectButton.setBackgroundTintList(null);
        GradientDrawable circle = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[] {Color.rgb(28, 122, 94), Color.rgb(12, 77, 60)});
        circle.setShape(GradientDrawable.OVAL);
        connectButton.setBackground(new android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(Color.argb(45, 255, 255, 255)), circle, null));
        connectButton.setElevation(dp(6));
        connectButton.setPadding(0, dp(48), 0, 0);
        connectButton.setTextSize(16);
        connectButton.setTypeface(null, android.graphics.Typeface.BOLD);
        android.widget.FrameLayout.LayoutParams powerLayout = new android.widget.FrameLayout.LayoutParams(dp(180), dp(180), Gravity.CENTER);
        halo.addView(connectButton, powerLayout);
        android.widget.ImageView powerIcon = new android.widget.ImageView(this);
        powerIcon.setImageResource(R.drawable.ic_power);
        powerIcon.setTranslationY(-dp(16));
        powerIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        halo.addView(powerIcon, new android.widget.FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        connectionStatus = text("Disconnected", 25, INK, true);
        connectionStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(-1, -2);
        statusLayout.setMargins(0, dp(24), 0, dp(6));
        hero.addView(connectionStatus, statusLayout);
        connectionHint = text("Tap to connect securely", 14, MUTED, false);
        connectionHint.setGravity(Gravity.CENTER);
        hero.addView(connectionHint);
        body.addView(hero, new LinearLayout.LayoutParams(-1, -2));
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
        body.addView(text("Tap a profile to select it. Changes apply to your next connection.", 14, MUTED, false));
        body.addView(button("Add profile", GREEN, Color.WHITE, () -> editProfile(null)),
            new LinearLayout.LayoutParams(-1, dp(50)));
        LinearLayout files = new LinearLayout(this);
        files.addView(button("Import .sdns", SELECTED, INK, this::importConfig),
            new LinearLayout.LayoutParams(0, dp(48), 1));
        files.addView(button("Export .sdns", SELECTED, INK, this::chooseExport),
            new LinearLayout.LayoutParams(0, dp(48), 1));
        body.addView(files);
        profileRows = column();
        body.addView(profileRows);
        renderProfiles();
        return body;
    }

    private void renderProfiles() {
        profileRows.removeAllViews();
        if (profileBook.profiles().isEmpty()) {
            TextView empty = text("No profiles yet. Add one or import an .sdns file.", 16, MUTED, false);
            empty.setPadding(0, dp(24), 0, dp(24));
            profileRows.addView(empty);
        }
        for (SavedProfile saved : profileBook.profiles()) {
            boolean selected = saved.id().equals(profileBook.selectedId());
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(12), dp(8), dp(12));
            GradientDrawable background = new GradientDrawable();
            background.setColor(selected ? SELECTED : Color.WHITE);
            background.setCornerRadius(dp(16));
            background.setStroke(dp(1), SELECTED);
            row.setBackground(background);
            Runnable select = () -> {
                if (saved.id().equals(profileBook.selectedId())) return;
                if (persist(profileBook.select(saved.id()))) {
                    renderProfiles();
                    updateProfile();
                }
            };
            row.setOnClickListener(view -> select.run());
            RadioButton radio = new RadioButton(this);
            radio.setChecked(selected);
            radio.setButtonTintList(ColorStateList.valueOf(GREEN));
            radio.setContentDescription("Select " + saved.name());
            radio.setOnClickListener(view -> select.run());
            row.addView(radio, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout details = column();
            details.addView(text(saved.name(), 20, INK, true));
            details.addView(text(saved.host() + ":" + saved.port(), 14, MUTED, false));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            ImageButton delete = new ImageButton(this);
            delete.setImageResource(R.drawable.ic_delete);
            delete.setContentDescription("Delete " + saved.name());
            delete.setBackgroundColor(Color.TRANSPARENT);
            delete.setOnClickListener(view -> deleteProfile(saved));
            row.addView(delete, new LinearLayout.LayoutParams(dp(48), dp(48)));
            ImageButton edit = new ImageButton(this);
            edit.setImageResource(R.drawable.ic_edit);
            edit.setContentDescription("Edit " + saved.name());
            edit.setBackgroundColor(Color.TRANSPARENT);
            edit.setOnClickListener(view -> editProfile(saved));
            row.addView(edit, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
            layout.setMargins(0, dp(12), 0, 0);
            profileRows.addView(row, layout);
        }
    }

    private void deleteProfile(SavedProfile saved) {
        new android.app.AlertDialog.Builder(this).setTitle("Delete " + saved.name() + "?")
            .setMessage("This removes the saved profile from this device.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (ignored, which) -> {
                if (persist(profileBook.remove(saved.id()))) {
                    renderProfiles();
                    updateProfile();
                }
            }).show();
    }

    private void editProfile(SavedProfile saved) {
        if (saved == null && profileBook.profiles().size() >= ProfileBook.MAX_PROFILES) {
            toast("You can save up to 100 profiles.");
            return;
        }
        LinearLayout form = body();
        String[] labels = {"Profile name", "SSH host", "SSH port", "SSH username", "SSH password",
            "DNS resolver", "SlowDNS NS", "SlowDNS public key"};
        String[] values = saved == null ? new String[] {"", "", "22", "", "", "", "", ""}
            : new String[] {saved.name(), saved.host(), Integer.toString(saved.port()), saved.user(),
                saved.password(), saved.resolver(), saved.ns(), saved.publicKey()};
        EditText[] inputs = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            int type = i == 2 ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT;
            inputs[i] = i == 4 ? addPasswordField(form, values[i]) : addField(form, labels[i], values[i], type);
        }
        form.addView(text("Password is saved on this device without encryption.", 13, MUTED, false));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle(saved == null ? "Add profile" : "Edit profile").setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(view -> {
                for (int index : new int[] {0, 1}) {
                    if (inputs[index].getText().toString().trim().isEmpty()) {
                        inputs[index].setError("Required");
                        return;
                    }
                }
                int port;
                try {
                    port = Integer.parseInt(inputs[2].getText().toString().trim());
                    if (port < 1 || port > 65535) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    inputs[2].setError("Enter a port from 1 to 65535");
                    return;
                }
                try {
                    SavedProfile updated = new SavedProfile(saved == null ? UUID.randomUUID().toString() : saved.id(),
                        inputs[0].getText().toString(), inputs[1].getText().toString(), port,
                        inputs[3].getText().toString(), inputs[4].getText().toString(),
                        inputs[5].getText().toString(), inputs[6].getText().toString(), inputs[7].getText().toString());
                    if (persist(profileBook.save(updated))) {
                        dialog.dismiss();
                        renderProfiles();
                        updateProfile();
                        addEvent("Profile saved");
                    }
                } catch (IllegalArgumentException invalid) { toast("Check field lengths and remove line breaks."); }
            }));
        dialog.show();
    }

    private boolean persist(ProfileBook updated) {
        try {
            profileStore.save(updated);
            profileBook = updated;
            return true;
        } catch (java.io.IOException | java.security.GeneralSecurityException failure) {
            toast("Could not save profiles. Please try again.");
            return false;
        }
    }

    private void toast(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private void importConfig() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .addCategory(Intent.CATEGORY_OPENABLE), IMPORT_CONFIG);
        } catch (android.content.ActivityNotFoundException missing) { toast("No file picker is available."); }
    }

    private void chooseExport() {
        if (profileBook.profiles().isEmpty()) { toast("Add a profile before exporting."); return; }
        LinearLayout form = body();
        android.widget.RadioGroup choices = new android.widget.RadioGroup(this);
        RadioButton selected = new RadioButton(this);
        selected.setId(View.generateViewId());
        selected.setText("Selected profile");
        RadioButton all = new RadioButton(this);
        all.setId(View.generateViewId());
        all.setText("All saved profiles");
        choices.addView(selected);
        choices.addView(all);
        choices.check(selected.getId());
        form.addView(choices);
        CheckBox passwords = new CheckBox(this);
        passwords.setText("Include saved passwords");
        form.addView(passwords);
        form.addView(text("Export files are readable. Passwords are excluded unless you include them.", 13, MUTED, false));
        new android.app.AlertDialog.Builder(this).setTitle("Export .sdns configuration").setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Choose location", (dialog, which) -> {
                exportIds = new ArrayList<>();
                boolean exportAll = choices.getCheckedRadioButtonId() == all.getId();
                for (SavedProfile saved : profileBook.profiles()) {
                    if (exportAll || saved.id().equals(profileBook.selectedId())) exportIds.add(saved.id());
                }
                exportPasswords = passwords.isChecked();
                String base = exportAll ? "slowdns-connect-profiles" : profileBook.selected().name();
                base = base.replaceAll("[^A-Za-z0-9._-]", "_");
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType(ProfileCodec.MIME_TYPE)
                        .putExtra(Intent.EXTRA_TITLE, base + ProfileCodec.EXTENSION), EXPORT_CONFIG);
                } catch (android.content.ActivityNotFoundException missing) {
                    exportIds = null;
                    toast("No file picker is available.");
                }
            }).show();
    }

    private void readImport(android.net.Uri uri) {
        ProfileFileTasks tasks = fileTasks;
        android.content.ContentResolver resolver = getApplicationContext().getContentResolver();
        toast("Importing profiles…");
        tasks.execute(() -> {
            try (java.io.InputStream input = resolver.openInputStream(uri)) {
                if (input == null) throw new java.io.IOException("Cannot open configuration");
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > ProfileCodec.MAX_BYTES) throw new java.io.IOException("Configuration too large");
                    bytes.write(buffer, 0, count);
                }
                ProfileBook imported = ProfileCodec.decode(bytes.toByteArray());
                tasks.deliver(activity -> activity.applyImport(imported));
            } catch (java.io.IOException | SecurityException failure) {
                tasks.deliver(activity -> activity.toast("Could not import. Choose a valid .sdns file up to 1 MiB."));
            }
        });
    }

    private void applyImport(ProfileBook imported) {
        if (imported.profiles().isEmpty()) { toast("This configuration contains no profiles."); return; }
        try {
            if (persist(profileBook.appendImported(imported))) {
                renderProfiles();
                updateProfile();
                toast("Imported " + imported.profiles().size() + " profile(s)");
            }
        } catch (IllegalArgumentException tooMany) { toast("Import would exceed the limit of 100 profiles."); }
    }

    private void writeExport(android.net.Uri uri) {
        ArrayList<String> ids = exportIds;
        exportIds = null;
        if (ids == null) { toast("Please choose Export again."); return; }
        List<SavedProfile> chosen = new ArrayList<>();
        for (String id : ids) {
            SavedProfile saved = profileBook.find(id);
            if (saved != null) chosen.add(saved);
        }
        if (chosen.isEmpty()) { toast("The selected profiles are no longer available."); return; }
        String selection = ids.contains(profileBook.selectedId()) ? profileBook.selectedId() : chosen.get(0).id();
        byte[] encoded;
        try { encoded = ProfileCodec.encode(new ProfileBook(chosen, selection), exportPasswords); }
        catch (java.io.IOException failure) { toast("Could not prepare configuration export."); return; }
        ProfileFileTasks tasks = fileTasks;
        android.content.ContentResolver resolver = getApplicationContext().getContentResolver();
        tasks.execute(() -> {
            try (java.io.OutputStream output = resolver.openOutputStream(uri, "wt")) {
                if (output == null) throw new java.io.IOException("Cannot write configuration");
                output.write(encoded);
                output.flush();
            } catch (java.io.IOException | SecurityException failure) {
                tasks.deliver(activity -> activity.toast("Export failed. Please try again."));
                return;
            }
            tasks.deliver(activity -> activity.toast("Configuration exported"));
        });
    }

    private LinearLayout buildLog() {
        LinearLayout body = body();
        body.addView(text("Connection log", 28, INK, true));
        LinearLayout actions = new LinearLayout(this);
        Button clear = button("Clear", SELECTED, INK, () -> {
            SlowVpnService.clearLog();
            updateLog();
        });
        clear.setId(R.id.log_clear);
        Button copy = button("Copy", SELECTED, INK, this::copyLog);
        copy.setId(R.id.log_copy);
        for (Button action : new Button[] {clear, copy}) {
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, dp(48), 1);
            layout.setMargins(dp(3), 0, dp(3), dp(8));
            actions.addView(action, layout);
        }
        body.addView(actions);
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.log_scroll);
        logEntries = card();
        scroll.addView(logEntries);
        body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return body;
    }

    private void copyLog() {
        StringBuilder visible = new StringBuilder();
        for (String event : SlowVpnService.logSnapshot()) {
            String line = LogPresentation.concise(event);
            if (line == null) continue;
            if (visible.length() > 0) visible.append('\n');
            visible.append(line);
        }
        if (visible.length() == 0) { toast("No log entries to copy."); return; }
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
            android.content.ClipData.newPlainText("SlowDNS Connect log", visible.toString()));
        toast("Log copied");
    }

    private EditText addPasswordField(LinearLayout form, String value) {
        EditText input = addField(form, "SSH password", value,
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTypeface(android.graphics.Typeface.DEFAULT);
        form.removeView(input);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(input, new LinearLayout.LayoutParams(0, dp(48), 1));
        ImageButton eye = new ImageButton(this);
        eye.setId(R.id.password_toggle);
        eye.setImageResource(R.drawable.ic_visibility);
        eye.setContentDescription("Show password");
        eye.setBackgroundColor(Color.TRANSPARENT);
        eye.setOnClickListener(view -> {
            int start = input.getSelectionStart();
            int end = input.getSelectionEnd();
            boolean show = input.getTransformationMethod() != null;
            input.setTransformationMethod(show ? null : android.text.method.PasswordTransformationMethod.getInstance());
            eye.setImageResource(show ? R.drawable.ic_visibility_off : R.drawable.ic_visibility);
            eye.setContentDescription(show ? "Hide password" : "Show password");
            if (start >= 0 && end >= 0) input.setSelection(start, end);
        });
        row.addView(eye, new LinearLayout.LayoutParams(dp(48), dp(48)));
        form.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return input;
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

    private void toggleConnection() {
        if (SlowVpnService.active()) {
            startService(new Intent(this, SlowVpnService.class).setAction(SlowVpnService.STOP));
            return;
        }
        if (pendingConsent != null) return;
        SavedProfile selected = profileBook.selected();
        if (selected == null) {
            show(PROFILES);
            toast("Add or import a profile first.");
            return;
        }
        String host = selected.host();
        int port = selected.port();
        String resolver = selected.resolver();
        if (resolver.contains(":") && !resolver.startsWith("[")) resolver = "[" + resolver + "]";
        if (!resolver.contains(":") || resolver.endsWith("]")) resolver += ":53";
        String ns = selected.ns();
        String key = selected.publicKey();
        String user = selected.user();
        String password = selected.password();
        if (selected.resolver().isEmpty() || ns.isEmpty() || user.isEmpty() || password.isEmpty()
            || !key.matches("[0-9a-fA-F]{64}")) {
            show(PROFILES);
            toast("Complete the selected profile's connection fields.");
            editProfile(selected);
            return;
        }

        pendingConsent = new SlowVpnService.Options(selected.name(), host, port, resolver, ns, key,
            user, password);
        Intent consent = VpnService.prepare(this);
        if (consent == null) startVpn();
        else startActivityForResult(consent, VPN_CONSENT);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == IMPORT_CONFIG || request == EXPORT_CONFIG) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                if (request == IMPORT_CONFIG) readImport(data.getData());
                else writeExport(data.getData());
            } else if (request == EXPORT_CONFIG) exportIds = null;
            return;
        }
        if (request != VPN_CONSENT) return;
        if (result == RESULT_OK && pendingConsent != null) {
            startVpn();
        } else {
            pendingConsent = null;
            addEvent(result == RESULT_OK ? "VPN permission granted. Tap Connect to continue."
                : "VPN permission was declined");
        }
    }

    private void startVpn() {
        if (android.os.Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
            && !uiPreferences.getBoolean("notification_requested", false)) {
            uiPreferences.edit().putBoolean("notification_requested", true).apply();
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
        connectButton.setAlpha(SlowVpnService.stopping() ? 0.55f : 1f);
        connectButton.setContentDescription(action + " VPN");
        connectionHint.setText(SlowVpnService.active() ? "Tap to " + action.toLowerCase(java.util.Locale.ROOT) : "Tap to connect securely");
        if (page == LOG && !shownEvents.equals(SlowVpnService.logSnapshot())) updateLog();
    }

    @Override protected void onStart() {
        super.onStart();
        if (connectionStatus != null) monitor.post(refresh);
    }

    @Override protected void onStop() {
        monitor.removeCallbacks(refresh);
        super.onStop();
    }

    private void updateProfile() {
        SavedProfile selected = profileBook.selected();
        homeProfile.setText(selected == null ? "No profile selected" : selected.name());
        homeEndpoint.setText(selected == null ? "Add or import a profile in Profiles" : selected.host() + ":" + selected.port());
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
            String concise = LogPresentation.concise(event);
            if (concise == null) continue;
            TextView line = text(concise, 15, INK, false);
            line.setPadding(0, dp(8), 0, dp(8));
            logEntries.addView(line);
        }
        if (logEntries.getChildCount() == 0) {
            logEntries.addView(text("Connection events will appear here.", 15, MUTED, false));
        }
    }

    @Override public Object onRetainNonConfigurationInstance() { return fileTasks; }

    @Override protected void onDestroy() {
        if (fileTasks != null) fileTasks.detach(this, !isChangingConfigurations());
        super.onDestroy();
    }

    private void show(int destination) {
        if (destination != page && getCurrentFocus() instanceof EditText) {
            View focus = getCurrentFocus();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        int previous = page;
        int generation = ++transitionGeneration;
        for (View panel : pages) {
            panel.animate().cancel();
            panel.setTranslationX(0);
            panel.setVisibility(View.GONE);
        }
        page = destination;
        settingsButton.setVisibility(page == HOME ? View.VISIBLE : View.INVISIBLE);
        for (int i = 0; i < pages.length; i++) {
            boolean selected = i == page;
            tabs[i].setSelected(selected);
            tabs[i].setBackgroundTintList(ColorStateList.valueOf(selected ? SELECTED : SURFACE));
        }
        if (page == LOG) updateLog();
        View incoming = pages[destination];
        incoming.setVisibility(View.VISIBLE);
        int width = content.getWidth();
        if (previous == destination || width == 0 || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        int direction = destination > previous ? 1 : -1;
        View outgoing = pages[previous];
        outgoing.setVisibility(View.VISIBLE);
        incoming.setTranslationX(direction * width);
        android.view.animation.Interpolator easing = new android.view.animation.DecelerateInterpolator();
        outgoing.animate().translationX(-direction * width).setInterpolator(easing).setDuration(200).start();
        incoming.animate().translationX(0).setInterpolator(easing).setDuration(200).withEndAction(() -> {
            if (generation != transitionGeneration) return;
            outgoing.setVisibility(View.GONE);
            outgoing.setTranslationX(0);
        }).start();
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
