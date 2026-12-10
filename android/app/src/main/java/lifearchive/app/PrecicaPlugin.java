package lifearchive.app;

import android.Manifest;
import androidx.activity.result.ActivityResult;
import androidx.core.content.IntentCompat;
import androidx.core.content.PackageManagerCompat;
import androidx.core.content.UnusedAppRestrictionsConstants;
import com.getcapacitor.PermissionState;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.common.util.concurrent.ListenableFuture;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.provider.Settings;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.Base64;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/* v196 Prečice (zvanično: androidx ShortcutManagerCompat).
   1) napravi: prava prečica na početnom ekranu (requestPinShortcut) — naziv i sličica stavke; dodir otvara Arhivu
      sa dodatkom EXTRA = id stavke. Arhiva je otvara tek posle otključavanja (logika je u Arhivi, blok PREČICA).
   2) poslednji: dinamičke prečice (dugi pritisak na ikonicu Arhive) — poslednje otvorene stavke; prazan spisak ih briše.
   3) cekaj: id i vrsta prečice kojom je Arhiva otvorena (jednom; posle se briše). Dok Arhiva radi, nova prečica javlja „stavka“.
      Prečica sa početnog ekrana (vrsta „precica“) otvara stavku i kad je Arhiva zaključana (samo ta stavka; logika u Arhivi). */
/* v413 (D1 N7, N8): dozvola za kameru (pre „Slikaj“) i mirovanje neaktivne aplikacije (hibernacija, zvanično:
   developer.android.com „App hibernation“ — PackageManagerCompat.getUnusedAppRestrictionsStatus,
   IntentCompat.createManageUnusedAppRestrictionsIntent, obavezno startActivityForResult). */
@CapacitorPlugin(name = "Precica", permissions = {
    @Permission(alias = "kamera", strings = { Manifest.permission.CAMERA })
})
public class PrecicaPlugin extends Plugin {
    static final String EXTRA = "arhiva_stavka", VRSTA = "arhiva_vrsta";   // vrsta: "precica" (početni ekran) | "poslednji" (ikonica)
    private String naCekanju, vrstaCekanja;

    @Override
    public void load() {
        uzmi(getActivity().getIntent());
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        if (uzmi(intent)) notifyListeners("stavka", new JSObject());
    }

    private boolean uzmi(Intent i) {
        if (i == null) return false;
        String id = i.getStringExtra(EXTRA);
        if (id == null || id.isEmpty()) return false;
        String v = i.getStringExtra(VRSTA);
        i.removeExtra(EXTRA);   // da se ista stavka ne otvori ponovo (npr. kad se aktivnost ponovo napravi)
        i.removeExtra(VRSTA);
        naCekanju = id;
        vrstaCekanja = v == null ? "precica" : v;
        return true;
    }

    @PluginMethod
    public void cekaj(PluginCall call) {
        JSObject r = new JSObject();
        if (naCekanju != null) { r.put("id", naCekanju); r.put("vrsta", vrstaCekanja); }
        naCekanju = null;
        vrstaCekanja = null;
        call.resolve(r);
    }

    @PluginMethod
    public void podrzano(PluginCall call) {
        JSObject r = new JSObject();
        r.put("podrzano", ShortcutManagerCompat.isRequestPinShortcutSupported(getContext()));
        r.put("proizvodjac", Build.MANUFACTURER);
        call.resolve(r);
    }

    /* v197: da li je prečica zaista na početnom ekranu (zvanično: ShortcutManager.getPinnedShortcuts, Android 8+).
       Xiaomi bez dozvole tiho odbije prečicu, a requestPinShortcut ipak vrati true — zato Arhiva proverava. */
    @PluginMethod
    public void prikvacena(PluginCall call) {
        JSObject r = new JSObject();
        String id = call.getString("id", "");
        if (Build.VERSION.SDK_INT < 26) { r.put("proveriva", false); call.resolve(r); return; }
        boolean ima = false;
        try {
            ShortcutManager sm = getContext().getSystemService(ShortcutManager.class);
            String kl = (call.getBoolean("album", false) ? "a:" : "s:") + id;   // v411
            if (sm != null) for (ShortcutInfo s : sm.getPinnedShortcuts()) if (kl.equals(s.getId())) { ima = true; break; }
        } catch (Exception e) { r.put("proveriva", false); call.resolve(r); return; }
        r.put("proveriva", true);
        r.put("ima", ima);
        call.resolve(r);
    }

