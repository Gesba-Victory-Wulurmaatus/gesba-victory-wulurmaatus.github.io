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
    private PowerManager.WakeLock wl;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final DisplayManager.DisplayListener dl = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { h.postDelayed(TvService.this::show, 600); }
        @Override public void onDisplayRemoved(int id) {
            if (pres != null) { try { if (pres.getDisplay().getDisplayId() == id) { pres.dismiss(); pres = null; } } catch (Exception e) { pres = null; } }
        }
        @Override public void onDisplayChanged(int id) { }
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
        boolean showing = inst != null && inst.pres != null && inst.pres.isShowing();
        String name = d != null ? d.getName().replace("\"", "'") : "";
        return "{\"available\":" + (d != null) + ",\"showing\":" + showing + ",\"name\":\"" + name + "\"}";
    }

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
        if (d == null) return;
        if (pres != null && pres.isShowing() && pres.getDisplay().getDisplayId() == d.getDisplayId()) return;
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        try {
            Context dc = createDisplayContext(d);
            if (Build.VERSION.SDK_INT >= 30) dc = dc.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            pres = new TvPres(dc, d);
            if (pres.getWindow() != null) {
                pres.getWindow().setType(Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE);
                pres.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            }
            pres.show();
        } catch (Exception e) { pres = null; }
    }

    private void stopAll() {
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        pres = null;
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Exception ignored) {}
        wl = null;
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        try { if (dm != null) dm.unregisterDisplayListener(dl); } catch (Exception ignored) {}
        try { if (pres != null) pres.dismiss(); } catch (Exception ignored) {}
        pres = null; inst = null;
        super.onDestroy();
    }

    static class TvPres extends Presentation {
        private WebView wv;
        TvPres(Context c, Display d) { super(c, d); }

        @SuppressLint("SetJavaScriptEnabled")
        @Override
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            wv = new WebView(getContext());
            wv.setBackgroundColor(Color.BLACK);
            WebSettings s = wv.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setAllowFileAccess(true);
            wv.setWebChromeClient(new WebChromeClient());
            setContentView(wv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wv.loadUrl("file:///android_asset/countdown.html?tv=1");
        }

        @Override
        public void onDetachedFromWindow() {
            try { if (wv != null) { wv.stopLoading(); wv.destroy(); } } catch (Exception ignored) {}
            wv = null;
            super.onDetachedFromWindow();
        }
    }
}
