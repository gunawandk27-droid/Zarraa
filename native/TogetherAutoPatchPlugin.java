package com.together.couple;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@CapacitorPlugin(name = "TogetherAutoPatch")
public class TogetherAutoPatchPlugin extends Plugin {
    private static final String PREFS = "TogetherAutoPatch";
    private static final String KEY_VERSION = "patchVersion";
    private static final String MANIFEST_URL = "https://raw.githubusercontent.com/gunawandk27-droid/Zarraa/main/autopatch/latest.json";

    @PluginMethod
    public void checkForUpdate(PluginCall call) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(MANIFEST_URL).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            if (status != 200) throw new Exception("Manifest HTTP " + status);
            JSONObject manifest = new JSONObject(readAll(connection.getInputStream()));
            String version = manifest.optString("version", "");
            String sha256 = manifest.optString("sha256", "").toLowerCase(Locale.US);
            String zipUrl = manifest.optString("url", "");
            if (version.isEmpty() || !sha256.matches("[a-f0-9]{64}") || !zipUrl.startsWith("https://raw.githubusercontent.com/gunawandk27-droid/Zarraa/main/autopatch/")) {
                throw new Exception("Invalid update manifest");
            }
            String installed = getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VERSION, "0");
            boolean available = compare(version, installed) > 0;
            JSObject result = new JSObject();
            result.put("available", available);
            result.put("version", version);
            result.put("installedVersion", installed);
            result.put("sha256", sha256);
            result.put("url", zipUrl);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Update check failed: " + e.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    @PluginMethod
    public void downloadAndApply(PluginCall call) {
        HttpURLConnection connection = null;
        File tempDir = null;
        try {
            String version = call.getString("version", "");
            String expectedSha = call.getString("sha256", "").toLowerCase(Locale.US);
            String zipUrl = call.getString("url", "");
            if (version.isEmpty() || !expectedSha.matches("[a-f0-9]{64}") || !zipUrl.startsWith("https://raw.githubusercontent.com/gunawandk27-droid/Zarraa/main/autopatch/")) {
                throw new Exception("Invalid patch details");
            }

            connection = (HttpURLConnection) new URL(zipUrl).openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(30000);
            int status = connection.getResponseCode();
            if (status != 200) throw new Exception("Patch download HTTP " + status);

            File zipFile = new File(getContext().getCacheDir(), "together-patch.zip");

long totalBytes = connection.getContentLengthLong();
long downloadedBytes = 0;

try (InputStream in = new BufferedInputStream(connection.getInputStream());
     FileOutputStream out = new FileOutputStream(zipFile)) {

    byte[] buffer = new byte[8192];
    int count;

    while ((count = in.read(buffer)) != -1) {
        out.write(buffer, 0, count);
        downloadedBytes += count;

        JSObject progress = new JSObject();
        progress.put("downloaded", downloadedBytes);
        progress.put("total", totalBytes);
        progress.put("percent",
            totalBytes > 0
                ? (int)(downloadedBytes * 100 / totalBytes)
                : -1
        );

        notifyListeners("downloadProgress", progress);
    }
}
            }
            String actualSha = sha256(zipFile);
            if (!actualSha.equals(expectedSha)) throw new Exception("SHA-256 mismatch. Patch rejected.");

            tempDir = new File(getContext().getFilesDir(), "webpatch_tmp");
            deleteRecursively(tempDir);
            if (!tempDir.mkdirs() && !tempDir.isDirectory()) throw new Exception("Cannot create patch folder");
            boolean foundIndex = false;
            try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zipFile))) {
                ZipEntry entry;
                while ((entry = zin.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (entry.isDirectory()) continue;
                    // This first release intentionally supports only the single-file web app bundle.
                    if (!"index.html".equals(name)) throw new Exception("Unsupported patch file: " + name);
                    File target = new File(tempDir, "index.html");
                    try (FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[8192]; int count;
                        while ((count = zin.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                    foundIndex = true;
                }
            }
            if (!foundIndex || !new File(tempDir, "index.html").isFile()) throw new Exception("Patch does not contain index.html");

            File liveDir = new File(getContext().getFilesDir(), "webpatch");
            File backupDir = new File(getContext().getFilesDir(), "webpatch_old");
            deleteRecursively(backupDir);
            if (liveDir.exists() && !liveDir.renameTo(backupDir)) throw new Exception("Cannot prepare patch backup");
            if (!tempDir.renameTo(liveDir)) {
                if (backupDir.exists()) backupDir.renameTo(liveDir);
                throw new Exception("Cannot activate downloaded patch");
            }

            SharedPreferences prefs = getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_VERSION, version).apply();
            getBridge().setServerBasePath(liveDir.getAbsolutePath());
            getContext().getSharedPreferences("CapWebViewSettings", Activity.MODE_PRIVATE)
                .edit().putString("serverBasePath", liveDir.getAbsolutePath()).apply();

            JSObject result = new JSObject();
            result.put("applied", true);
            result.put("version", version);
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Patch failed: " + e.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static int compare(String a, String b) {
        try { return Long.compare(Long.parseLong(a), Long.parseLong(b)); }
        catch (Exception ignored) { return a.compareTo(b); }
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096]; int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        return out.toString("UTF-8");
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format(Locale.US, "%02x", b & 0xff));
        return hex.toString();
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