    /* v197: stranica Arhive u podešavanjima telefona (zvanično: Settings.ACTION_APPLICATION_DETAILS_SETTINGS) */
    @PluginMethod
    public void dozvole(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getContext().getPackageName(), null));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getActivity().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("DOZVOLE: " + e.getMessage());
        }
    }

    @PluginMethod
    public void napravi(PluginCall call) {
        Context c = getContext();
        String id = call.getString("id");
        if (id == null || id.isEmpty()) { call.reject("NEMA_ID"); return; }
        boolean alb = call.getBoolean("album", false);   // v411: prečica za ceo album (ključ „a:“, vrsta „album“)
        JSObject r = new JSObject();
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(c)) { r.put("podrzano", false); call.resolve(r); return; }
        try {
            boolean ok = ShortcutManagerCompat.requestPinShortcut(c,
                gradi(c, (alb ? "a:" : "s:") + id, id, alb ? "album" : "precica", call.getString("naziv", ""), call.getString("slika"), 0, call.getString("f", "")), null);
            r.put("podrzano", true);
            r.put("ok", ok);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("PRECICA: " + e.getMessage());
        }
    }

    @PluginMethod
    public void poslednji(PluginCall call) {
        Context c = getContext();
        try {
            JSArray lista = call.getArray("lista", new JSArray());
            int max = Math.min(4, ShortcutManagerCompat.getMaxShortcutCountPerActivity(c));
            List<ShortcutInfoCompat> sve = new ArrayList<>();
            for (int k = 0; k < lista.length() && sve.size() < max; k++) {
                JSONObject o = lista.getJSONObject(k);
                String id = o.optString("id", "");
                if (id.isEmpty()) continue;
                sve.add(gradi(c, "p:" + id, id, "poslednji", o.optString("naziv", ""), o.optString("slika", null), k, null));
            }
            if (sve.isEmpty()) ShortcutManagerCompat.removeAllDynamicShortcuts(c);
            else ShortcutManagerCompat.setDynamicShortcuts(c, sve);
            call.resolve();
        } catch (Exception e) {
            call.reject("POSLEDNJI: " + e.getMessage());
        }
    }

    /* v410 (D1 N5): prečice na početnom ekranu prate Arhivu (zvanično: developer.android.com „Manage shortcuts“ —
       updateShortcuts za prikvačene, disableShortcuts sa porukom, enableShortcuts). prikvacene() = šta je sada na ekranu
       (id, naziv, f = fajl prve strane iz kog je sličica, ukljucena); uskladi() = novi naziv/sličica, gašenje obrisanih. */
    @PluginMethod
    public void prikvacene(PluginCall call) {
        JSObject r = new JSObject();
        JSArray a = new JSArray();
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                ShortcutManager sm = getContext().getSystemService(ShortcutManager.class);
                if (sm != null) for (ShortcutInfo s : sm.getPinnedShortcuts()) {
                    boolean alb = s.getId().startsWith("a:");   // v411: i prečice albuma
                    if (!alb && !s.getId().startsWith("s:")) continue;
                    JSObject o = new JSObject();
                    o.put("id", s.getId().substring(2));
                    o.put("album", alb);
                    o.put("naziv", s.getShortLabel() != null ? s.getShortLabel().toString() : "");
                    PersistableBundle x = s.getExtras();
                    o.put("f", x != null ? x.getString("f", "") : "");
                    o.put("ukljucena", s.isEnabled());
                    a.put(o);
                }
            }
            r.put("lista", a);
            call.resolve(r);
        } catch (Exception e) {
            call.reject("PRIKVACENE: " + e.getMessage());
        }
    }

    @PluginMethod
    public void uskladi(PluginCall call) {
        Context c = getContext();
        if (Build.VERSION.SDK_INT < 26) { call.resolve(); return; }
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) { call.resolve(); return; }
            JSArray osv = call.getArray("osvezi", new JSArray());
            List<String> ids = new ArrayList<>();
            List<ShortcutInfo> nove = new ArrayList<>();
            for (int k = 0; k < osv.length(); k++) {
                JSONObject o = osv.getJSONObject(k);
                String id = o.optString("id", "");
                if (id.isEmpty()) continue;
                boolean alb = o.optBoolean("album", false);   // v411
                ids.add((alb ? "a:" : "s:") + id);
                nove.add(gradi(c, (alb ? "a:" : "s:") + id, id, alb ? "album" : "precica", o.optString("naziv", ""), o.optString("slika", null), 0, o.optString("f", "")).toShortcutInfo());
            }
            if (!ids.isEmpty()) { sm.enableShortcuts(ids); sm.updateShortcuts(nove); }   // vraćen iz korpe / kopije: prvo uključi, pa osveži
            JSArray ug = call.getArray("ugasi", new JSArray());
            List<String> gasi = new ArrayList<>();
            for (int k = 0; k < ug.length(); k++) { String id = ug.getString(k); if (id != null && !id.isEmpty()) gasi.add("s:" + id); }
            if (!gasi.isEmpty()) sm.disableShortcuts(gasi, call.getString("poruka", ""));
            JSArray ugA = call.getArray("ugasiAlbume", new JSArray());   // v411: obrisan album — svoja poruka
            List<String> gasiA = new ArrayList<>();
            for (int k = 0; k < ugA.length(); k++) { String id = ugA.getString(k); if (id != null && !id.isEmpty()) gasiA.add("a:" + id); }
            if (!gasiA.isEmpty()) sm.disableShortcuts(gasiA, call.getString("porukaAlbum", ""));
            call.resolve();
        } catch (Exception e) {
            call.reject("USKLADI: " + e.getMessage());
        }
    }

    @PluginMethod
    public void dozvolaKamere(PluginCall call) {
        if (getPermissionState("kamera") == PermissionState.GRANTED) { JSObject o = new JSObject(); o.put("stanje", "granted"); call.resolve(o); return; }
        requestPermissionForAlias("kamera", call, "posleKamere");
    }

    @PermissionCallback
    private void posleKamere(PluginCall call) {
        JSObject o = new JSObject(); o.put("stanje", getPermissionState("kamera").toString()); call.resolve(o);
    }

    /* stanje: "iskljuceno" (korisnik isključio pauziranje), "ukljuceno" (Android će posle nekoliko meseci bez otvaranja
       ukinuti dozvole i obaveštenja), "nema" (uređaj to nema ili greška) */
    @PluginMethod
    public void mirovanje(PluginCall call) {
        try {
            final ListenableFuture<Integer> f = PackageManagerCompat.getUnusedAppRestrictionsStatus(getContext());
            f.addListener(() -> {
                JSObject o = new JSObject();
                try { o.put("stanje", mirovanjeIme(f.get())); } catch (Exception e) { o.put("stanje", "nema"); }
                call.resolve(o);
            }, androidx.core.content.ContextCompat.getMainExecutor(getContext()));
        } catch (Exception e) {
            JSObject o = new JSObject(); o.put("stanje", "nema"); call.resolve(o);
        }
    }

    private static String mirovanjeIme(int s) {
        if (s == UnusedAppRestrictionsConstants.DISABLED) return "iskljuceno";
        if (s == UnusedAppRestrictionsConstants.API_30_BACKPORT || s == UnusedAppRestrictionsConstants.API_30 || s == UnusedAppRestrictionsConstants.API_31) return "ukljuceno";
        return "nema";
    }

    @PluginMethod
    public void mirovanjeIskljuci(PluginCall call) {
        try {
            Intent i = IntentCompat.createManageUnusedAppRestrictionsIntent(getContext(), getContext().getPackageName());
            startActivityForResult(call, i, "posleMirovanja");
        } catch (Exception e) {
            call.reject("MIROVANJE: " + e.getMessage());
        }
    }

    @ActivityCallback
    private void posleMirovanja(PluginCall call, ActivityResult r) {
        if (call == null) return;
        mirovanje(call);
    }

    private static ShortcutInfoCompat gradi(Context c, String kljuc, String id, String vrsta, String naziv, String slika, int rang, String f) {
        Intent i = new Intent(c, MainActivity.class).setAction(Intent.ACTION_VIEW).putExtra(EXTRA, id).putExtra(VRSTA, vrsta);
        IconCompat ik = null;
        if (slika != null && !slika.isEmpty()) {
            try {
                byte[] b = Base64.decode(slika, Base64.DEFAULT);
                Bitmap bm = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bm != null) ik = IconCompat.createWithBitmap(bm);
            } catch (Exception e) { /* bez sličice → ikonica Arhive */ }
        }
        if (ik == null) ik = IconCompat.createWithResource(c, R.mipmap.ic_launcher);
        String n = (naziv == null || naziv.trim().isEmpty()) ? "Life Archive" : naziv.trim();
        ShortcutInfoCompat.Builder bl = new ShortcutInfoCompat.Builder(c, kljuc)
            .setShortLabel(n.length() > 25 ? n.substring(0, 25) : n)
            .setLongLabel(n.length() > 60 ? n.substring(0, 60) : n)
            .setIcon(ik)
            .setIntent(i)
            .setRank(rang);
        if (f != null) { PersistableBundle x = new PersistableBundle(); x.putString("f", f); bl.setExtras(x); }
        return bl.build();
    }
}
