package id.gesba.countdown;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

/** Layar tablet: preview countdown + pengaturan + tombol tampilkan di TV. */
public class MainActivity extends Activity {
    private WebView wv;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        wv = new WebView(this);
        wv.setBackgroundColor(Color.rgb(18, 17, 22));
        getWindow().setStatusBarColor(Color.rgb(18, 17, 22));
        getWindow().setNavigationBarColor(Color.rgb(18, 17, 22));
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        wv.setWebChromeClient(new WebChromeClient());
        wv.addJavascriptInterface(new Bridge(), "Android");
        setContentView(wv);
        wv.loadUrl("file:///android_asset/menu.html");
        getSharedPreferences("s", 0).edit().putBoolean("off", false).apply();
        autoStart();
    }

    private boolean askedPerm = false, inMirror = false;

    private void immersive(boolean on) {
        getWindow().getDecorView().setSystemUiVisibility(on ? (android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION) : 0);
    }

    @Override public void onBackPressed() {
        if (inMirror) { inMirror = false; immersive(false); wv.loadUrl("file:///android_asset/menu.html"); return; }
        super.onBackPressed();
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f && inMirror) immersive(true); }


    private boolean canOverlay() { return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this); }

    /** Buka app = langsung tampil di TV. Kalau izin belum ada, minta sekali. */
    private void autoStart() {
        if (canOverlay()) { startSvc(); return; }
        if (!askedPerm) { askedPerm = true; openPerm(); }
    }

    private void openPerm() {
        Toast.makeText(this, "Izinkan \"Tampilkan di atas aplikasi lain\" untuk Countdown Tahun Baru", Toast.LENGTH_LONG).show();
        try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
        catch (Exception e) { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); }
    }

    private void startSvc() {
        Intent i = new Intent(this, TvService.class).setAction(TvService.ACT_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    @Override protected void onResume() { super.onResume(); if (canOverlay() && !TvService.running()) { if (!getSharedPreferences("s", 0).getBoolean("off", false)) startSvc(); } }

    private void startTvNow() {
        getSharedPreferences("s", 0).edit().putBoolean("off", false).apply();
        if (!canOverlay()) { openPerm(); return; }
        startSvc();
    }

    class Bridge {
        @JavascriptInterface public void startTv() { runOnUiThread(MainActivity.this::startTvNow); }
        @JavascriptInterface public void stopTv() { runOnUiThread(() -> { getSharedPreferences("s", 0).edit().putBoolean("off", true).apply(); startService(new Intent(MainActivity.this, TvService.class).setAction(TvService.ACT_STOP)); }); }
        @JavascriptInterface public void mirror() { runOnUiThread(() -> { inMirror = true; immersive(true); wv.loadUrl("file:///android_asset/countdown.html?tv=1"); }); }
        @JavascriptInterface public void openPerm() { runOnUiThread(MainActivity.this::openPerm); }
        @JavascriptInterface public String tvStatus() { String st = TvService.status(MainActivity.this); return st.substring(0, st.length() - 1) + ",\"perm\":" + canOverlay() + ",\"running\":" + TvService.running() + "}"; }
    }

    @Override
    protected void onDestroy() {
        try { if (wv != null) { wv.removeJavascriptInterface("Android"); wv.destroy(); } } catch (Exception ignored) {}
        super.onDestroy();
    }
}
