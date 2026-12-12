package com.clapfinder;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.hardware.camera2.*;
import android.media.*;
import android.net.Uri;
import android.os.*;

public class ClapService extends Service {
    static volatile boolean running = false;
    volatile boolean active = false, ringing = false;
    Thread worker, flasher;
    MediaPlayer mp;
    Handler main = new Handler(Looper.getMainLooper());
    Runnable autoStop = this::stopAlarm;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String a = intent == null ? null : intent.getAction();
        if ("STOP".equals(a)) { stopSelf(); return START_NOT_STICKY; }
        if ("STOP_ALARM".equals(a)) { stopAlarm(); return START_STICKY; }
        if (active) return START_STICKY;

        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("clap", "Clap Finder", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ClapService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "clap")
                .setContentTitle("Clap Finder is listening")
                .setContentText("Clap twice to ring your phone")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, n);

        active = true; running = true;
        worker = new Thread(this::listen);
        worker.start();
        return START_STICKY;
    }

    void listen() {
        int rate = 16000;
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord ar;
        try {
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4096));
            ar.startRecording();
        } catch (Exception e) { stopSelf(); return; }

        short[] buf = new short[512];
        long lastClap = 0; float lastPeak = 0;
        SharedPreferences sp = getSharedPreferences("p", MODE_PRIVATE);
        while (active) {
            int n = ar.read(buf, 0, buf.length);
            if (n <= 0) continue;
            int pk = 0;
            for (int i = 0; i < n; i++) { int v = Math.abs(buf[i]); if (v > pk) pk = v; }
            float peak = pk / 32768f;
            float threshold = 0.75f - sp.getInt("sens", 6) * 0.06f;
            long now = System.currentTimeMillis();
            if (!ringing && peak > threshold && peak > lastPeak * 2 && now - lastClap > 120) {
                long gap = now - lastClap;
                if (lastClap != 0 && gap > 150 && gap < 900) { lastClap = 0; startAlarm(sp.getInt("dur", 30)); }
                else lastClap = now;
            }
            if (lastClap != 0 && now - lastClap > 900) lastClap = 0;
            lastPeak = peak;
        }
        try { ar.stop(); ar.release(); } catch (Exception e) {}
    }

    void startAlarm(int seconds) {
        if (ringing) return;
        ringing = true;
        try {
            AudioManager am = getSystemService(AudioManager.class);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            mp.setDataSource(this, uri); mp.setLooping(true); mp.prepare(); mp.start();
        } catch (Exception e) {}
        Vibrator vib = getSystemService(Vibrator.class);
        if (vib != null) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 500, 300}, 0));

        flasher = new Thread(() -> {
            try {
                CameraManager cm = getSystemService(CameraManager.class);
                String id = null;
                for (String c : cm.getCameraIdList()) {
                    Boolean f = cm.getCameraCharacteristics(c).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (f != null && f) { id = c; break; }
                }
                boolean on = false;
                while (ringing && id != null) {
                    on = !on; cm.setTorchMode(id, on); Thread.sleep(200);
                }
                if (id != null) cm.setTorchMode(id, false);
            } catch (Exception e) {}
        });
        flasher.start();
        main.postDelayed(autoStop, seconds * 1000L);
    }

    void stopAlarm() {
        ringing = false;
        main.removeCallbacks(autoStop);
        try { if (mp != null) { mp.stop(); mp.release(); mp = null; } } catch (Exception e) {}
        Vibrator vib = getSystemService(Vibrator.class);
        if (vib != null) vib.cancel();
    }

    @Override public void onDestroy() {
        active = false; running = false; stopAlarm();
        super.onDestroy();
    }
}
