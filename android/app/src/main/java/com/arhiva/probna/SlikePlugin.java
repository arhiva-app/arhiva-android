package com.arhiva.probna;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import com.getcapacitor.Logger;
import com.getcapacitor.Plugin;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/* B1-1 (Zoran 25.11. / 7.12.): fotografije kao galerija telefona.
   Zvanično (developer.android.com „Loading Large Bitmaps Efficiently“): BitmapFactory sa inSampleSize čita sliku odmah
   umanjenu (ne raspakuje ceo original), a BitmapRegionDecoder čita samo deo slike — za oštar uvećan prikaz.
   Bajtovi stižu kao čisti ArrayBuffer (isti put kao Bajtovi v266: addWebMessageListener + WEB_MESSAGE_ARRAY_BUFFER).
   Ništa se ne snima: original se drži samo u memoriji (najviše 2 poslednje fotografije), za čitanje delova pri uvećanju.
   Poruke iz Arhive (redom, jedan posao u isto vreme):
     tekst {k:"pocni", kljuc, n}  → zatim delovi ArrayBuffer (≤ 4 MB) → tekst {k:"umanji", id, kljuc, max}
     tekst {k:"deo", id, kljuc, x, y, w, h, sw, sh}   (pravougaonik u koordinatama okrenute slike; sw×sh = izlaz)
   Odgovor: ArrayBuffer = [4 bajta dužina zaglavlja][zaglavlje JSON {id,w,h,ow,oh,mime}][slika]; ili tekst {id,k:"greska"|"nema"}.
   Orijentacija iz EXIF-a se primenjuje ovde (BitmapFactory je ne primenjuje sam). */
@CapacitorPlugin(name = "Slike")
public class SlikePlugin extends Plugin {
    private final ExecutorService radnik = Executors.newSingleThreadExecutor();
    private byte[] prijem;
    private int prijemN;
    private String prijemKljuc;

