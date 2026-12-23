package com.kodla.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;

/** Uygulama kapalıyken de yeni sürümü denetler ve telefon bildirimi gösterir. */
public class UpdateJob extends JobService {
    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(() -> { check(getApplicationContext()); jobFinished(p, false); }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == 7) return;
        js.schedule(new JobInfo.Builder(7, new ComponentName(c, UpdateJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(6 * 60 * 60 * 1000L)
            .setPersisted(true).build());
    }

    static void check(Context c) {
        try {
            int rid = c.getResources().getIdentifier("repo", "string", c.getPackageName());
            if (rid == 0) return;
            String repo = c.getString(rid);
            HttpURLConnection h = (HttpURLConnection) new URL("https://api.github.com/repos/" + repo + "/releases?per_page=1").openConnection();
            h.setConnectTimeout(10000);
            h.setReadTimeout(10000);
            StringBuilder s = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) s.append(line);
            }
            String tag = new JSONArray(s.toString()).getJSONObject(0).getString("tag_name");
            int latest = Integer.parseInt(tag.replaceAll("\\D", ""));
            int mine = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
            SharedPreferences sp = c.getSharedPreferences("guncelleme", Context.MODE_PRIVATE);
            if (latest <= mine || latest <= sp.getInt("bildirilen", 0)) return;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return;
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel("guncelleme", "Güncellemeler", NotificationManager.IMPORTANCE_HIGH));
                b = new Notification.Builder(c, "guncelleme");
            } else {
                b = new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH);
            }
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + repo + "/releases/download/" + tag + "/app-release.apk"));
            int icon = c.getResources().getIdentifier("kacilis_logo", "drawable", c.getPackageName());
            b.setSmallIcon(icon != 0 ? icon : android.R.drawable.stat_sys_download_done)
             .setContentTitle("Yeni sürüm var")
             .setContentText("İndirmek için dokun. İlerlemen silinmez.")
             .setContentIntent(PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
             .setAutoCancel(true);
            nm.notify(7, b.build());
            sp.edit().putInt("bildirilen", latest).apply();
        } catch (Exception e) { }
    }
}
