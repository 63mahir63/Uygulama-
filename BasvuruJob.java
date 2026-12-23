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
import android.os.Build;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import java.util.concurrent.TimeUnit;

/** Premium başvurusu bildirimleri: kullanıcıya sonuç, yöneticiye yeni başvuru. */
public class BasvuruJob extends JobService {
    private static ListenerRegistration kendi, yonetici;
    private static boolean basladi;

    @Override public boolean onStartJob(final JobParameters p) {
        new Thread(() -> { kontrol(getApplicationContext()); jobFinished(p, false); }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return false; }

    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == 8) return;
        js.schedule(new JobInfo.Builder(8, new ComponentName(c, BasvuruJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(15 * 60 * 1000L)
            .setPersisted(true).build());
    }

    /** Uygulama açıkken değişiklikleri anında dinler. */
    static void dinle(final Context c) {
        if (basladi) return;
        basladi = true;
        FirebaseAuth.getInstance().addAuthStateListener(auth -> {
            if (kendi != null) { kendi.remove(); kendi = null; }
            if (yonetici != null) { yonetici.remove(); yonetici = null; }
            final FirebaseUser u = auth.getCurrentUser();
            if (u == null) return;
            final String uid = u.getUid();
            FirebaseFirestore db = FirebaseFirestore.getInstance();
            kendi = db.document("requests/" + uid).addSnapshotListener((d, e) -> {
                if (d != null) sonuc(c, uid, d);
            });
            db.document("admins/" + uid).get().addOnSuccessListener(a -> {
                FirebaseUser simdi = FirebaseAuth.getInstance().getCurrentUser();
                if (!a.exists() || simdi == null || !uid.equals(simdi.getUid()) || yonetici != null) return;
                yonetici = FirebaseFirestore.getInstance().collection("requests").whereEqualTo("status", "pending")
                    .addSnapshotListener((q, e) -> {
                        if (q != null && !q.getMetadata().isFromCache()) yeniler(c, uid, q);
                    });
            });
        });
    }

    static void kontrol(Context c) {
        try {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u == null) return;
            String uid = u.getUid();
            FirebaseFirestore db = FirebaseFirestore.getInstance();
            sonuc(c, uid, Tasks.await(db.document("requests/" + uid).get(Source.SERVER), 30, TimeUnit.SECONDS));
            if (Tasks.await(db.document("admins/" + uid).get(Source.SERVER), 30, TimeUnit.SECONDS).exists()) {
                yeniler(c, uid, Tasks.await(db.collection("requests").whereEqualTo("status", "pending")
                    .get(Source.SERVER), 30, TimeUnit.SECONDS));
            }
        } catch (Exception e) { }
    }

    private static synchronized void sonuc(Context c, String uid, DocumentSnapshot d) {
        String durum = d.exists() ? String.valueOf(d.get("status")) : "none";
        boolean karar = durum.equals("approved") || durum.equals("rejected");
        if (karar && d.getMetadata().isFromCache()) return;
        SharedPreferences sp = c.getSharedPreferences("basvuru", Context.MODE_PRIVATE);
        String eski = sp.getString("durum_" + uid, "");
        if (karar && eski.equals("pending")) {
            boolean ok = durum.equals("approved");
            Object not = d.get("note");
            String metin = ok ? "Premium hesabına tanımlandı. Açmak için dokun."
                : (not != null && !not.toString().isEmpty() ? not.toString() : "Ayrıntılar için dokun.");
            if (!bildir(c, 8, ok ? "Başvurun onaylandı 🎉" : "Başvurun onaylanmadı", metin)) return;
        }
        sp.edit().putString("durum_" + uid, durum).apply();
    }

    private static synchronized void yeniler(Context c, String uid, QuerySnapshot q) {
        SharedPreferences sp = c.getSharedPreferences("basvuru", Context.MODE_PRIVATE);
        long son = sp.getLong("son_" + uid, 0), enYeni = son;
        int sayi = 0;
        String ad = "";
        for (DocumentSnapshot d : q.getDocuments()) {
            Long t = d.getLong("t");
            if (t == null || t <= son) continue;
            sayi++;
            if (t > enYeni) { enYeni = t; ad = String.valueOf(d.get("name")); }
        }
        if (sayi == 0) return;
        String metin = sayi == 1 ? ad + " başvurdu." : sayi + " yeni başvuru bekliyor.";
        if (bildir(c, 9, "Yeni Premium başvurusu", metin)) sp.edit().putLong("son_" + uid, enYeni).apply();
    }

    private static boolean bildir(Context c, int id, String baslik, String metin) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return false;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("basvuru", "Premium başvuruları", NotificationManager.IMPORTANCE_HIGH));
            b = new Notification.Builder(c, "basvuru");
        } else {
            b = new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH);
        }
        Intent i = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        int icon = c.getResources().getIdentifier("kacilis_logo", "drawable", c.getPackageName());
        b.setSmallIcon(icon != 0 ? icon : android.R.drawable.stat_notify_chat)
         .setContentTitle(baslik)
         .setContentText(metin)
         .setContentIntent(PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
         .setAutoCancel(true);
        nm.notify(id, b.build());
        return true;
    }
}
