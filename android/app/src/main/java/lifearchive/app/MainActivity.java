package lifearchive.app;

import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.ValueCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.PluginHandle;
import java.util.List;

public class MainActivity extends BridgeActivity {
    // Birač fotografija (zvanično: androidx.activity PickVisualMedia); prijava pre pokretanja aktivnosti
    private ValueCallback<Uri[]> slikePovratak;
    private final ActivityResultLauncher<PickVisualMediaRequest> biracVise =
        registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(), (List<Uri> uris) ->
            vratiSlike(uris == null || uris.isEmpty() ? null : uris.toArray(new Uri[0])));
    private final ActivityResultLauncher<PickVisualMediaRequest> biracJedan =
        registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), (Uri uri) ->
            vratiSlike(uri == null ? null : new Uri[] { uri }));
    // v203 Google-ov prozor za dozvolu Drive-a (izbor naloga, „Dozvoli“); ishod ide dodatku GoogleDrive
    private final ActivityResultLauncher<IntentSenderRequest> googleProzor =
        registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), res -> {
            GoogleDrivePlugin p = googleDodatak();
            if (p != null) p.rezultat(res.getResultCode(), res.getData());
        });

    // v315 (B3) Google-ov skener dokumenata (ML Kit); ishod ide dodatku Skener
    private final ActivityResultLauncher<IntentSenderRequest> skenerProzor =
        registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), res -> {
            SkenerPlugin p = skenerDodatak();
            if (p != null) p.rezultat(res.getResultCode(), res.getData());
        });

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(SacuvajKaoPlugin.class);   // pre super.onCreate (zvanična dokumentacija Capacitor-a)
        registerPlugin(TrakePlugin.class);
        registerPlugin(ZakljucavanjePlugin.class);
        registerPlugin(PrecicaPlugin.class);
        registerPlugin(GoogleDrivePlugin.class);
        registerPlugin(VidzetPlugin.class);   // v214 vidžet na početnom ekranu
        registerPlugin(PrimanjePlugin.class);   // v252 Podeli → Arhiva
        registerPlugin(BajtoviPlugin.class);   // v266 brz prenos fajla (bajtovi, bez base64)
        registerPlugin(FasciklePlugin.class);   // v272 praćene fascikle (snimci ekrana)
        registerPlugin(SkenerPlugin.class);   // v315 skener dokumenata (ML Kit)
        registerPlugin(TekstPlugin.class);   // v316 tekst iz slike (ML Kit)
        registerPlugin(SlikePlugin.class);   // B1-1 fotografije kao galerija (inSampleSize, deo pri uvećanju)
        registerPlugin(SpoljnoPlugin.class);   // v415 AI ključ: otvori AI Studio, nalepi ključ
        super.onCreate(savedInstanceState);
        // Galerija: Androidov birač fotografija umesto opšteg birača fajlova (brže, kao u Chrome-u)
        getBridge().getWebView().setWebChromeClient(new BiracSlika(getBridge(), this));
        // v259: bez Androidovog efekta odbijanja/rastezanja na ivici liste (zvanično: View.setOverScrollMode, OVER_SCROLL_NEVER)
        getBridge().getWebView().setOverScrollMode(View.OVER_SCROLL_NEVER);
        // SystemBars postavi svoju boju preko glavne niti; naša ide posle nje (ista nit, redom)
        getWindow().getDecorView().post(() -> TrakePlugin.primeni(this));
    }

    void izaberiSlike(ValueCallback<Uri[]> povratak, boolean vise) {
        vratiSlike(null);   // prethodni nezavršen izbor se otkazuje
        slikePovratak = povratak;
        PickVisualMediaRequest zahtev = new PickVisualMediaRequest.Builder()
            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
            .build();
        try {
            if (vise) biracVise.launch(zahtev); else biracJedan.launch(zahtev);
        } catch (Exception e) {
            vratiSlike(null);
        }
    }

    void googleDozvola(IntentSenderRequest zahtev) {
        try {
            googleProzor.launch(zahtev);
        } catch (Exception e) {
            GoogleDrivePlugin p = googleDodatak();
            if (p != null) p.rezultat(RESULT_CANCELED, null);
        }
    }

    void pokreniSkener(IntentSenderRequest zahtev) {
        try {
            skenerProzor.launch(zahtev);
        } catch (Exception e) {
            SkenerPlugin p = skenerDodatak();
            if (p != null) p.rezultat(RESULT_CANCELED, null);
        }
    }

    private SkenerPlugin skenerDodatak() {
        PluginHandle h = getBridge() == null ? null : getBridge().getPlugin("Skener");
        return h == null ? null : (SkenerPlugin) h.getInstance();
    }

    private GoogleDrivePlugin googleDodatak() {
        PluginHandle h = getBridge() == null ? null : getBridge().getPlugin("GoogleDrive");
        return h == null ? null : (GoogleDrivePlugin) h.getInstance();
    }

    private void vratiSlike(Uri[] uris) {
        ValueCallback<Uri[]> p = slikePovratak;
        slikePovratak = null;
        if (p != null) p.onReceiveValue(uris);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);  // SystemBars ovde vraća boju trake iz teme telefona
        getWindow().getDecorView().post(() -> TrakePlugin.primeni(this));
    }
}
