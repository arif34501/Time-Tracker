package com.ariful.tracker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.InputDevice;
import android.view.MotionEvent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

@RunWith(AndroidJUnit4.class)
public class TrackerTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private ActivityScenario<MainActivity> scenario;

    @Before
    public void open() {
        scenario = ActivityScenario.launch(MainActivity.class);
        waitFor("document.readyState==='complete' && !!window.__dlHook");
    }

    @After
    public void close() {
        SystemClock.sleep(8000); // localStorage ডিস্কে লেখার সময়
        scenario.close();
    }

    private String js(String code) {
        AtomicReference<String> out = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        scenario.onActivity(a -> a.web.evaluateJavascript(code, v -> {
            out.set(v);
            latch.countDown();
        }));
        try {
            assertTrue(latch.await(10, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        return out.get();
    }

    private void waitFor(String condition) {
        for (int i = 0; i < 100; i++) {
            if ("true".equals(js(condition))) return;
            SystemClock.sleep(200);
        }
        throw new AssertionError("Timed out: " + condition);
    }

    private void click(String id) {
        js("document.getElementById('" + id + "').click()");
    }

    /** ফাইল বাছাই খুলতে আসল আঙুলের স্পর্শ লাগে */
    private void tap(String selector) {
        String[] p = js("(function(){var r=document.querySelector('" + selector + "').getBoundingClientRect();"
                + "return [(r.left+r.width/2)*devicePixelRatio,(r.top+r.height/2)*devicePixelRatio].join(',')})()")
                .replace("\"", "").split(",");
        int[] at = new int[2];
        scenario.onActivity(a -> a.web.getLocationOnScreen(at));
        float x = at[0] + Float.parseFloat(p[0]);
        float y = at[1] + Float.parseFloat(p[1]);
        long t = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, x, y, 0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inst.getUiAutomation().injectInputEvent(e, true);
            e.recycle();
        }
    }

    @Test
    public void step1_offlineAndAddTask() {
        assertEquals(PackageManager.PERMISSION_DENIED, inst.getTargetContext()
                .checkSelfPermission("android.permission.INTERNET"));
        js("document.fonts.load('400 16px \"Noto Serif Bengali\"','ক').then(function(f){window.__f=f.length})");
        waitFor("window.__f>0");
        click("ttt-add-btn");
        js("document.getElementById('ttt-add-input').value='PersistTest'");
        click("ttt-add-save");
        waitFor("localStorage.getItem('ttt_tasks_v1').indexOf('PersistTest')>=0");
    }

    @Test
    public void step2_persistBackupRestore() {
        // step1-এর পরে নতুন process: ডেটা থাকতে হবে
        waitFor("document.getElementById('ttt-task-list').textContent.indexOf('PersistTest')>=0");

        click("ttt-premium-btn");
        js("document.getElementById('ttt-pass-input').value='260304'");
        click("ttt-pass-submit");
        click("ttt-storage-btn");
        click("ttt-export-btn");

        Uri backup = null;
        for (int i = 0; i < 50 && backup == null; i++) {
            SystemClock.sleep(200);
            try (Cursor c = inst.getTargetContext().getContentResolver().query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID, MediaStore.Downloads.SIZE},
                    MediaStore.Downloads.DISPLAY_NAME + " LIKE 'task-tracker-backup-%'", null, null)) {
                if (c != null && c.moveToFirst() && c.getLong(1) > 0) {
                    backup = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                }
            }
        }
        assertNotNull("Backup ফাইল তৈরি হয়নি", backup);

        // ডেটা মুছে Upload দিয়ে ফেরত আনা
        js("localStorage.setItem('ttt_tasks_v1','[]')");
        scenario.recreate();
        waitFor("!!window.__dlHook && document.getElementById('ttt-task-list').children.length===0");
        click("ttt-premium-btn");
        js("document.getElementById('ttt-pass-input').value='260304'");
        click("ttt-pass-submit");
        click("ttt-storage-btn");

        final Uri picked = backup;
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override
            public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction())) return null;
                return new Instrumentation.ActivityResult(-1, new Intent().setData(picked));
            }
        };
        inst.addMonitor(monitor);
        SystemClock.sleep(1000);
        tap("label.ttt-mini-btn");
        UiObject2 ok = UiDevice.getInstance(inst)
                .wait(Until.findObject(By.text(Pattern.compile("(?i)ok"))), 10000);
        assertNotNull("Upload নিশ্চিত করার dialog আসেনি", ok);
        ok.click();
        inst.removeMonitor(monitor);
        waitFor("localStorage.getItem('ttt_tasks_v1').indexOf('PersistTest')>=0");
    }
}
