package com.together.couple;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "TogetherLocation")
public class TogetherLocationPlugin extends Plugin {
    @PluginMethod
    public void start(PluginCall call) {
        if (ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            call.reject("Location permission is not granted. Allow location permission for Together first.");
            return;
        }
        String[] required = {"apiKey", "databaseURL", "room", "uid", "idToken", "refreshToken"};
        for (String key : required) {
            if (call.getString(key) == null || call.getString(key).isEmpty()) {
                call.reject("Missing required setting: " + key);
                return;
            }
        }
        Intent intent = new Intent(getContext(), TogetherLocationService.class);
        intent.setAction(TogetherLocationService.ACTION_START);
        for (String key : required) intent.putExtra(key, call.getString(key));
        intent.putExtra("nickname", call.getString("nickname", "Together user"));
        intent.putExtra("intervalMs", Math.max(10000, call.getInt("intervalMs", 10000)));
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(intent);
            else getContext().startService(intent);
            JSObject result = new JSObject(); result.put("started", true); call.resolve(result);
        } catch (Exception e) { call.reject("Android could not start location sharing: " + e.getMessage()); }
    }
    @PluginMethod
    public void stop(PluginCall call) {
        Intent intent = new Intent(getContext(), TogetherLocationService.class);
        intent.setAction(TogetherLocationService.ACTION_STOP);
        try { getContext().startService(intent); JSObject r = new JSObject(); r.put("stopped", true); call.resolve(r); }
        catch (Exception e) { call.reject("Could not stop location sharing: " + e.getMessage()); }
    }
}
