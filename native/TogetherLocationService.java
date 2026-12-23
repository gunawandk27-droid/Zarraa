package com.together.couple;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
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

public class TogetherLocationService extends Service implements LocationListener {
    public static final String ACTION_START = "com.together.couple.LOCATION_START";
    public static final String ACTION_STOP = "com.together.couple.LOCATION_STOP";
    private static final String CHANNEL = "together_location";
    private static final int NOTIFICATION_ID = 7210;
    private LocationManager locationManager;
    private String apiKey, databaseURL, room, uid, nickname, idToken, refreshToken;
    private long intervalMs = 10000L, lastUpload = 0L, lastTokenRefresh = 0L;
    private volatile boolean uploading = false;

    @Override public void onCreate() { super.onCreate(); locationManager = (LocationManager)getSystemService(Context.LOCATION_SERVICE); createChannel(); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) { stopTracking(); return START_NOT_STICKY; }
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            apiKey=intent.getStringExtra("apiKey"); databaseURL=intent.getStringExtra("databaseURL");
            room=intent.getStringExtra("room"); uid=intent.getStringExtra("uid"); nickname=intent.getStringExtra("nickname");
            idToken=intent.getStringExtra("idToken"); refreshToken=intent.getStringExtra("refreshToken");
            intervalMs=Math.max(10000L,intent.getLongExtra("intervalMs",10000L));
            getPrefs().edit().putString("apiKey",apiKey).putString("databaseURL",databaseURL).putString("room",room)
                .putString("uid",uid).putString("nickname",nickname).putString("idToken",idToken)
                .putString("refreshToken",refreshToken).putLong("intervalMs",intervalMs).apply();
        } else if (intent == null) {
            android.content.SharedPreferences p=getPrefs(); apiKey=p.getString("apiKey",null); databaseURL=p.getString("databaseURL",null);
            room=p.getString("room",null); uid=p.getString("uid",null); nickname=p.getString("nickname","Together user");
            idToken=p.getString("idToken",null); refreshToken=p.getString("refreshToken",null); intervalMs=p.getLong("intervalMs",10000L);
        }
        if (apiKey==null||databaseURL==null||room==null||uid==null||idToken==null||refreshToken==null) { stopSelf(); return START_NOT_STICKY; }
        startForeground(NOTIFICATION_ID, buildNotification()); requestLocationUpdates(); return START_STICKY;
    }
    private android.content.SharedPreferences getPrefs(){ return getSharedPreferences("together_location",MODE_PRIVATE); }
    private void createChannel(){
        if(Build.VERSION.SDK_INT>=26){ NotificationChannel c=new NotificationChannel(CHANNEL,"Together location sharing",NotificationManager.IMPORTANCE_LOW);
            c.setDescription("Visible while your location is being shared with your partner.");
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c); }
    }
    private Notification buildNotification(){
        Intent stop=new Intent(this,TogetherLocationService.class); stop.setAction(ACTION_STOP);
        int flags=PendingIntent.FLAG_UPDATE_CURRENT; if(Build.VERSION.SDK_INT>=23) flags|=PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi=PendingIntent.getService(this,7211,stop,flags);
        return new NotificationCompat.Builder(this,CHANNEL).setSmallIcon(getApplicationInfo().icon)
            .setContentTitle("Together – Location sharing is active")
            .setContentText("Your location is being shared with your partner.")
            .setOngoing(true).setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause,"Stop sharing",pi).build();
    }
    private void requestLocationUpdates(){
        try {
            if(Build.VERSION.SDK_INT>=23 && checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){ stopSelf(); return; }
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,intervalMs,0f,this,Looper.getMainLooper());
            try { locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,intervalMs,0f,this,Looper.getMainLooper()); } catch(Exception ignored) {}
            Location last=locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER); if(last!=null) onLocationChanged(last);
        } catch(Exception e){ android.util.Log.e("TogetherLocation","Could not request GPS",e); stopSelf(); }
    }
    @Override public void onLocationChanged(Location location){
        if(location==null)return; long now=System.currentTimeMillis(); if(now-lastUpload<intervalMs||uploading)return;
        lastUpload=now; final double lat=location.getLatitude(),lng=location.getLongitude(); new Thread(()->uploadPoint(lat,lng,now)).start();
    }
    private void uploadPoint(double lat,double lng,long at){
        if(uploading)return; uploading=true;
        try {
            if(System.currentTimeMillis()-lastTokenRefresh>45L*60L*1000L) refreshIdToken();
            JSONObject point=new JSONObject(); point.put("lat",lat); point.put("lng",lng); point.put("name",nickname==null?"Together user":nickname); point.put("at",at);
            JSONObject live=new JSONObject(point.toString()); live.put("updatedAt",at);
            String base=databaseURL.replaceAll("/+$",""); String auth=enc(idToken);
            request(base+"/rooms/"+enc(room)+"/locations/"+enc(uid)+".json?auth="+auth,"PUT",live.toString());
            request(base+"/rooms/"+enc(room)+"/history/"+enc(uid)+".json?auth="+auth,"POST",point.toString());
            pruneOldHistory(base,auth,at-24L*60L*60L*1000L);
        } catch(Exception e){ android.util.Log.e("TogetherLocation","Location upload failed",e); }
        finally { uploading=false; }
    }
    private void pruneOldHistory(String base,String auth,long cutoff)throws Exception{
        String url=base+"/rooms/"+enc(room)+"/history/"+enc(uid)+".json?auth="+auth;
        String body=request(url,"GET",null); if(body==null||"null".equals(body))return;
        JSONObject entries=new JSONObject(body); java.util.Iterator<String> keys=entries.keys();
        while(keys.hasNext()){ String key=keys.next(); JSONObject p=entries.optJSONObject(key);
            if(p==null||p.optLong("at",0L)<cutoff) request(url.substring(0,url.indexOf(".json"))+"/"+enc(key)+".json?auth="+auth,"DELETE",null);
        }
    }
    private synchronized void refreshIdToken()throws Exception{
        String body="grant_type=refresh_token&refresh_token="+enc(refreshToken);
        HttpURLConnection c=(HttpURLConnection)new URL("https://securetoken.googleapis.com/v1/token?key="+enc(apiKey)).openConnection();
        c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        try(OutputStream o=c.getOutputStream()){o.write(body.getBytes(StandardCharsets.UTF_8));}
        JSONObject j=new JSONObject(readResponse(c));idToken=j.getString("id_token");if(j.has("refresh_token"))refreshToken=j.getString("refresh_token");
        lastTokenRefresh=System.currentTimeMillis();getPrefs().edit().putString("idToken",idToken).putString("refreshToken",refreshToken).apply();
    }
    private String request(String url,String method,String body)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setRequestMethod(method);c.setConnectTimeout(15000);c.setReadTimeout(15000);
        if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream o=c.getOutputStream()){o.write(body.getBytes(StandardCharsets.UTF_8));}}
        return readResponse(c);
    }
    private String readResponse(HttpURLConnection c)throws Exception{
        int code=c.getResponseCode();InputStream in=code>=200&&code<300?c.getInputStream():c.getErrorStream();StringBuilder b=new StringBuilder();
        if(in!=null)try(BufferedReader r=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))){String line;while((line=r.readLine())!=null)b.append(line);}
        c.disconnect();if(code<200||code>=300)throw new Exception("HTTP "+code+": "+b);return b.toString();
    }
    private String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
    private void stopTracking(){
        try{locationManager.removeUpdates(this);}catch(Exception ignored){}
        final String base=databaseURL,token=idToken,r=room,u=uid;
        if(base!=null&&token!=null&&r!=null&&u!=null)new Thread(()->{try{request(base.replaceAll("/+$","")+"/rooms/"+enc(r)+"/locations/"+enc(u)+".json?auth="+enc(token),"DELETE",null);}catch(Exception e){android.util.Log.w("TogetherLocation","Could not clear live location",e);}}).start();
        getPrefs().edit().clear().apply();stopForeground(true);stopSelf();
    }
    @Override public void onDestroy(){try{locationManager.removeUpdates(this);}catch(Exception ignored){}super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onProviderDisabled(String provider){}
    @Override public void onProviderEnabled(String provider){}
    @Override public void onStatusChanged(String provider,int status,Bundle extras){}
}
