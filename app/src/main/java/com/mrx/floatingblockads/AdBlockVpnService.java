package com.mrx.floatingblockads;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class AdBlockVpnService extends VpnService {

    private static final String TAG = "FloatingBlockAds";

    public static final String ACTION_STOP = "com.mrx.floatingblockads.STOP_VPN";

    private static final String CHANNEL_ID = "floating_block_ads";
    private static final String DNS_IP = "10.10.10.2";
    private static final String UPSTREAM_DNS = "1.1.1.1";

    private static final Object MONITOR_LOCK = new Object();
    private static final String MONITOR_FILE = "melolo_dns_monitor.txt";

    private ParcelFileDescriptor vpnInterface;
    private Thread worker;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        // Perintah mematikan VPN dari floating button
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {

            Log.e(TAG, "STOP VPN DITERIMA");

            getSharedPreferences("adblock", MODE_PRIVATE)
                    .edit().putBoolean("vpn_active", false).apply();

            if (worker != null) {
                worker.interrupt();
                worker = null;
            }

            try {
                if (vpnInterface != null) {
                    vpnInterface.close();
                    vpnInterface = null;
                    Log.e(TAG, "VPN INTERFACE BERHASIL DITUTUP");
                }
            } catch (Exception e) {
                Log.e(TAG, "GAGAL MENUTUP VPN", e);
            }

            stopForeground(true);
            stopSelf(startId);

            return START_NOT_STICKY;
        }

        if (vpnInterface != null) {
            return START_STICKY;
        }

        try {
            createNotificationChannel();
            startAsForeground();

            Builder builder = new Builder();
            builder.setSession("FloatingBlockAds");
            builder.setMtu(1500);
            builder.addAddress("10.10.10.1", 32);
            builder.addDnsServer(DNS_IP);
            builder.addRoute(DNS_IP, 32);
            builder.addAllowedApplication("com.worldance.drama");

            vpnInterface = builder.establish();

            if (vpnInterface == null) {
                Log.e(TAG, "VPN establish returned null");
                stopSelf();
                return START_NOT_STICKY;
            }

            // Simpan status ON setelah VPN berhasil dibuat
            getSharedPreferences("adblock", MODE_PRIVATE)
                    .edit().putBoolean("vpn_active", true).apply();

            worker = new Thread(this::runDnsLoop, "MeloloDnsWorker");
            worker.start();

            Log.i(TAG, "DNS-only VPN started for Melolo");

            return START_STICKY;

        } catch (Exception e) {
            Log.e(TAG, "VPN startup failed", e);

            getSharedPreferences("adblock", MODE_PRIVATE)
                    .edit().putBoolean("vpn_active", false).apply();

            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "FloatingBlockAds",
                    NotificationManager.IMPORTANCE_LOW
            );

            channel.setDescription(
                    "Status layanan pemfilteran DNS Melolo"
            );

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void startAsForeground() {
        Notification notification;

        if (Build.VERSION.SDK_INT >= 26) {
            notification = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("FloatingBlockAds aktif")
                    .setContentText("Memfilter permintaan DNS Melolo")
                    .setOngoing(true)
                    .build();
        } else {
            notification = new Notification.Builder(this)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("FloatingBlockAds aktif")
                    .setContentText("Memfilter permintaan DNS Melolo")
                    .setOngoing(true)
                    .build();
        }

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                    1,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            );
        } else {
            startForeground(1, notification);
        }
    }

    private void runDnsLoop() {
        byte[] buffer = new byte[32767];

        try (
            FileInputStream input =
                    new FileInputStream(vpnInterface.getFileDescriptor());

            FileOutputStream output =
                    new FileOutputStream(vpnInterface.getFileDescriptor())
        ) {
            while (!Thread.currentThread().isInterrupted()
                    && vpnInterface != null) {

                int length = input.read(buffer);

                if (length <= 0) continue;

                byte[] packet = new byte[length];

                System.arraycopy(
                        buffer, 0, packet, 0, length
                );

                byte[] response = handleIpv4Dns(packet);

                if (response != null) {
                    output.write(response);
                }
            }

        } catch (Exception e) {
            if (vpnInterface != null) {
                Log.e(TAG, "DNS worker stopped", e);
            }
        }
    }

    private byte[] handleIpv4Dns(byte[] packet) {

        if (packet.length < 28 ||
                (packet[0] >> 4 & 0x0f) != 4) {
            return null;
        }

        int ipHeaderLength = (packet[0] & 0x0f) * 4;

        if (ipHeaderLength < 20 ||
                packet.length < ipHeaderLength + 8) {
            return null;
        }

        if ((packet[9] & 0xff) != 17) return null;

        int totalLength = u16(packet, 2);

        if (totalLength > packet.length ||
                totalLength < ipHeaderLength + 8) {
            return null;
        }

        int udpOffset = ipHeaderLength;
        int destinationPort = u16(packet, udpOffset + 2);

        if (destinationPort != 53) return null;

        int dnsOffset = udpOffset + 8;
        int dnsLength = totalLength - dnsOffset;

        if (dnsLength < 12) return null;

        byte[] query = new byte[dnsLength];

        System.arraycopy(
                packet, dnsOffset, query, 0, dnsLength
        );

        byte[] dnsResponse;
        String domain = readQuestionName(query);

        if (domain == null) return null;

        boolean blocked = isBlocked(domain);

        // Catat setiap domain DNS yang melewati VPN Melolo.
        // File tersimpan di Android/data/com.mrx.floatingblockads/files/
        recordDomain(domain, blocked);

        if (blocked) {
            dnsResponse = blockedResponse(query);
            Log.i(TAG, "BLOCK " + domain);
        } else {
            dnsResponse = forwardDns(query);

            if (dnsResponse == null) {
                dnsResponse = servfailResponse(query);
            }

            Log.i(TAG, "ALLOW " + domain);
        }

        return buildIpv4UdpResponse(
                packet, ipHeaderLength, udpOffset, dnsResponse
        );
    }

    private void recordDomain(String domain, boolean blocked) {
        if (domain == null || domain.isEmpty()) return;

        String clean = domain.trim().toLowerCase(Locale.ROOT);
        while (clean.endsWith(".")) {
            clean = clean.substring(0, clean.length() - 1);
        }

        if (clean.isEmpty() || clean.length() > 253
                || !clean.matches("[a-z0-9._-]+")) {
            return;
        }

        String timestamp = new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss", Locale.US
        ).format(new Date());

        String status = blocked ? "BLOCKED" : "ALLOWED";
        String line = timestamp + " | " + status + " | " + clean + "\n";

        synchronized (MONITOR_LOCK) {
            File dir = getExternalFilesDir(null);
            if (dir == null) {
                dir = getFilesDir();
            }

            File file = new File(dir, MONITOR_FILE);

            try {
                // Batasi ukuran log agar tidak terus membesar.
                if (file.exists() && file.length() > 1024 * 1024) {
                    try (FileOutputStream clear = new FileOutputStream(file, false)) {
                        clear.write("Log direset karena melewati 1 MB\n"
                                .getBytes(StandardCharsets.UTF_8));
                    }
                }

                try (FileOutputStream out = new FileOutputStream(file, true)) {
                    out.write(line.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            } catch (Exception e) {
                Log.w(TAG, "Gagal menyimpan domain monitor", e);
            }
        }
    }

    private byte[] forwardDns(byte[] query) {
        try (DatagramSocket socket = new DatagramSocket()) {

            if (!protect(socket)) {
                Log.e(TAG, "Could not protect upstream DNS socket");
                return null;
            }

            socket.setSoTimeout(3500);

            InetAddress server =
                    InetAddress.getByName(UPSTREAM_DNS);

            DatagramPacket outgoing = new DatagramPacket(
                    query, query.length, server, 53
            );

            socket.send(outgoing);

            byte[] answer = new byte[4096];

            DatagramPacket incoming =
                    new DatagramPacket(answer, answer.length);

            socket.receive(incoming);

            byte[] result = new byte[incoming.getLength()];

            System.arraycopy(
                    incoming.getData(),
                    incoming.getOffset(),
                    result,
                    0,
                    result.length
            );

            return result;

        } catch (SocketTimeoutException e) {
            Log.w(TAG, "Upstream DNS timeout");
            return null;

        } catch (Exception e) {
            Log.e(TAG, "Upstream DNS error", e);
            return null;
        }
    }
    
    private boolean isBlocked(String domain) {

    String d = domain.toLowerCase(Locale.ROOT);

    String[] blocked = {
            // Google Ads
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.com",
            "googleusercontent.com",

            // Ad networks
            "adnxs.com",
            "applovin.com",
            "unityads.unity3d.com",
            "isnssdk.com",
            "pipopay.com",
            "purehomeidn.net",
            "adtiming.com",
            "unity3d.com",
            "vungle.com",
            "ironsrc.com",
            "moloco.com",
            "pangle.io",
            "fizzopic.org",
            "byteoversea.com",
            "tmtreader.com",
            "facebook.com",
            "akamai.net",
            "ibytedtos.com",
            "i18n-pglstatp.com",
            "sf16-static.i18n-pglstatp.com",
            
            // Newdomain
            "share-sg.isnssdk.com",
            "p16-novel-sg.ibyteimg.com",
            "tnc16-alisg.isnssdk.com",
            "p19-novel-sg.ibyteimg.com",
            "u1gdzm-launches.appsflyersdk.com",
            "mssdk-s.byteintl.com",
            "log16-normal-alisg.tiktokv.com",
            "imasdk.googleapis.com",
            "manifest.googlevideo.com",
            "www.gstatic.com",
            "fonts.gstatic.com",
            "i.isnssdk.com",
            "mon.isnssdk.com",
            "p16-novel-sg.ibyteimg.com",
            "isnssdk.com",
            "ibyteimg.com",
            "appsflyersdk.com",
            "byteintl.com",
            "tiktokv.com",
            "byteintlapi.com",
            "firebaselogging.googleapis.com",
            "www.googletagservices.com",
            "fonts.googleapis.com",
            "googleapis.com",
            "googletagservices.com",
            "q",
            "v19-ml.melolostatic.com",
            "p16-common-sign.tiktokcdn.com",
            "v16-ml.melolostatic.com",
            
            // Alternatif jaringan iklan
            "doubleverify.com",
            "applvn.com",
            "tiktokpangle-b.us",
            "inmobi.com",
            "taxssp.com",
            "liftoff.io",
            "taxsdk.com",
            "taxsdkgo.com",
            "mtgglobals.com",
            "config.ssp.taxsdk.com",
            "config.ssp.taxsdkgo.com",

            // Pangle additional endpoint
            "tiktokpangle.us",

            // InMobi
            "inmobicdn.net",
            "supply.inmobicdn.net",
            "i.l-new.inmobicdn.net",

            // Moloco creative delivery
            "adsmoloco.com",
            "cdn-f.adsmoloco.com",
            "noti-asia.adsmoloco.com",

            // Liftoff
            "impression-asia.liftoff.io",
            "adexp.liftoff.io",
            "cdn.liftoff-creatives.io",
            "click.liftoff.io",
            "liftoff.io",
    };

    for (String item : blocked) {
        if (d.equals(item) || d.endsWith("." + item)) {
            return true;
        }
    }

    return false;
}

    private String readQuestionName(byte[] dns) {
        try {
            if (dns.length < 17 || u16(dns, 4) < 1) {
                return null;
            }

            StringBuilder name = new StringBuilder();
            int p = 12;

            while (p < dns.length) {
                int labelLength = dns[p++] & 0xff;

                if (labelLength == 0) break;

                if ((labelLength & 0xc0) != 0 ||
                        p + labelLength > dns.length) {
                    return null;
                }

                if (name.length() > 0) {
                    name.append('.');
                }

                name.append(new String(
                        dns, p, labelLength, "US-ASCII"
                ));

                p += labelLength;
            }

            if (p + 4 > dns.length) return null;

            return name.toString().toLowerCase(Locale.ROOT);

        } catch (Exception e) {
            return null;
        }
    }

    private int questionEnd(byte[] dns) {

        int p = 12;

        while (p < dns.length) {
            int n = dns[p++] & 0xff;

            if (n == 0) break;

            if ((n & 0xc0) != 0 || p + n > dns.length) {
                return -1;
            }

            p += n;
        }

        return p + 4 <= dns.length ? p + 4 : -1;
    }

    private byte[] blockedResponse(byte[] query) {
        try {
            int end = questionEnd(query);

            if (end < 0) {
                return servfailResponse(query);
            }

            int type = u16(query, end - 4);
            boolean answerA = type == 1;

            ByteArrayOutputStream out =
                    new ByteArrayOutputStream();

            out.write(query, 0, 2);
            out.write(0x81);
            out.write(0x80);

            out.write(query, 4, 2);

            out.write(0);
            out.write(answerA ? 1 : 0);

            out.write(0);
            out.write(0);

            out.write(0);
            out.write(0);

            out.write(query, 12, end - 12);

            if (answerA) {
                byte[] rr = {
                        (byte) 0xc0, 0x0c,
                        0, 1,
                        0, 1,
                        0, 0, 0, 60,
                        0, 4,
                        0, 0, 0, 0
                };

                out.write(rr);
            }

            return out.toByteArray();

        } catch (Exception e) {
            return servfailResponse(query);
        }
    }

    private byte[] servfailResponse(byte[] query) {

        byte[] result = query.clone();

        if (result.length >= 12) {
            result[2] = (byte) 0x81;
            result[3] = (byte) 0x82;

            result[6] = 0;
            result[7] = 0;

            result[8] = 0;
            result[9] = 0;

            result[10] = 0;
            result[11] = 0;
        }

        return result;
    }

    private byte[] buildIpv4UdpResponse(
            byte[] request,
            int ipLength,
            int udpOffset,
            byte[] dns
    ) {
        int size = ipLength + 8 + dns.length;

        if (size > 65535) return null;

        byte[] result = new byte[size];

        System.arraycopy(
                request, 0, result, 0, ipLength + 8
        );

        System.arraycopy(request, 16, result, 12, 4);
        System.arraycopy(request, 12, result, 16, 4);

        result[udpOffset] = request[udpOffset + 2];
        result[udpOffset + 1] = request[udpOffset + 3];

        result[udpOffset + 2] = request[udpOffset];
        result[udpOffset + 3] = request[udpOffset + 1];

        put16(result, 2, size);
        put16(result, udpOffset + 4, 8 + dns.length);

        result[udpOffset + 6] = 0;
        result[udpOffset + 7] = 0;

        System.arraycopy(
                dns, 0, result, ipLength + 8, dns.length
        );

        result[10] = 0;
        result[11] = 0;

        put16(result, 10, checksum(result, 0, ipLength));

        return result;
    }

    private int checksum(byte[] data, int offset, int length) {

        long sum = 0;

        for (int i = offset; i < offset + length; i += 2) {
            int value = (data[i] & 0xff) << 8;

            if (i + 1 < offset + length) {
                value |= data[i + 1] & 0xff;
            }

            sum += value;
        }

        while ((sum >> 16) != 0) {
            sum = (sum & 0xffff) + (sum >> 16);
        }

        return (int) (~sum) & 0xffff;
    }

    private int u16(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 8)
                | (data[offset + 1] & 0xff);
    }

    private void put16(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >> 8);
        data[offset + 1] = (byte) value;
    }

    @Override
    public void onDestroy() {

        Log.e(TAG, "VPN SERVICE DESTROYED");

        // Matikan status VPN
        getSharedPreferences("adblock", MODE_PRIVATE)
                .edit().putBoolean("vpn_active", false).apply();

        if (worker != null) {
            worker.interrupt();
        }

        try {
            if (vpnInterface != null) {
                vpnInterface.close();
                vpnInterface = null;
            }
        } catch (Exception e) {
            Log.e(TAG, "VPN close failed", e);
        }

        stopForeground(true);
        super.onDestroy();
    }
}
