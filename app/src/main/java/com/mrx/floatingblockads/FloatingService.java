
package com.mrx.floatingblockads;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

public class FloatingService extends Service {
    private WindowManager wm;
    private TextView icon;
    private WindowManager.LayoutParams params;
    private boolean enabled = false;
    private boolean dragging = false;
    private float downX, downY;
    private int startX, startY;
    private static final String CHANNEL = "floating_service";
    private static final String PREF = "adblock";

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
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("FloatingBlockAds")
                .setContentText("Kontrol AdBlock Melolo")
                .setOngoing(true).build()
            : new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("FloatingBlockAds")
                .setContentText("Kontrol AdBlock Melolo")
                .setOngoing(true).build();

        if (Build.VERSION.SDK_INT >= 34)
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else
            startForeground(2, n);

        enabled = getSharedPreferences(PREF, MODE_PRIVATE)
            .getBoolean("vpn_active", false);

        if (icon == null) showIcon();
        else updateIcon();

        return START_STICKY;
    }

    private void updateIcon() {
        if (icon == null) return;

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(enabled ? Color.rgb(20, 150, 75) : Color.rgb(190, 45, 45));
        bg.setStroke(2, Color.WHITE);
        icon.setBackground(bg);
        icon.setText(enabled ? "A" : "OFF");
    }

    
private void toggleVpn() {
    Intent vpn = new Intent(this, AdBlockVpnService.class);

    if (enabled) {
        // MATIKAN VPN
        enabled = false;

        getSharedPreferences(PREF, MODE_PRIVATE)
                .edit().putBoolean("vpn_active", false).apply();

        updateIcon();

        vpn.setAction(AdBlockVpnService.ACTION_STOP);

    try {
        android.util.Log.e("FloatingBlockAds", "MENGIRIM PERINTAH STOP VPN");
        startService(vpn);
    } catch (Exception e) {
        android.util.Log.e("FloatingBlockAds", "GAGAL MENGIRIM STOP", e);
    }

    } else {
        // AKTIFKAN VPN
        enabled = true;

        updateIcon();

        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(vpn);
        } else {
            startService(vpn);
        }
    }
}


    private void showIcon() {
        wm = (WindowManager)getSystemService(WINDOW_SERVICE);

        icon = new TextView(this);
        icon.setTextColor(Color.WHITE);
        icon.setTextSize(12);
        icon.setGravity(Gravity.CENTER);
        icon.setElevation(8);
        updateIcon();

        int type = Build.VERSION.SDK_INT >= 26
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
            dp(48), dp(48), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        );

        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = 20;
        params.y = 250;

        icon.setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = params.x;
                    startY = params.y;
                    dragging = false;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;

                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8)
                        dragging = true;

                    if (dragging) {
                        params.x = startX + (int) dx;
                        params.y = startY + (int) dy;
                        wm.updateViewLayout(icon, params);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (!dragging) toggleVpn();
                    return true;
            }
            return true;
        });

        wm.addView(icon, params);
    }

    private int dp(int value) {
        return (int)(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        if (wm != null && icon != null) {
            wm.removeView(icon);
            icon = null;
        }
        stopForeground(true);
        super.onDestroy();
    }
}

