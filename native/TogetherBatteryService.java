
package com.together.couple;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.io.OutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class TogetherBatteryService extends Service {

    public static final String ACTION_START = "BATTERY_START";
    public static final String ACTION_STOP = "BATTERY_STOP";

    private static final String CHANNEL = "together_battery";
    private static final int NOTIFICATION_ID = 7230;
    private static final long INTERVAL = 5 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private String databaseURL;
    private String room;
    private String uid;
    private String idToken;
    private String apiKey;
    private String refreshToken;

    private boolean uploading = false;

    private final Runnable uploadTask = new Runnable() {
        @Override
        public void run() {
            new Thread(() -> uploadBattery()).start();
            handler.postDelayed(this, INTERVAL);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        if (intent == null) return START_STICKY;

        String action = intent.getAction();

        if (ACTION_STOP.equals(action)) {
            stopSharing();
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action)) {

            apiKey = intent.getStringExtra("apiKey");
            databaseURL = intent.getStringExtra("databaseURL");
            room = intent.getStringExtra("room");
            uid = intent.getStringExtra("uid");
            idToken = intent.getStringExtra("idToken");
            refreshToken = intent.getStringExtra("refreshToken");

            if (apiKey == null || databaseURL == null ||
                room == null || uid == null || idToken == null) {
                stopSelf();
                return START_NOT_STICKY;
            }

            startForeground(NOTIFICATION_ID, createNotification());

            handler.removeCallbacks(uploadTask);
            uploadTask.run();
        }

        return START_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL,
                "Battery Sharing",
                NotificationManager.IMPORTANCE_LOW
            );

            NotificationManager manager =
                getSystemService(NotificationManager.class);

            manager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification() {
        Notification.Builder builder =
            Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL)
            : new Notification.Builder(this);

        return builder
            .setContentTitle("Together Battery Sharing")
            .setContentText("Sharing battery status with your partner")
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setOngoing(true)
            .build();
    }

    private void uploadBattery() {
        if (uploading) return;
        uploading = true;

        HttpURLConnection connection = null;

        try {
            Intent battery = registerReceiver(
                null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            );

            if (battery == null) return;

            int level = battery.getIntExtra(
                BatteryManager.EXTRA_LEVEL, -1
            );

            int scale = battery.getIntExtra(
                BatteryManager.EXTRA_SCALE, -1
            );

            int status = battery.getIntExtra(
                BatteryManager.EXTRA_STATUS, -1
            );

            if (level < 0 || scale <= 0) return;

            int percentage = Math.round(level * 100f / scale);

            boolean charging =
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL;

            JSONObject data = new JSONObject();
            data.put("level", percentage);
            data.put("charging", charging);
            data.put("updatedAt", System.currentTimeMillis());
            data.put("sharing", true);

            String urlText =
                databaseURL + "/rooms/" + room +
                "/battery/" + uid + ".json?auth=" + idToken;

            URL url = new URL(urlText);
            connection = (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("PUT");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setDoOutput(true);
            connection.setRequestProperty(
                "Content-Type", "application/json"
            );

            byte[] body = data.toString().getBytes(StandardCharsets.UTF_8);

            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }

            connection.getResponseCode();

        } catch (Exception e) {
            android.util.Log.e("TogetherBattery", "Upload failed", e);
        } finally {
            if (connection != null) connection.disconnect();
            uploading = false;
        }
    }

    private void stopSharing() {
        handler.removeCallbacks(uploadTask);

        new Thread(() -> {
            HttpURLConnection connection = null;

            try {
                JSONObject data = new JSONObject();
                data.put("sharing", false);
                data.put("updatedAt", System.currentTimeMillis());

                URL url = new URL(
                    databaseURL + "/rooms/" + room +
                    "/battery/" + uid + ".json?auth=" + idToken
                );

                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("PUT");
                connection.setDoOutput(true);
                connection.setConnectTimeout(10000);

                try (OutputStream output = connection.getOutputStream()) {
                    output.write(data.toString().getBytes(StandardCharsets.UTF_8));
                }

                connection.getResponseCode();

            } catch (Exception e) {
                android.util.Log.e("TogetherBattery", "Stop failed", e);
            } finally {
                if (connection != null) connection.disconnect();
                stopForeground(true);
                stopSelf();
            }
        }).start();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(uploadTask);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

