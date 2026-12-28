package id.gesba.countdown;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Presentation;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Display;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

/**
 * Countdown di layar TV (layar kedua) yang tetap tampil walau aplikasi ditutup / pindah aplikasi.
 * Jalan sebagai foreground service; jendelanya jenis overlay di layar eksternal.
 */
public class TvService extends Service {
    static final String ACT_START = "start", ACT_STOP = "stop";
    private static final String CH = "tv";
    private static TvService inst;
    private DisplayManager dm;
    private TvPres pres;
    private WebView ov; private WindowManager ovWm; private int ovId = -1;
    static String lastErr = "";
    private PowerManager.WakeLock wl;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final DisplayManager.DisplayListener dl = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { h.postDelayed(TvService.this::show, 600); }
        @Override public void onDisplayRemoved(int id) {
            if (pres != null) { try { if (pres.getDisplay().getDisplayId() == id) { pres.dismiss(); pres = null; } } catch (Exception e) { pres = null; } }
            if (ovId == id) removeOv();
        }
        @Override public void onDisplayChanged(int id) { if (!showing()) h.postDelayed(TvService.this::show, 600); }
    };

    static Display target(Context c) {
        DisplayManager d = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        if (d == null) return null;
        Display[] ds = d.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (ds.length > 0) return ds[0];
        for (Display x : d.getDisplays()) if (x.getDisplayId() != Display.DEFAULT_DISPLAY) return x;
        return null;
    }

    static String status(Context c) {
        Display d = target(c);
        boolean showing = inst != null && inst.showing();
        String name = d != null ? d.getName() : "";
        StringBuilder all = new StringBuilder();
        DisplayManager m = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        if (m != null) for (Display x : m.getDisplays()) all.append(all.length() > 0 ? " | " : "").append(x.getDisplayId()).append(": ").append(x.getName()).append(" ").append(sz(x));
        return "{\"available\":" + (d != null) + ",\"showing\":" + showing + ",\"name\":\"" + esc(name) + "\",\"displays\":\"" + esc(all.toString()) + "\",\"err\":\"" + esc(lastErr) + "\"}";
    }

    @SuppressWarnings("deprecation")
    private static String sz(Display x) { android.graphics.Point p = new android.graphics.Point(); x.getRealSize(p); android.util.DisplayMetrics m = new android.util.DisplayMetrics(); x.getRealMetrics(m); return p.x + "x" + p.y + "@" + m.densityDpi; }

    private static String esc(String x) { return x == null ? "" : x.replace("\\", "/").replace("\"", "'").replace("\n", " "); }

    boolean showing() { return ov != null || (pres != null && pres.isShowing()); }

    private void removeOv() {
        try { if (ov != null && ovWm != null) ovWm.removeViewImmediate(ov); } catch (Exception ignored) {}
        try { if (ov != null) ov.destroy(); } catch (Exception ignored) {}
        ov = null; ovWm = null; ovId = -1;
    }

    @SuppressLint("SetJavaScriptEnabled")
    static WebView makeWeb(Context c) {
        WebView w = new WebView(c);
        w.setBackgroundColor(Color.BLACK);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); s.setAllowFileAccess(true);
        w.setWebChromeClient(new WebChromeClient());
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        // skala dihitung dari lebar layar TV asli (piksel), supaya halaman 1920 px pas satu layar
        final int[] lastW = {0};
        w.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int pw = r - l;
            if (pw <= 0 || pw == lastW[0]) return;
            lastW[0] = pw;
            w.setInitialScale(Math.max(1, Math.round(pw * 100f / 1920f)));
            w.loadUrl("file:///android_asset/countdown.html?tv=1");
        });
        return w;
    }

    static boolean isShowing() { return inst != null && inst.showing(); }

    static boolean running() { return inst != null && inst.wl != null; }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (dm != null) dm.registerDisplayListener(dl, h);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : ACT_START;
        if (ACT_STOP.equals(a)) { stopAll(); return START_NOT_STICKY; }
        goForeground();
        if (wl == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "countdown:tv");
            wl.acquire(12 * 60 * 60 * 1000L);
        }
        show();
        return START_STICKY;
    }

    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(CH, "Countdown di TV", NotificationManager.IMPORTANCE_LOW));
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), fl);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TvService.class).setAction(ACT_STOP), fl);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        nb.setSmallIcon(android.R.drawable.ic_menu_today).setContentTitle("Countdown tampil di TV")
          .setContentText("Aplikasi boleh ditutup. Ketuk untuk buka pengaturan.").setContentIntent(open).setOngoing(true)
          .addAction(new Notification.Action.Builder(0, "Hentikan", stop).build());
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(7, n);
    }

    private void show() {
        Display d = target(this);
        if (d == null) { lastErr = ""; return; }
        if (ov != null && ovId == d.getDisplayId()) return;
        if (pres != null && pres.isShowing() && pres.getDisplay().getDisplayId() == d.getDisplayId()) return;
        removeOv();
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        pres = null;
        // cara 1: jendela overlay langsung di layar TV (tetap tampil walau app ditutup)
        try {
            int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
            Context dc = createDisplayContext(d);
            if (Build.VERSION.SDK_INT >= 30) dc = dc.createWindowContext(type, null);
            WindowManager wm = (WindowManager) dc.getSystemService(Context.WINDOW_SERVICE);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                android.graphics.PixelFormat.OPAQUE);
            WebView w = makeWeb(dc);
            wm.addView(w, lp);
            ov = w; ovWm = wm; ovId = d.getDisplayId(); lastErr = "";
            return;
        } catch (Throwable e) { lastErr = "overlay: " + e; removeOv(); }
        // cara 2: Presentation biasa
        try {
            pres = new TvPres(this, d);
            if (pres.getWindow() != null) pres.getWindow().setType(Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE);
            pres.show();
            lastErr = "";
        } catch (Throwable e) { lastErr += " | presentation: " + e; pres = null; }
    }

    private void stopAll() {
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        pres = null; removeOv();
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignored) {}
        wl = null;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        try { if (dm != null) dm.unregisterDisplayListener(dl); } catch (Exception ignored) {}
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        pres = null; removeOv(); inst = null;
        super.onDestroy();
    }

    static class TvPres extends Presentation {
        private WebView wv;
        TvPres(Context c, Display d) { super(c, d); }

        @Override
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            wv = makeWeb(getContext());
            setContentView(wv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        public void onDetachedFromWindow() {
            try { if (wv != null) { wv.stopLoading(); wv.destroy(); } } catch (Exception ignored) {}
            wv = null;
            super.onDetachedFromWindow();
        }
    }
}
