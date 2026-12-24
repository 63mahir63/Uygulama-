package com.kodla.app;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import com.chaquo.python.Python;
import java.io.OutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.ApiException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private String pendingText;
    private GoogleSignInClient gsc;
    private boolean silme;

    private void silSonuc(String err) {
        silme = false;
        JSONObject o = new JSONObject();
        try { if (err != null) o.put("error", err); } catch (Exception e) { }
        final String js = "window.onDeleted&&window.onDeleted(" + o + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private void hesabiSil(Intent data) {
        try {
            GoogleSignInAccount a = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class);
            final FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u == null) { silSonuc("Giriş yapılmamış"); return; }
            u.reauthenticate(GoogleAuthProvider.getCredential(a.getIdToken(), null)).addOnCompleteListener(r -> {
                if (!r.isSuccessful()) { silSonuc("Doğrulanamadı. Aynı Google hesabını seçmelisin."); return; }
                silme = true;
                FirebaseFirestore db = FirebaseFirestore.getInstance();
                db.document("requests/" + u.getUid()).delete()
                    .continueWithTask(t -> {
                        if (!t.isSuccessful()) throw t.getException();
                        return db.document("users/" + u.getUid()).delete();
                    })
                    .continueWithTask(t -> {
                        if (!t.isSuccessful()) throw t.getException();
                        return u.delete();
                    })
                    .addOnCompleteListener(t -> {
                        if (!t.isSuccessful()) { silSonuc(String.valueOf(t.getException())); return; }
                        FirebaseAuth.getInstance().signOut();
                        gsc.signOut();
                        silSonuc(null);
                    });
            });
        } catch (ApiException e) {
            silSonuc(e.getStatusCode() == 12501 ? "İptal edildi." : "Hata kodu: " + e.getStatusCode());
        } catch (Exception e) {
            silSonuc(String.valueOf(e));
        }
    }

    private String userJson(FirebaseUser u) {
        try {
            return new JSONObject().put("name", u.getDisplayName()).put("email", u.getEmail())
                .put("uid", u.getUid()).put("photo", String.valueOf(u.getPhotoUrl())).toString();
        } catch (Exception e) { return ""; }
    }

    private void sendUser(FirebaseUser u, String err) {
        JSONObject o = new JSONObject();
        try {
            if (u != null) o.put("user", new JSONObject(userJson(u)));
            if (err != null) o.put("error", err);
        } catch (Exception e) { }
        final String js = "window.onGoogleLogin&&window.onGoogleLogin(" + o + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private void cloud(JSONObject o) {
        final String js = "window.onCloud&&window.onCloud(" + o + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    public class Bridge {
        @JavascriptInterface
        public String run(String src, String inp) {
            try {
                return Python.getInstance().getModule("runner").callAttr("run", src, inp).toString();
            } catch (Throwable e) {
                return new JSONArray().put("").put(false).put(String.valueOf(e)).toString();
            }
        }
        @JavascriptInterface
        public String version() {
            try { return String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).versionCode); }
            catch (Exception e) { return "0"; }
        }
        @JavascriptInterface
        public void openUrl(final String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(new Runnable() { public void run() {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { }
            }});
        }
        @JavascriptInterface
        public void copy(final String text) {
            runOnUiThread(new Runnable() { public void run() {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kodla", text));
            }});
        }
        @JavascriptInterface
        public void saveFile(final String name, final String text) {
            runOnUiThread(new Runnable() { public void run() {
                pendingText = text;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TITLE, name);
                try { startActivityForResult(i, 2); } catch (Exception e) { pendingText = null; }
            }});
        }
        @JavascriptInterface
        public void googleLogin() {
            runOnUiThread(() -> startActivityForResult(gsc.getSignInIntent(), 3));
        }
        @JavascriptInterface
        public void googleLogout() {
            runOnUiThread(() -> {
                FirebaseAuth.getInstance().signOut();
                gsc.signOut();
                sendUser(null, null);
            });
        }
        @JavascriptInterface
        public void deleteAccount() {
            runOnUiThread(() -> gsc.signOut().addOnCompleteListener(t -> startActivityForResult(gsc.getSignInIntent(), 4)));
        }
        @JavascriptInterface
        public void cloudPull() {
            runOnUiThread(() -> {
                FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                if (u == null) return;
                FirebaseFirestore.getInstance().collection("users").document(u.getUid()).get().addOnCompleteListener(t -> {
                    try {
                        JSONObject o = new JSONObject();
                        if (!t.isSuccessful()) {
                            o.put("error", String.valueOf(t.getException()));
                        } else {
                            DocumentSnapshot d = t.getResult();
                            o.put("pull", true);
                            if (d != null && d.exists() && d.getString("data") != null) {
                                Long tt = d.getLong("t");
                                o.put("exists", true).put("data", d.getString("data")).put("t", tt == null ? 0 : tt.longValue());
                            } else {
                                o.put("exists", false);
                            }
                        }
                        cloud(o);
                    } catch (Exception e) { }
                });
            });
        }
        @JavascriptInterface
        public void cloudPush(final String data, final String ts) {
            if (silme) return;
            runOnUiThread(() -> {
                try {
                    FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                    if (u == null) return;
                    final long tv = Long.parseLong(ts);
                    Map<String, Object> m = new HashMap<>();
                    m.put("data", data);
                    m.put("t", tv);
                    FirebaseFirestore.getInstance().collection("users").document(u.getUid()).set(m, com.google.firebase.firestore.SetOptions.merge()).addOnCompleteListener(t -> {
                        try {
                            JSONObject o = new JSONObject();
                            if (t.isSuccessful()) o.put("pushed", tv);
                            else o.put("error", String.valueOf(t.getException()));
                            cloud(o);
                        } catch (Exception e) { }
                    });
                } catch (Exception e) { }
            });
        }
        @JavascriptInterface
        public String currentUser() {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            return u == null ? "" : userJson(u);
        }
        @JavascriptInterface
        public void fs(final String id, final String op, final String path, final String json) {
            if (silme) return;
            Fs.run(MainActivity.this, web, id, op, path, json);
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF1A1A1A));
        web = new WebView(this);
        web.setBackgroundColor(0xFF1A1A1A);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
                web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsAlert(WebView v, String url, String msg, final JsResult r) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("Tamam", (d, w) -> r.confirm())
                    .setOnCancelListener(d -> r.confirm()).show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView v, String url, String msg, final JsResult r) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("Tamam", (d, w) -> r.confirm())
                    .setNegativeButton("İptal", (d, w) -> r.cancel())
                    .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
            @Override public boolean onJsPrompt(WebView v, String url, String msg, String def, final JsPromptResult r) {
                final EditText et = new EditText(MainActivity.this);
                et.setText(def == null ? "" : def);
                new AlertDialog.Builder(MainActivity.this).setMessage(msg).setView(et)
                    .setPositiveButton("Tamam", (d, w) -> r.confirm(et.getText().toString()))
                    .setNegativeButton("İptal", (d, w) -> r.cancel())
                    .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
            @Override public void onShowCustomView(android.view.View view, WebChromeClient.CustomViewCallback cb) {
                tamEkranAc(view, cb);
            }
            @Override public void onHideCustomView() {
                tamEkranKapat();
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try { startActivityForResult(Intent.createChooser(i, "Dosya seç"), 1); }
                catch (Exception e) { chooser = null; return false; }
                return true;
            }
        });
        GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.default_web_client_id)).requestEmail().build();
        gsc = GoogleSignIn.getClient(this, gso);
        setContentView(web);
        // YouTube oynatıcı "file://" sayfasında çalışmaz: videoyu https kökenli küçük bir ara sayfadan gösteriyoruz.
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, android.webkit.WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!"com.kodla.app".equals(u.getHost()) || u.getPath() == null || !u.getPath().startsWith("/yt/")) return null;
                String id = u.getLastPathSegment();
                if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return null;
                String html = "<!DOCTYPE html><meta name='viewport' content='width=device-width,initial-scale=1'>"
                    + "<meta name='referrer' content='strict-origin-when-cross-origin'>"
                    + "<body style='margin:0;background:#000'><iframe style='position:fixed;inset:0;width:100%;height:100%;border:0' "
                    + "allow='autoplay; encrypted-media; picture-in-picture; fullscreen' allowfullscreen referrerpolicy='strict-origin-when-cross-origin' "
                    + "src='https://www.youtube.com/embed/" + id + "?playsinline=1&rel=0'></iframe>";
                return new android.webkit.WebResourceResponse("text/html", "UTF-8",
                    new java.io.ByteArrayInputStream(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                if (!r.isForMainFrame()) return false;
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                if ("https".equals(u.getScheme())) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                }
                return true;
            }
        });
        web.loadUrl("file:///android_asset/index.html");
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
        }
        UpdateJob.schedule(this);
        BasvuruJob.schedule(this);
        BasvuruJob.dinle(getApplicationContext());
        new Thread(() -> UpdateJob.check(getApplicationContext())).start();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.KDP&&KDP.refresh()", null);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && chooser != null) {
            Uri[] out = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    ClipData cd = data.getClipData();
                    out = new Uri[cd.getItemCount()];
                    for (int k = 0; k < out.length; k++) out[k] = cd.getItemAt(k).getUri();
                } else if (data.getData() != null) {
                    out = new Uri[]{ data.getData() };
                }
            }
            chooser.onReceiveValue(out);
            chooser = null;
        } else if (req == 2) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingText != null) {
                try {
                    OutputStream os = getContentResolver().openOutputStream(data.getData());
                    os.write(pendingText.getBytes("UTF-8"));
                    os.close();
                } catch (Exception e) { }
            }
            pendingText = null;
        } else if (req == 4) {
            hesabiSil(data);
        } else if (req == 3) {
            try {
                GoogleSignInAccount a = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class);
                AuthCredential c = GoogleAuthProvider.getCredential(a.getIdToken(), null);
                FirebaseAuth.getInstance().signInWithCredential(c).addOnCompleteListener(this, t -> {
                    if (t.isSuccessful()) sendUser(FirebaseAuth.getInstance().getCurrentUser(), null);
                    else sendUser(null, String.valueOf(t.getException()));
                });
            } catch (ApiException e) {
                sendUser(null, "Hata kodu: " + e.getStatusCode());
            } catch (Exception e) {
                sendUser(null, String.valueOf(e));
            }
        }
    }

    private android.widget.FrameLayout tamKutu;
    private WebChromeClient.CustomViewCallback tamCb;
    private float olcek = 1f;

    private void olcekle(android.view.View v, float s, float tx, float ty) {
        olcek = Math.max(1f, Math.min(3f, s));
        float mx = (olcek - 1f) * v.getWidth() / 2f, my = (olcek - 1f) * v.getHeight() / 2f;
        v.setScaleX(olcek);
        v.setScaleY(olcek);
        v.setTranslationX(Math.max(-mx, Math.min(mx, tx)));
        v.setTranslationY(Math.max(-my, Math.min(my, ty)));
    }

    /** Yatay tam ekran: iki parmakla ya da büyüteç düğmesiyle yakınlaştırılır. */
    private void tamEkranAc(final android.view.View video, WebChromeClient.CustomViewCallback cb) {
        if (tamKutu != null) { cb.onCustomViewHidden(); return; }
        tamCb = cb;
        olcek = 1f;
        final android.widget.Button buyutec = new android.widget.Button(this);
        tamKutu = new android.widget.FrameLayout(this) {
            private final android.view.ScaleGestureDetector sd = new android.view.ScaleGestureDetector(MainActivity.this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                        olcekle(video, olcek * d.getScaleFactor(), video.getTranslationX(), video.getTranslationY());
                        buyutec.setText("🔍 " + Math.round(olcek * 10) / 10f + "x");
                        return true;
                    }
                });
            private boolean iki;
            private float ox, oy;
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
                sd.onTouchEvent(e);
                int a = e.getActionMasked();
                if (e.getPointerCount() > 1) {
                    float x = (e.getX(0) + e.getX(1)) / 2f, y = (e.getY(0) + e.getY(1)) / 2f;
                    if (!iki) {
                        iki = true;
                        android.view.MotionEvent iptal = android.view.MotionEvent.obtain(e);
                        iptal.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(iptal);
                        iptal.recycle();
                    } else if (a == android.view.MotionEvent.ACTION_MOVE) {
                        olcekle(video, olcek, video.getTranslationX() + x - ox, video.getTranslationY() + y - oy);
                    }
                    ox = x;
                    oy = y;
                    return true;
                }
                if (iki) {
                    if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) iki = false;
                    return true;
                }
                return super.dispatchTouchEvent(e);
            }
        };
        tamKutu.setBackgroundColor(0xFF000000);
        tamKutu.addView(video, new android.widget.FrameLayout.LayoutParams(-1, -1));
        buyutec.setText("🔍 1x");
        buyutec.setTextColor(0xFFFFFFFF);
        buyutec.setBackgroundColor(0x88000000);
        buyutec.setOnClickListener(x -> {
            olcekle(video, olcek >= 2f ? 1f : (olcek >= 1.5f ? 2f : 1.5f), 0, 0);
            buyutec.setText("🔍 " + olcek + "x");
        });
        android.widget.FrameLayout.LayoutParams p = new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.LEFT);
        p.leftMargin = 24;
        tamKutu.addView(buyutec, p);
        web.evaluateJavascript("window.kdFull=true", null);
        ((android.view.ViewGroup) getWindow().getDecorView()).addView(tamKutu, new android.widget.FrameLayout.LayoutParams(-1, -1));
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void tamEkranKapat() {
        if (tamKutu == null) return;
        ((android.view.ViewGroup) getWindow().getDecorView()).removeView(tamKutu);
        tamKutu.removeAllViews();
        tamKutu = null;
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_VISIBLE);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        web.evaluateJavascript("window.kdFullEnd&&window.kdFullEnd()", null);
        if (tamCb != null) {
            WebChromeClient.CustomViewCallback c = tamCb;
            tamCb = null;
            c.onCustomViewHidden();
        }
    }

    @Override public void onBackPressed() {
        if (tamKutu != null) { tamEkranKapat(); return; }
        web.evaluateJavascript("(function(){try{return window.kodlaBack?window.kodlaBack():false}catch(e){return false}})()", new ValueCallback<String>() {
            public void onReceiveValue(String v) { if (!"true".equals(v)) finish(); }
        });
    }
}
