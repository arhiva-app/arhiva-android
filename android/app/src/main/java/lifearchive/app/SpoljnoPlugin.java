package lifearchive.app;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.browser.customtabs.CustomTabsIntent;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/* v415 (Zoran 10.12.): vođeno uključivanje AI-ja svojim ključem.
   otvori({url}) — stranica (Google AI Studio) u pregledaču telefona (Intent.ACTION_VIEW, zvanični Android način).
   nalepi() — tekst iz privremene memorije, samo na dodir „Nalepi ključ“ (ClipboardManager; Android 10+ dozvoljava čitanje
   samo aplikaciji koja je u prvom planu — ovde jeste, jer korisnik upravo dodiruje dugme). */
@CapacitorPlugin(name = "Spoljno")
public class SpoljnoPlugin extends Plugin {
    @PluginMethod
    public void otvori(PluginCall call) {
        String url = call.getString("url", "");
        if (!url.startsWith("https://")) { call.reject("url"); return; }
        /* v416: Custom Tab (androidx.browser) — stranica se otvara „u“ Arhivi, sa prijavom iz Chrome-a; ✕ ili Nazad vraća
           pravo u Arhivu (v415 ACTION_VIEW je otvarao zaseban Chrome, Nazad je vodio na početni ekran telefona — Zoranova proba). */
        try {
            new CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(getActivity(), Uri.parse(url));
            call.resolve();
            return;
        } catch (Exception e) { /* nema pregledača sa Custom Tabs → obično otvaranje */ }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (ActivityNotFoundException e) {
            call.reject("nema pregledaca");
        }
    }

    @PluginMethod
    public void nalepi(PluginCall call) {
        JSObject r = new JSObject();
        String tekst = "";
        try {
            ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData c = cm.getPrimaryClip();
                if (c != null && c.getItemCount() > 0) {
                    CharSequence s = c.getItemAt(0).coerceToText(getContext());
                    if (s != null) tekst = s.toString();
                }
            }
        } catch (Exception e) { /* prazno = Arhiva otvori polje za ručni unos */ }
        r.put("tekst", tekst);
        call.resolve(r);
    }
}
