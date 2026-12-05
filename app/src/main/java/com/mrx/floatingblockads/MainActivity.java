package com.mrx.floatingblockads;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.provider.Settings;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.graphics.Typeface;

public class MainActivity extends Activity {
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(40, 40, 40, 40);

        TextView title = new TextView(this);
        title.setText("FloatingBlockAds");
        title.setTextSize(28);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);

        TextView subtitle = new TextView(this);
        subtitle.setText("Pemblokir iklan khusus Melolo");
        subtitle.setTextSize(16);

        status = new TextView(this);
        status.setText("Status: NONAKTIF");
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 40, 0, 40);

        Button start = new Button(this);
        start.setText("AKTIFKAN ADBLOCK");
        start.setOnClickListener(v -> activateVpn());

        Button stop = new Button(this);
        stop.setText("MATIKAN ADBLOCK");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, AdBlockVpnService.class));
            status.setText("Status: NONAKTIF");
        });

        layout.addView(title);
        layout.addView(subtitle);
        layout.addView(status);
        layout.addView(start);
        layout.addView(stop);

        Button floating = new Button(this);
        floating.setText("TAMPILKAN FLOATING BUTTON");
        floating.setOnClickListener(v -> showFloating());
        layout.addView(floating);

        setContentView(layout);
    }

    private void showFloating() {
        if (!Settings.canDrawOverlays(this)) {
            Intent permission = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(permission);
            return;
        }

        Intent service = new Intent(this, FloatingService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(service);
        } else {
            startService(service);
        }
    }

    private void activateVpn() {
        Intent intent = VpnService.prepare(this);
        if (intent != null) {
            startActivityForResult(intent, 100);
        } else {
            startVpnService();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 100 && resultCode == RESULT_OK) {
            startVpnService();
        }
    }

    private void startVpnService() {
        Intent service = new Intent(this, AdBlockVpnService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(service);
        } else {
            startService(service);
        }
        status.setText("Status: MEMULAI VPN...");
    }
}
