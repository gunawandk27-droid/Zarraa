
package com.together.couple;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.os.VibrationEffect;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

@CapacitorPlugin(
    name = "TogetherLocation",
    permissions = {
        @Permission(
            alias = "notifications",
            strings = { Manifest.permission.POST_NOTIFICATIONS }
        )
    }
)
public class TogetherLocationPlugin extends Plugin {

    @PluginMethod
    public void start(PluginCall call) {
        if (ContextCompat.checkSelfPermission(
            getContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
            getContext(), Manifest.permission.ACCESS_COARSE_LOCATION
        ) != PackageManager.PERMISSION_GRANTED) {
            call.reject("Location permission is not granted.");
            return;
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            getPermissionState("notifications") != PermissionState.GRANTED) {
            requestPermissionForAlias(
                "notifications", call, "notificationPermissionCallback"
            );
            return;
        }

        startLocationService(call);
    }

    @PermissionCallback
    private void notificationPermissionCallback(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33 &&
            getPermissionState("notifications") != PermissionState.GRANTED) {
            call.reject("Notification permission was not granted.");
            return;
        }

        startLocationService(call);
    }

    private void startLocationService(PluginCall call) {
        String[] required = {
            "apiKey", "databaseURL", "room", "uid",
            "idToken", "refreshToken"
        };

        for (String key : required) {
            if (call.getString(key) == null ||
                call.getString(key).isEmpty()) {
                call.reject("Missing required setting: " + key);
                return;
            }
        }

        Intent intent = new Intent(
            getContext(), TogetherLocationService.class
        );
        intent.setAction(TogetherLocationService.ACTION_START);

        for (String key : required) {
            intent.putExtra(key, call.getString(key));
        }

        intent.putExtra(
            "nickname", call.getString("nickname", "Together user")
        );
        intent.putExtra(
            "intervalMs",
            Math.max(10000, call.getInt("intervalMs", 10000))
        );

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                getContext().startForegroundService(intent);
            } else {
                getContext().startService(intent);
            }

            JSObject result = new JSObject();
            result.put("started", true);
            call.resolve(result);

        } catch (Exception e) {
            call.reject("Could not start location sharing: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        Intent intent = new Intent(
            getContext(), TogetherLocationService.class
        );
        intent.setAction(TogetherLocationService.ACTION_STOP);

        try {
            getContext().startService(intent);
            JSObject result = new JSObject();
            result.put("stopped", true);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Could not stop location sharing: " + e.getMessage());
        }
    }

    @PluginMethod
    public void startBuzz(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33 &&
            getPermissionState("notifications") != PermissionState.GRANTED) {
            requestPermissionForAlias(
                "notifications", call, "buzzNotificationPermissionCallback"
            );
            return;
        }

        startBuzzService(call);
    }

    @PermissionCallback
    private void buzzNotificationPermissionCallback(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33 &&
            getPermissionState("notifications") != PermissionState.GRANTED) {
            call.reject("Notification permission is required for Buzz.");
            return;
        }

        startBuzzService(call);
    }

    private void startBuzzService(PluginCall call) {
        String[] required = {
            "apiKey", "databaseURL", "room", "uid",
            "idToken", "refreshToken"
        };

        for (String key : required) {
            if (call.getString(key) == null ||
                call.getString(key).isEmpty()) {
                call.reject("Missing Buzz setting: " + key);
                return;
            }
        }

        Intent intent = new Intent(
            getContext(), TogetherBuzzService.class
        );
        intent.setAction(TogetherBuzzService.ACTION_START);

        for (String key : required) {
            intent.putExtra(key, call.getString(key));
        }

        intent.putExtra(
            "nickname", call.getString("nickname", "Together user")
        );

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                getContext().startForegroundService(intent);
            } else {
                getContext().startService(intent);
            }

            JSObject result = new JSObject();
            result.put("started", true);
            call.resolve(result);

        } catch (Exception e) {
            call.reject("Could not start Buzz: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stopBuzz(PluginCall call) {
        Intent intent = new Intent(
            getContext(), TogetherBuzzService.class
        );
        intent.setAction(TogetherBuzzService.ACTION_STOP);

        try {
            getContext().startService(intent);
            JSObject result = new JSObject();
            result.put("stopped", true);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Could not stop Buzz: " + e.getMessage());
        }
    }

    // Direct vibration test without notification
    @PluginMethod
    public void testVibration(PluginCall call) {
        try {
            Vibrator vibrator;

            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager =
                    (VibratorManager) getContext().getSystemService(
                        android.content.Context.VIBRATOR_MANAGER_SERVICE
                    );

                if (manager == null) {
                    call.reject("VibratorManager unavailable");
                    return;
                }

                vibrator = manager.getDefaultVibrator();

            } else {
                vibrator = (Vibrator) getContext().getSystemService(
                    android.content.Context.VIBRATOR_SERVICE
                );
            }

            if (vibrator == null || !vibrator.hasVibrator()) {
                call.reject("No vibrator available");
                return;
            }

            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        new long[]{0, 500, 200, 800},
                        new int[]{0, 255, 0, 255},
                        -1
                    )
                );
            } else {
                vibrator.vibrate(
                    new long[]{0, 500, 200, 800}, -1
                );
            }

            JSObject result = new JSObject();
            result.put("success", true);
            call.resolve(result);

        } catch (Exception e) {
            call.reject(
                "Direct vibration failed: " + e.getMessage()
            );
        }
    }

    @PluginMethod
    public void isRunning(PluginCall call) {
        boolean running = false;

        ActivityManager manager = (ActivityManager)
            getContext().getSystemService(
                android.content.Context.ACTIVITY_SERVICE
            );

        if (manager != null) {
            for (ActivityManager.RunningServiceInfo service :
                manager.getRunningServices(Integer.MAX_VALUE)) {

                ComponentName component = service.service;

                if (component != null &&
                    component.getClassName().equals(
                        TogetherLocationService.class.getName()
                    )) {
                    running = true;
                    break;
                }
            }
        }

        JSObject result = new JSObject();
        result.put("running", running);
        call.resolve(result);
    }
}
