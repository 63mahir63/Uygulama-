package com.kodla.app;

import android.app.Activity;
import android.webkit.WebView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.SetOptions;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Sayfadaki JavaScript'in Firestore'u okuyup yazması için küçük köprü. Güvenliği Firestore kuralları sağlar. */
class Fs {
    static void done(final Activity act, final WebView web, String id, JSONObject o) {
        final String js = "window.onFs&&window.onFs(" + JSONObject.quote(id) + "," + o + ")";
        act.runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    static void err(Activity act, WebView web, String id, Object e) {
        try {
            done(act, web, id, new JSONObject().put("error", String.valueOf(e)));
        } catch (Exception x) { }
    }

    static void run(final Activity act, final WebView web, final String id, final String op, final String path, final String json) {
        act.runOnUiThread(() -> {
            try {
                if (FirebaseAuth.getInstance().getCurrentUser() == null) {
                    err(act, web, id, "Giriş yapılmamış");
                    return;
                }
                FirebaseFirestore db = FirebaseFirestore.getInstance();
                JSONObject a = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
                if (op.equals("get")) {
                    db.document(path).get().addOnCompleteListener(t -> {
                        try {
                            if (!t.isSuccessful()) { err(act, web, id, t.getException()); return; }
                            DocumentSnapshot d = t.getResult();
                            JSONObject o = new JSONObject().put("exists", d.exists());
                            if (d.exists()) o.put("data", new JSONObject(d.getData()));
                            done(act, web, id, o);
                        } catch (Exception e) { err(act, web, id, e); }
                    });
                } else if (op.equals("set")) {
                    JSONObject d = a.getJSONObject("data");
                    Map<String, Object> m = new HashMap<>();
                    Iterator<String> it = d.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        m.put(k, d.get(k));
                    }
                    db.document(path).set(m, SetOptions.merge()).addOnCompleteListener(t -> {
                        if (!t.isSuccessful()) { err(act, web, id, t.getException()); return; }
                        try { done(act, web, id, new JSONObject().put("ok", true)); } catch (Exception e) { }
                    });
                } else if (op.equals("list")) {
                    db.collection(path).orderBy(a.optString("order", "t"), Query.Direction.DESCENDING)
                        .limit(a.optInt("limit", 100)).get().addOnCompleteListener(t -> {
                        try {
                            if (!t.isSuccessful()) { err(act, web, id, t.getException()); return; }
                            JSONArray arr = new JSONArray();
                            for (QueryDocumentSnapshot q : t.getResult()) {
                                arr.put(new JSONObject().put("id", q.getId()).put("data", new JSONObject(q.getData())));
                            }
                            done(act, web, id, new JSONObject().put("list", arr));
                        } catch (Exception e) { err(act, web, id, e); }
                    });
                } else {
                    err(act, web, id, "Bilinmeyen işlem");
                }
            } catch (Exception e) { err(act, web, id, e); }
        });
    }
}