    private static class Izvor {
        byte[] b; int rw, rh, orij; BitmapRegionDecoder dek;
    }
    private final LinkedHashMap<String, Izvor> izvori = new LinkedHashMap<String, Izvor>(4, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Izvor> e) {
            if (size() > 2) { if (e.getValue().dek != null) e.getValue().dek.recycle(); return true; }
            return false;
        }
    };

    @Override
    public void load() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_ARRAY_BUFFER)) return;
        Set<String> pravila = new HashSet<>();
        for (String r : getBridge().getAllowedOriginRules()) {
            Uri u = Uri.parse(r);
            if (u.getScheme() != null && u.getHost() != null && !u.getHost().isEmpty())
                pravila.add(u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : ""));
        }
        if (pravila.isEmpty()) return;
        try {
            WebViewCompat.addWebMessageListener(getBridge().getWebView(), "arhivaSlike", pravila,
                (view, poruka, izvor, glavniOkvir, odgovor) -> {
                    if (!glavniOkvir) return;
                    if (poruka.getType() == WebMessageCompat.TYPE_ARRAY_BUFFER) {
                        final byte[] b = poruka.getArrayBuffer();
                        radnik.execute(() -> deoPrijema(b));
                    } else {
                        final String s = poruka.getData();
                        radnik.execute(() -> naredba(s, odgovor));
                    }
                });
        } catch (Exception e) {
            Logger.error("Slike: slušalac nije dodat", e);
        }
    }

    private void deoPrijema(byte[] b) {
        if (prijem == null || prijemN + b.length > prijem.length) { prijem = null; return; }
        System.arraycopy(b, 0, prijem, prijemN, b.length);
        prijemN += b.length;
    }

    private void naredba(String s, JavaScriptReplyProxy odgovor) {
        String id = "";
        try {
            JSONObject o = new JSONObject(s);
            id = o.optString("id", "");
            String k = o.optString("k");
            if ("pocni".equals(k)) {
                prijem = null;
                prijem = new byte[o.getInt("n")];
                prijemN = 0;
                prijemKljuc = o.getString("kljuc");
                return;
            }
            if ("umanji".equals(k)) {
                String kljuc = o.getString("kljuc");
                if (prijem == null || prijemN != prijem.length || !kljuc.equals(prijemKljuc)) throw new Exception("prijem nepotpun");
                Izvor iz = noviIzvor(prijem);
                prijem = null;
                izvori.put(kljuc, iz);
                umanji(id, iz, o.getInt("max"), odgovor);
                return;
            }
            if ("deo".equals(k)) {
                Izvor iz = izvori.get(o.getString("kljuc"));
                if (iz == null) { tekst(odgovor, id, "nema", ""); return; }
                deo(id, iz, o, odgovor);
                return;
            }
            throw new Exception("nepoznata naredba");
        } catch (Throwable e) {   // i OutOfMemoryError: Arhiva tada prikaže sliku starim putem
            prijem = null;
            Logger.error("Slike", e);
            tekst(odgovor, id, "greska", String.valueOf(e.getMessage()));
        }
    }

    private Izvor noviIzvor(byte[] b) throws Exception {
        Izvor iz = new Izvor();
        iz.b = b;
        BitmapFactory.Options op = new BitmapFactory.Options();
        op.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, op);
        if (op.outWidth <= 0 || op.outHeight <= 0) throw new Exception("nije slika");
        iz.rw = op.outWidth; iz.rh = op.outHeight;
        iz.orij = ExifInterface.ORIENTATION_NORMAL;
        try {
            iz.orij = new ExifInterface(new ByteArrayInputStream(b)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) { /* bez EXIF-a (npr. PNG) — normalno */ }
        return iz;
    }

    /* raw → okrenuto (bez pomeraja); isto kao preglednik koji poštuje EXIF orijentaciju */
    private static Matrix orijMatrica(int o) {
        Matrix m = new Matrix();
        switch (o) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: m.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.setRotate(180); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: m.setRotate(90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: m.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: m.setRotate(-90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: m.setRotate(-90); break;
            default: break;
        }
        return m;
    }
    private static boolean uspravna(int o) {
        return o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_ROTATE_90
            || o == ExifInterface.ORIENTATION_TRANSVERSE || o == ExifInterface.ORIENTATION_ROTATE_270;
    }
    private static int uzorak(int duzina, int cilj) {   // najveći stepen dvojke tako da umanjeno i dalje ≥ cilj
        int s = 1;
        while (duzina / (s * 2) >= cilj) s *= 2;
        return s;
    }

    private void umanji(String id, Izvor iz, int max, JavaScriptReplyProxy odgovor) throws Exception {
        boolean usp = uspravna(iz.orij);
        int ow = usp ? iz.rh : iz.rw, oh = usp ? iz.rw : iz.rh;
        int duza = Math.max(iz.rw, iz.rh);
        int cilj = Math.min(max, duza);
        BitmapFactory.Options op = new BitmapFactory.Options();
        op.inSampleSize = uzorak(duza, cilj);
        Bitmap bm = BitmapFactory.decodeByteArray(iz.b, 0, iz.b.length, op);
        if (bm == null) throw new Exception("dekoder nije pročitao sliku");
        float k = (float) cilj / Math.max(bm.getWidth(), bm.getHeight());
        posalji(odgovor, id, preuredi(bm, iz.orij, Math.min(1f, k)), ow, oh);
    }

    private void deo(String id, Izvor iz, JSONObject o, JavaScriptReplyProxy odgovor) throws Exception {
        if (iz.dek == null) {
            @SuppressWarnings("deprecation")
            BitmapRegionDecoder d = BitmapRegionDecoder.newInstance(iz.b, 0, iz.b.length, false);
            iz.dek = d;
        }
        Matrix m = orijMatrica(iz.orij);
        RectF ceo = new RectF(0, 0, iz.rw, iz.rh);
        RectF g = new RectF(); m.mapRect(g, ceo);
        m.postTranslate(-g.left, -g.top);   // okrenuta slika počinje u (0,0)
        Matrix inv = new Matrix();
        if (!m.invert(inv)) throw new Exception("matrica");
        RectF trazeno = new RectF((float) o.getDouble("x"), (float) o.getDouble("y"),
            (float) (o.getDouble("x") + o.getDouble("w")), (float) (o.getDouble("y") + o.getDouble("h")));
        RectF r = new RectF(); inv.mapRect(r, trazeno);
        Rect rr = new Rect((int) Math.floor(r.left), (int) Math.floor(r.top), (int) Math.ceil(r.right), (int) Math.ceil(r.bottom));
        if (!rr.intersect(0, 0, iz.rw, iz.rh) || rr.width() < 1 || rr.height() < 1) throw new Exception("deo van slike");
        boolean usp = uspravna(iz.orij);
        int sw = Math.max(1, o.getInt("sw")), sh = Math.max(1, o.getInt("sh"));
        int izlazRawW = usp ? sh : sw;   // izlazna širina u smeru nesmeštene (raw) slike
        BitmapFactory.Options op = new BitmapFactory.Options();
        op.inSampleSize = uzorak(rr.width(), izlazRawW);
        Bitmap bm = iz.dek.decodeRegion(rr, op);
        if (bm == null) throw new Exception("deo nije pročitan");
        float k = (float) izlazRawW / bm.getWidth();
        posalji(odgovor, id, preuredi(bm, iz.orij, Math.min(1f, k)), usp ? iz.rh : iz.rw, usp ? iz.rw : iz.rh);
    }

    private static Bitmap preuredi(Bitmap bm, int orij, float k) {
        Matrix m = orijMatrica(orij);
        if (k < 0.999f) m.preScale(k, k);
        if (m.isIdentity()) return bm;
        Bitmap n = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        if (n != bm) bm.recycle();
        return n;
    }

    private void posalji(JavaScriptReplyProxy odgovor, String id, Bitmap bm, int ow, int oh) throws Exception {
        boolean alfa = bm.hasAlpha();
        ByteArrayOutputStream tok = new ByteArrayOutputStream(1 << 20);
        bm.compress(alfa ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, tok);
        JSONObject z = new JSONObject();
        z.put("id", id); z.put("w", bm.getWidth()); z.put("h", bm.getHeight()); z.put("ow", ow); z.put("oh", oh);
        z.put("mime", alfa ? "image/png" : "image/jpeg");
        bm.recycle();
        byte[] zb = z.toString().getBytes(StandardCharsets.UTF_8);
        byte[] slika = tok.toByteArray();
        byte[] sve = new byte[4 + zb.length + slika.length];
        sve[0] = (byte) (zb.length >>> 24); sve[1] = (byte) (zb.length >>> 16); sve[2] = (byte) (zb.length >>> 8); sve[3] = (byte) zb.length;
        System.arraycopy(zb, 0, sve, 4, zb.length);
        System.arraycopy(slika, 0, sve, 4 + zb.length, slika.length);
        odgovor.postMessage(sve);
    }

    private static void tekst(JavaScriptReplyProxy odgovor, String id, String k, String poruka) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("k", k); o.put("poruka", poruka);
            odgovor.postMessage(o.toString());
        } catch (Exception e) { /* ništa */ }
    }
}
