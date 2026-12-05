package com.mrx.floatingblockads;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

public class FloatingService extends Service {
    private WindowManager wm;
    private View panel;
    private boolean enabled = false;
    private static final String CHANNEL = "floating_service";

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int f, int id) {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "FloatingBlockAds", NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_protected)
                .setContentTitle("FloatingBlockAds")
                .setContentText("Kontrol AdBlock Melolo")
                .setOngoing(true).build()
            : new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_sys_protected)
                .setContentTitle("FloatingBlockAds")
                .setContentText("Kontrol AdBlock Melolo")
                .setOngoing(true).build();

        if (Build.VERSION.SDK_INT >= 34)
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else
            startForeground(2, n);

        if (panel == null) showPanel();
        return START_STICKY;
    }

    private void showPanel() {
        wm = (WindowManager)getSystemService(WINDOW_SERVICE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(1);
        box.setPadding(8, 8, 8, 8);
        box.setBackgroundColor(0xEE202020);

        Button toggle = new Button(this);
        toggle.setText("ADBLOCK: OFF");
        toggle.setOnClickListener(v -> {
            enabled = !enabled;
            toggle.setText(enabled ? "ADBLOCK: ON" : "ADBLOCK: OFF");
            Intent vpn = new Intent(this, AdBlockVpnService.class);
            if (enabled) {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(vpn);
                else startService(vpn);
            } else stopService(vpn);
        });

        Button close = new Button(this);
        close.setText("TUTUP");
        close.setOnClickListener(v -> stopSelf());
        box.addView(toggle);
        box.addView(close);

        int type = Build.VERSION.SDK_INT >= 26
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
            -2, -2, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.RIGHT;
        p.x = 20;
        p.y = 200;

        box.setOnTouchListener(new View.OnTouchListener() {
            int sx, sy;
            float tx, ty;
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    sx = p.x; sy = p.y;
                    tx = e.getRawX(); ty = e.getRawY();
                    return false;
                }
                if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    p.x = sx + (int)(tx - e.getRawX());
                    p.y = sy + (int)(e.getRawY() - ty);
                    wm.updateViewLayout(box, p);
                    return true;
                }
                return false;
            }
        });
        panel = box;
        wm.addView(panel, p);
    }

    @Override
    public void onDestroy() {
        if (wm != null && panel != null) {
            wm.removeView(panel);
            panel = null;
        }
        stopForeground(true);
        super.onDestroy();
    }
}