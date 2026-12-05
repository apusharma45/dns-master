package com.slowdns.connect;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, qualifiers = "w360dp-h800dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MainActivityUiTest {
    private Context context;

    @Before public void reset() {
        context = RuntimeEnvironment.getApplication();
        for (String name : new String[] {"profiles.json", "profiles.json.bak", "profiles.json.new", "profiles.enc"}) {
            new File(context.getFilesDir(), name).delete();
        }
        SlowVpnService.clearLog();
    }

    private static <T extends View> T find(View root, Class<T> type, Predicate<T> matches) {
        if (type.isInstance(root) && matches.test(type.cast(root))) return type.cast(root);
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                T result = find(group.getChildAt(i), type, matches);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void tab(MainActivity activity, String name) {
        Button button = find(activity.getWindow().getDecorView(), Button.class, b -> b.getText().toString().equals(name));
        assertNotNull(button);
        button.performClick();
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS);
        layout(activity);
    }

    private static void layout(MainActivity activity) {
        View root = activity.getWindow().getDecorView();
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(360 * density);
        int height = Math.round(800 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static void screenshot(MainActivity activity, String name) throws Exception {
        View root = activity.getWindow().getDecorView();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
            root.getWidth(), root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(bitmap));
        File directory = new File(System.getProperty("slowdns.ui.screenshots", "build/reports/ui"));
        directory.mkdirs();
        try (java.io.FileOutputStream output = new java.io.FileOutputStream(new File(directory, name + ".png"))) {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output);
        }
        bitmap.recycle();
    }

    @Test public void plainSavedPasswordSurvivesReloadAndEyeToggleWithoutChangingSelection() throws Exception {
        SavedProfile first = ProfileBookTest.profile("First", "first-password");
        String exact = "  password-P@ss!  ";
        SavedProfile second = ProfileBookTest.profile("Second", exact);
        new ProfileStore(context).save(ProfileBook.empty().save(first).save(second).select(first.id()));
        String stored = new String(Files.readAllBytes(new File(context.getFilesDir(), "profiles.json").toPath()), StandardCharsets.UTF_8);
        assertTrue(stored.contains(exact));
        assertFalse(new File(context.getFilesDir(), "profiles.enc").exists());
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tab(activity, "Profiles");
            screenshot(activity, "profiles");
            ImageButton edit = find(activity.getWindow().getDecorView(), ImageButton.class,
                v -> "Edit Second".contentEquals(v.getContentDescription()));
            assertNotNull(edit);
            ImageButton delete = find(activity.getWindow().getDecorView(), ImageButton.class,
                v -> "Delete Second".contentEquals(v.getContentDescription()));
            ViewGroup row = (ViewGroup) edit.getParent();
            assertSame(row, delete.getParent());
            assertTrue(row.indexOfChild(delete) < row.indexOfChild(edit));
            edit.performClick();
            assertEquals(first.id(), new ProfileStore(context).load().selectedId());
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            EditText password = find(dialog.getWindow().getDecorView(), EditText.class,
                v -> exact.equals(v.getText().toString()));
            assertNotNull(password);
            assertTrue(password.getTransformationMethod() instanceof PasswordTransformationMethod);
            View eye = dialog.findViewById(R.id.password_toggle);
            eye.performClick();
            assertNull(password.getTransformationMethod());
            assertEquals(exact, password.getText().toString());
            eye.performClick();
            assertTrue(password.getTransformationMethod() instanceof PasswordTransformationMethod);
            assertEquals(exact, password.getText().toString());
            assertNull(find(dialog.getWindow().getDecorView(), Button.class,
                v -> "Delete profile".equals(v.getText().toString())));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            ProfileBook loaded = new ProfileStore(context).load();
            assertEquals(exact, loaded.find(second.id()).password());
            assertEquals(first.id(), loaded.selectedId());
        }
    }

    @Test public void clearAndCopyStayFixedWhileOnlyLogEntriesScroll() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            for (int i = 0; i < 90; i++) SlowVpnService.log("Diagnostic milestone " + i);
            SlowVpnService.log("Traffic: debugging flows 10");
            tab(activity, "Log");
            View clear = activity.findViewById(R.id.log_clear);
            View copy = activity.findViewById(R.id.log_copy);
            ScrollView scroll = activity.findViewById(R.id.log_scroll);
            Rect before = new Rect();
            clear.getGlobalVisibleRect(before);
            assertTrue(scroll.getChildAt(0).getMeasuredHeight() > scroll.getMeasuredHeight());
            scroll.scrollTo(0, 900);
            Rect after = new Rect();
            clear.getGlobalVisibleRect(after);
            assertEquals(before, after);
            assertTrue(copy.isShown());
            screenshot(activity, "log");
            copy.performClick();
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            String copied = clipboard.getPrimaryClip().getItemAt(0).getText().toString();
            assertTrue(copied.contains("Diagnostic milestone"));
            assertFalse(copied.contains("Traffic:"));
            clear.performClick();
            assertTrue(SlowVpnService.logSnapshot().isEmpty());
        }
    }

    @Test public void homeConnectControlIsCircularAndTabsSettleOnTheirDestination() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            layout(activity);
            Button power = activity.findViewById(R.id.connect_button);
            assertTrue(power.getMeasuredWidth() > 0);
            assertEquals(power.getMeasuredWidth(), power.getMeasuredHeight());
            assertTrue(power.isShown());
            screenshot(activity, "home");
            tab(activity, "Profiles");
            assertFalse(power.isShown());
            tab(activity, "Home");
            assertTrue(power.isShown());
            tab(activity, "Log");
            assertFalse(power.isShown());
            assertTrue(activity.findViewById(R.id.log_scroll).isShown());
        }
    }

    @Test public void powerIconRemainsVisibleThroughPressedDisabledAndRestoredStates() {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            layout(activity);
            Button power = activity.findViewById(R.id.connect_button);
            assertTrue(power instanceof PowerButton);
            assertNull(power.getStateListAnimator());
            assertEquals(1, ((ViewGroup) power.getParent()).getChildCount());
            for (int state = 0; state < 4; state++) {
                power.setEnabled(state != 2);
                power.setPressed(state == 1);
                android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    power.getWidth(), power.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                power.draw(new android.graphics.Canvas(bitmap));
                float density = activity.getResources().getDisplayMetrics().density;
                int centerX = power.getWidth() / 2;
                int centerY = power.getHeight() / 2;
                int whitePixels = 0;
                // Sample the glyph area, excluding the action label below it.
                for (int y = centerY - Math.round(36 * density); y < centerY; y++) {
                    for (int x = centerX - Math.round(20 * density); x < centerX + Math.round(20 * density); x++) {
                        int pixel = bitmap.getPixel(x, y);
                        if (android.graphics.Color.red(pixel) > 240 && android.graphics.Color.green(pixel) > 240
                            && android.graphics.Color.blue(pixel) > 240 && android.graphics.Color.alpha(pixel) > 240) whitePixels++;
                    }
                }
                bitmap.recycle();
                assertTrue("Power icon missing in state " + state, whitePixels > 20);
            }
        }
    }

    @Test public void deletionRequiresConfirmationAndDoesNotOpenTheEditor() throws Exception {
        SavedProfile saved = ProfileBookTest.profile("Remove me", "saved-password");
        new ProfileStore(context).save(ProfileBook.empty().save(saved));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            tab(activity, "Profiles");
            ImageButton delete = find(activity.getWindow().getDecorView(), ImageButton.class,
                v -> "Delete Remove me".contentEquals(v.getContentDescription()));
            delete.performClick();
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(1, new ProfileStore(context).load().profiles().size());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(new ProfileStore(context).load().profiles().isEmpty());
        }
    }
}
