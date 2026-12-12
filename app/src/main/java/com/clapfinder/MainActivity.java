package com.clapfinder;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;
import android.graphics.Color;

public class MainActivity extends Activity {
    Button btn; TextView info;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences sp = getSharedPreferences("p", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(60, 60, 60, 60);
        root.setBackgroundColor(Color.parseColor("#14123a"));

        TextView t = new TextView(this);
        t.setText("Clap Finder"); t.setTextSize(28); t.setTextColor(Color.WHITE);
        info = new TextView(this);
        info.setTextColor(Color.parseColor("#a9a5d6")); info.setPadding(0, 20, 0, 40);
        info.setGravity(Gravity.CENTER);

        btn = new Button(this); btn.setTextSize(20);
        btn.setOnClickListener(v -> toggle());

        TextView sl = label("Clap sensitivity");
        SeekBar sens = new SeekBar(this); sens.setMax(9);
        sens.setProgress(sp.getInt("sens", 6) - 1);
        sens.setOnSeekBarChangeListener(new SimpleSeek(p -> sp.edit().putInt("sens", p + 1).apply()));

        TextView dl = label("Ring length: 10 to 120 seconds");
        SeekBar dur = new SeekBar(this); dur.setMax(11);
        dur.setProgress(sp.getInt("dur", 30) / 10 - 1);
        dur.setOnSeekBarChangeListener(new SimpleSeek(p -> sp.edit().putInt("dur", (p + 1) * 10).apply()));

        Button stop = new Button(this); stop.setText("Stop ringing");
        stop.setOnClickListener(v -> startService(new Intent(this, ClapService.class).setAction("STOP_ALARM")));

        root.addView(t); root.addView(info); root.addView(btn);
        root.addView(sl); root.addView(sens); root.addView(dl); root.addView(dur); root.addView(stop);
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}, 1);
        else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
    }

    TextView label(String s) {
        TextView v = new TextView(this); v.setText(s);
        v.setTextColor(Color.parseColor("#a9a5d6")); v.setPadding(0, 40, 0, 0); return v;
    }

    void toggle() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
            info.setText("Allow the microphone first, then tap again."); return;
        }
        Intent i = new Intent(this, ClapService.class);
        if (ClapService.running) startService(i.setAction("STOP"));
        else {
            startForegroundService(i);
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
                try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()))); } catch (Exception e) {}
            }
        }
        btn.postDelayed(this::refresh, 400);
    }

    void refresh() {
        boolean on = ClapService.running;
        btn.setText(on ? "Stop listening" : "Start listening");
        info.setText(on ? "Listening. You can turn the screen off.\nClap twice to ring."
                        : "Tap start, then clap twice to find your phone.");
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    interface IntCb { void run(int p); }
    static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        IntCb cb; SimpleSeek(IntCb c) { cb = c; }
        public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) cb.run(p); }
        public void onStartTrackingTouch(SeekBar s) {}
        public void onStopTrackingTouch(SeekBar s) {}
    }
}
