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
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.firebase.ai.FirebaseAI;
import com.google.firebase.ai.GenerativeModel;
import com.google.firebase.ai.java.GenerativeModelFutures;
import com.google.firebase.ai.type.Content;
import com.google.firebase.ai.type.GenerateContentResponse;
import com.google.firebase.ai.type.GenerativeBackend;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> chooser;
    private String pendingText;
    private GoogleSignInClient gsc;
    private GenerativeModelFutures aiModel;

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

    private void aiSend(String id, String text, String err) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            if (text != null) o.put("text", text);
            if (err != null) o.put("error", err);
        } catch (Exception e) { }
        final String js = "window.onAI&&window.onAI(" + o + ")";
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
            if (url == null || !url.startsWith("https://github.com/")) return;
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
            runOnUiThread(() -> {
                try {
                    FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
                    if (u == null) return;
                    final long tv = Long.parseLong(ts);
                    Map<String, Object> m = new HashMap<>();
                    m.put("data", data);
                    m.put("t", tv);
                    FirebaseFirestore.getInstance().collection("users").document(u.getUid()).set(m).addOnCompleteListener(t -> {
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
        public void askAI(final String prompt, final String id) {
            runOnUiThread(() -> {
                try {
                    if (FirebaseAuth.getInstance().getCurrentUser() == null) {
                        aiSend(id, null, "Önce Google ile giriş yapmalısın.");
                        return;
                    }
                    if (aiModel == null) {
                        GenerativeModel gm = FirebaseAI.getInstance(GenerativeBackend.googleAI())
                            .generativeModel("gemini-3.5-flash");
                        aiModel = GenerativeModelFutures.from(gm);
                    }
                    Content content = new Content.Builder().addText(prompt).build();
                    ListenableFuture<GenerateContentResponse> f = aiModel.generateContent(content);
                    Futures.addCallback(f, new FutureCallback<GenerateContentResponse>() {
                        @Override public void onSuccess(GenerateContentResponse r) {
                            String t = r.getText();
                            aiSend(id, t == null ? "" : t, null);
                        }
                        @Override public void onFailure(Throwable t) {
                            aiSend(id, null, String.valueOf(t));
                        }
                    }, r -> r.run());
                } catch (Throwable e) {
                    aiSend(id, null, String.valueOf(e));
                }
            });
        }
        @JavascriptInterface
        public String currentUser() {
            FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            return u == null ? "" : userJson(u);
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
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
        web.loadUrl("file:///android_asset/index.html");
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

    @Override public void onBackPressed() {
        web.evaluateJavascript("(function(){try{return window.kodlaBack?window.kodlaBack():false}catch(e){return false}})()", new ValueCallback<String>() {
            public void onReceiveValue(String v) { if (!"true".equals(v)) finish(); }
        });
    }
            }
