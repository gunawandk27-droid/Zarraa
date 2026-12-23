
package com.together.couple;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicInteger;

public class TogetherBuzzService extends Service {

    public static final String ACTION_START =
        "com.together.couple.BUZZ_START";
    public static final String ACTION_STOP =
        "com.together.couple.BUZZ_STOP";

    private static final String CHANNEL = "together_buzz";
    private static final String ALERT_CHANNEL =
        "together_buzz_alerts_v2";

    private static final int NOTIFICATION_ID = 7220;
    private static final AtomicInteger buzzIds =
        new AtomicInteger(7300);

    private String apiKey, databaseURL, room, uid;
    private String idToken, refreshToken, nickname;

    private final Handler handler =
        new Handler(Looper.getMainLooper());

    private volatile boolean active = false;
    private volatile boolean checking = false;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!active) return;

            if (!checking) {
                checking = true;

                new Thread(() -> {
                    try {
                        checkBuzzMessages();
                    } catch (Exception e) {
                        android.util.Log.e(
                            "TogetherBuzz",
                            "Buzz check failed", e
                        );
                    } finally {
                        checking = false;
                    }
                }).start();
            }

            handler.postDelayed(this, 10000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
    }

    @Override
    public int onStartCommand(
        Intent intent, int flags, int startId
    ) {

        if (intent != null &&
            ACTION_STOP.equals(intent.getAction())) {
            stopBuzz();
            return START_NOT_STICKY;
        }

        if (intent != null &&
            ACTION_START.equals(intent.getAction())) {

            apiKey = intent.getStringExtra("apiKey");
            databaseURL = intent.getStringExtra("databaseURL");
            room = intent.getStringExtra("room");
            uid = intent.getStringExtra("uid");
            nickname = intent.getStringExtra("nickname");
            idToken = intent.getStringExtra("idToken");
            refreshToken = intent.getStringExtra("refreshToken");

            getPrefs().edit()
                .putString("apiKey", apiKey)
                .putString("databaseURL", databaseURL)
                .putString("room", room)
                .putString("uid", uid)
                .putString("nickname", nickname)
                .putString("idToken", idToken)
                .putString("refreshToken", refreshToken)
                .apply();

        } else if (intent == null) {

            android.content.SharedPreferences p = getPrefs();

            apiKey = p.getString("apiKey", null);
            databaseURL = p.getString("databaseURL", null);
            room = p.getString("room", null);
            uid = p.getString("uid", null);
            nickname = p.getString(
                "nickname", "Together user"
            );
            idToken = p.getString("idToken", null);
            refreshToken = p.getString("refreshToken", null);
        }

        if (apiKey == null || databaseURL == null ||
            room == null || uid == null ||
            idToken == null || refreshToken == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(
            NOTIFICATION_ID,
            buildStatusNotification()
        );

        active = true;
        handler.removeCallbacks(pollTask);
        handler.post(pollTask);

        return START_STICKY;
    }

    private android.content.SharedPreferences getPrefs() {
        return getSharedPreferences(
            "together_buzz", MODE_PRIVATE
        );
    }

    private void createChannels() {

        if (Build.VERSION.SDK_INT >= 26) {

            NotificationManager nm =
                (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);

            NotificationChannel status =
                new NotificationChannel(
                    CHANNEL,
                    "Together Buzz service",
                    NotificationManager.IMPORTANCE_LOW
                );

            status.setDescription(
                "Active while Buzz receiving is enabled."
            );

            nm.createNotificationChannel(status);

            NotificationChannel alerts =
                new NotificationChannel(
                    ALERT_CHANNEL,
                    "Together Buzz alerts",
                    NotificationManager.IMPORTANCE_HIGH
                );

            alerts.setDescription(
                "Vibrates when your partner sends a Buzz."
            );

            alerts.enableVibration(true);
            alerts.setVibrationPattern(
                new long[]{0, 500, 200, 800}
            );
            alerts.setLockscreenVisibility(
                Notification.VISIBILITY_PUBLIC
            );

            nm.createNotificationChannel(alerts);
        }
    }

    private Notification buildStatusNotification() {

        Intent stop = new Intent(
            this, TogetherBuzzService.class
        );

        stop.setAction(ACTION_STOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;

        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent pi = PendingIntent.getService(
            this, 7222, stop, flags
        );

        return new NotificationCompat.Builder(
            this, CHANNEL
        )
            .setSmallIcon(getApplicationInfo().icon)
            .setContentTitle("Together Buzz is active 💗")
            .setContentText(
                "This phone can receive Buzz from your partner."
            )
            .setOngoing(true)
            .setCategory(
                NotificationCompat.CATEGORY_SERVICE
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Turn off Buzz",
                pi
            )
            .build();
    }

    private void checkBuzzMessages() throws Exception {

        String base = databaseURL.replaceAll("/+$", "");

        String path = base + "/rooms/" + enc(room) +
            "/buzz/" + enc(uid) + ".json?auth=" + enc(idToken);

        String body = request(path, "GET", null);

        if (body == null || "null".equals(body)) return;

        JSONObject messages = new JSONObject(body);
        Iterator<String> keys = messages.keys();

        while (keys.hasNext()) {

            String key = keys.next();
            JSONObject message = messages.optJSONObject(key);

            if (message == null) continue;

            String from = message.optString("from", "");
            String fromName = message.optString(
                "fromName", "Your partner"
            );
            long at = message.optLong("at", 0L);

            if (from.isEmpty() || from.equals(uid) || at <= 0) {
                deleteMessage(base, key);
                continue;
            }

            // Trigger direct vibration on the main thread.
            handler.post(() -> vibratePhone());

            showBuzzNotification(fromName);
            deleteMessage(base, key);
        }
    }

    private void deleteMessage(String base, String key) {
        try {
            String url = base + "/rooms/" + enc(room) +
                "/buzz/" + enc(uid) + "/" + enc(key) +
                ".json?auth=" + enc(idToken);

            request(url, "DELETE", null);

        } catch (Exception e) {
            android.util.Log.e(
                "TogetherBuzz",
                "Could not remove received Buzz", e
            );
        }
    }

    // Direct vibration for Android 10 and newer.
    private void vibratePhone() {
        try {
            Vibrator vibrator;

            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager =
                    (VibratorManager) getSystemService(
                        VIBRATOR_MANAGER_SERVICE
                    );

                if (manager == null) {
                    android.util.Log.e(
                        "TogetherBuzz",
                        "VibratorManager unavailable"
                    );
                    return;
                }

                vibrator = manager.getDefaultVibrator();

            } else {
                vibrator = (Vibrator)
                    getSystemService(VIBRATOR_SERVICE);
            }

            if (vibrator == null || !vibrator.hasVibrator()) {
                android.util.Log.e(
                    "TogetherBuzz",
                    "Device has no vibrator"
                );
                return;
            }

            vibrator.cancel();

            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        1200,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                );
            } else {
                vibrator.vibrate(1200);
            }

            android.util.Log.d(
                "TogetherBuzz",
                "Direct vibration requested"
            );

        } catch (Exception e) {
            android.util.Log.e(
                "TogetherBuzz",
                "Vibration error",
                e
            );
        }
    }

    private void showBuzzNotification(String sender) {

        Notification notification =
            new NotificationCompat.Builder(
                this, ALERT_CHANNEL
            )
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Together 💗")
                .setContentText(
                    sender + " sent you a Buzz!"
                )
                .setPriority(
                    NotificationCompat.PRIORITY_MAX
                )
                .setCategory(
                    NotificationCompat.CATEGORY_MESSAGE
                )
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setVibrate(
                    new long[]{0, 500, 200, 800}
                )
                .build();

        NotificationManager manager =
            (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);

        manager.notify(
            buzzIds.incrementAndGet(),
            notification
        );
    }

    private synchronized void refreshToken()
        throws Exception {

        String body =
            "grant_type=refresh_token&refresh_token=" +
            enc(refreshToken);

        HttpURLConnection c = (HttpURLConnection)
            new URL(
                "https://securetoken.googleapis.com/v1/token?key=" +
                enc(apiKey)
            ).openConnection();

        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);

        c.setRequestProperty(
            "Content-Type",
            "application/x-www-form-urlencoded"
        );

        try (OutputStream o = c.getOutputStream()) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }

        JSONObject result =
            new JSONObject(readResponse(c));

        idToken = result.getString("id_token");

        if (result.has("refresh_token")) {
            refreshToken = result.getString("refresh_token");
        }

        getPrefs().edit()
            .putString("idToken", idToken)
            .putString("refreshToken", refreshToken)
            .apply();
    }

    private String request(
        String url, String method, String body
    ) throws Exception {

        HttpURLConnection c =
            (HttpURLConnection)
                new URL(url).openConnection();

        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);

        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty(
                "Content-Type", "application/json"
            );

            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(
                    StandardCharsets.UTF_8
                ));
            }
        }

        try {
            return readResponse(c);

        } catch (Exception e) {

            if (c.getResponseCode() == 401) {
                refreshToken();

                return request(
                    url.replaceAll(
                        "auth=[^&]*",
                        "auth=" + enc(idToken)
                    ),
                    method,
                    body
                );
            }

            throw e;
        }
    }

    private String readResponse(
        HttpURLConnection c
    ) throws Exception {

        int code = c.getResponseCode();

        InputStream in =
            code >= 200 && code < 300
                ? c.getInputStream()
                : c.getErrorStream();

        StringBuilder result = new StringBuilder();

        if (in != null) {
            try (BufferedReader reader =
                new BufferedReader(
                    new InputStreamReader(
                        in, StandardCharsets.UTF_8
                    )
                )) {

                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }
            }
        }

        c.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception(
                "HTTP " + code + ": " + result
            );
        }

        return result.toString();
    }

    private String enc(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private void stopBuzz() {

        active = false;
        handler.removeCallbacks(pollTask);

        getPrefs().edit().clear().apply();

        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        active = false;
        handler.removeCallbacks(pollTask);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
