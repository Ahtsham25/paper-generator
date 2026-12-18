package com.papergenerator.app;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.print.PrintManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.content.ContentValues;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.appopen.AppOpenAd;
import android.content.SharedPreferences;

// Ad unit IDs: Google TEST IDs by default. Owner changes them from the
// Admin Panel (Ad Manager) -> Firestore config -> web app passes them here
// via AndroidAds.setAdUnitIds(); saved in SharedPreferences for next launch.
// NOTE: AdMob App ID lives in AndroidManifest and can only change with a new APK.
public class MainActivity extends Activity {
    private static final String DEF_BANNER = "ca-app-pub-3940256099942544/6300978111";
    private static final String DEF_INTERSTITIAL = "ca-app-pub-3940256099942544/1033173712";
    private static final String DEF_REWARDED = "ca-app-pub-3940256099942544/5224354917";
    private static final String DEF_APP_OPEN = "ca-app-pub-3940256099942544/9257395921";
    private String bannerId = DEF_BANNER, interstitialId = DEF_INTERSTITIAL;
    private String rewardedId = DEF_REWARDED, appOpenId = DEF_APP_OPEN;
    private LinearLayout rootLayout;
    private AdView bannerView;
    private AppOpenAd appOpenAd;
    private boolean appOpenShown = false;
    private long appStartMs = 0; // splash 5s: app-open us ke baad hi dikhe

    // Premium buyer ko KOI ad nahi: banner, interstitial, rewarded,
    // app-open — chaaron band. Web app AndroidAds.setPremium() se batati
    // hai; halat SharedPreferences mein rehti hai taake app khulte hi
    // (web load hone se pehle) bhi ad na aaye. Expiry guzar jaye to
    // ads khud wapas aa jate hain.
    private boolean premiumActive = false;

    private WebView webView;
    private RewardedAd rewardedAd;
    private final Handler retryHandler = new Handler(Looper.getMainLooper());
    private InterstitialAd interstitialAd;

    public class PrintBridge {
        @JavascriptInterface public void print() {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                pm.print("Paper Generator", webView.createPrintDocumentAdapter("Paper"), null);
            });
        }
    }

    // WebView mein blob download kaam nahi karta, is liye web app PDF/file
    // base64 mein bhejti hai aur ye bridge use phone ke Downloads folder
    // mein asal file bana kar save karta hai. true = save ho gayi.
    public class FilesBridge {
        @JavascriptInterface public boolean saveBase64File(String base64, String filename, String mime) {
            try {
                byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                String name = (filename == null || filename.trim().isEmpty())
                        ? "paper-generator-paper.pdf" : filename.replaceAll("[\\\\/:*?\"<>|]", "-");
                String type = (mime == null || mime.trim().isEmpty()) ? "application/pdf" : mime;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    values.put(MediaStore.Downloads.MIME_TYPE, type);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return false;
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) return false;
                        out.write(bytes);
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null || (!dir.exists() && !dir.mkdirs())) {
                        dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    }
                    if (dir == null) return false;
                    try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
                        out.write(bytes);
                    }
                }
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "Save ho gayi: Downloads/" + name, Toast.LENGTH_LONG).show());
                return true;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "File save nahi ho saki", Toast.LENGTH_LONG).show());
                return false;
            }
        }
    }

    public class AdsBridge {
        @JavascriptInterface public void setPremium(boolean active, long expiryMs) {
            SharedPreferences sp = getSharedPreferences("pg_ads", MODE_PRIVATE);
            sp.edit().putBoolean("premium", active).putLong("premiumExpiry", expiryMs).apply();
            runOnUiThread(() -> {
                premiumActive = active && (expiryMs <= 0 || System.currentTimeMillis() < expiryMs);
                if (premiumActive) {
                    if (bannerView != null) { rootLayout.removeView(bannerView); bannerView.destroy(); bannerView = null; }
                    rewardedAd = null; interstitialAd = null; appOpenAd = null;
                } else {
                    if (bannerView == null && rootLayout != null) setupBanner();
                    loadRewarded(); loadInterstitial(); loadAppOpen();
                }
            });
        }
        @JavascriptInterface public void showRewardedAd(String chapterNo) {
            if (premiumActive) return;
            runOnUiThread(() -> {
                if (rewardedAd != null) {
                    rewardedAd.show(MainActivity.this, reward -> {
                        webView.evaluateJavascript("unlockChapter(" + chapterNo + ")", null);
                        loadRewarded();
                    });
                } else {
                    // Ad not ready: load and let user retry
                    loadRewarded(); // retry loop keeps loading every 5s in background
                }
            });
        }
        // Called by web app after fetching Admin Panel config (Firestore config/app)
        @JavascriptInterface public void setAdUnitIds(String banner, String interstitial, String rewarded, String appOpen) {
            runOnUiThread(() -> {
                SharedPreferences sp = getSharedPreferences("pg_ads", MODE_PRIVATE);
                SharedPreferences.Editor e = sp.edit();
                boolean changed = false;
                if (validAdId(banner) && !banner.equals(bannerId)) { bannerId = banner; e.putString("banner", banner); changed = true; }
                if (validAdId(interstitial) && !interstitial.equals(interstitialId)) { interstitialId = interstitial; e.putString("interstitial", interstitial); changed = true; }
                if (validAdId(rewarded) && !rewarded.equals(rewardedId)) { rewardedId = rewarded; e.putString("rewarded", rewarded); changed = true; }
                if (validAdId(appOpen) && !appOpen.equals(appOpenId)) { appOpenId = appOpen; e.putString("appOpen", appOpen); changed = true; }
                e.apply();
                if (changed && !premiumActive) { setupBanner(); rewardedAd = null; interstitialAd = null; appOpenAd = null; loadRewarded(); loadInterstitial(); loadAppOpen(); }
            });
        }
        @JavascriptInterface public void showInterstitial() {
            if (premiumActive) return;
            runOnUiThread(() -> {
                if (interstitialAd != null) {
                    interstitialAd.show(MainActivity.this);
                    loadInterstitial();
                }
            });
        }
    }

    private void loadRewarded() {
        if (premiumActive) return;
        RewardedAd.load(this, rewardedId, new AdRequest.Builder().build(),
            new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError e) { rewardedAd = null; retryHandler.postDelayed(() -> loadRewarded(), 5000); }
            });
    }

    private void loadInterstitial() {
        if (premiumActive) return;
        InterstitialAd.load(this, interstitialId, new AdRequest.Builder().build(),
            new InterstitialAdLoadCallback() {
                @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError e) { interstitialAd = null; retryHandler.postDelayed(() -> loadInterstitial(), 5000); }
            });
    }

    private boolean validAdId(String id) {
        return id != null && id.matches("ca-app-pub-\\d+/\\d+");
    }

    private void loadAppOpen() {
        if (premiumActive) return;
        AppOpenAd.load(this, appOpenId, new AdRequest.Builder().build(),
            new AppOpenAd.AppOpenAdLoadCallback() {
                @Override public void onAdLoaded(AppOpenAd ad) {
                    appOpenAd = ad;
                    if (!appOpenShown) {
                        appOpenShown = true;
                        // Show once, after the 5s splash has passed (ads
                        // preload during splash; premium never loads them)
                        long wait = Math.max(0, 5300 - (System.currentTimeMillis() - appStartMs));
                        retryHandler.postDelayed(() -> {
                            if (!premiumActive && appOpenAd != null) { appOpenAd.show(MainActivity.this); appOpenAd = null; }
                        }, wait);
                    }
                }
                @Override public void onAdFailedToLoad(LoadAdError e) { appOpenAd = null; }
            });
    }

    private void setupBanner() {
        if (premiumActive) return;
        if (bannerView != null) { rootLayout.removeView(bannerView); bannerView.destroy(); }
        bannerView = new AdView(this);
        bannerView.setAdSize(AdSize.BANNER);
        bannerView.setAdUnitId(bannerId);
        bannerView.loadAd(new AdRequest.Builder().build());
        rootLayout.addView(bannerView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        appStartMs = System.currentTimeMillis();
        SharedPreferences sp = getSharedPreferences("pg_ads", MODE_PRIVATE);
        bannerId = sp.getString("banner", DEF_BANNER);
        interstitialId = sp.getString("interstitial", DEF_INTERSTITIAL);
        rewardedId = sp.getString("rewarded", DEF_REWARDED);
        appOpenId = sp.getString("appOpen", DEF_APP_OPEN);
        long premiumExpiry = sp.getLong("premiumExpiry", 0);
        premiumActive = sp.getBoolean("premium", false)
                && (premiumExpiry <= 0 || System.currentTimeMillis() < premiumExpiry);
        MobileAds.initialize(this, status -> {});

        LinearLayout root = new LinearLayout(this);
        rootLayout = root;
        root.setOrientation(LinearLayout.VERTICAL);

        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // Page load ke BAAD lagana zaroori hai, warna override mit jata
                // hai aur window.print() WebView mein kuch nahi karta.
                view.evaluateJavascript(
                    "window.print = function(){ if(window.AndroidPrint) AndroidPrint.print(); };", null);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    // wa.me and other external links open in their app/browser
                    if (url.contains("wa.me") || url.contains("whatsapp")) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); return true; }
                        catch (Exception e) { return false; }
                    }
                    return false;
                }
                // whatsapp://, tel:, mailto: etc. open in the right app
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { /* app not installed */ }
                return true;
            }
        });
        webView.addJavascriptInterface(new PrintBridge(), "AndroidPrint");
        webView.addJavascriptInterface(new FilesBridge(), "AndroidFiles");
        webView.addJavascriptInterface(new AdsBridge(), "AndroidAds");
        // http(s) downloads (blob ke ilawa) system DownloadManager se
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                android.app.DownloadManager dm =
                        (android.app.DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                android.app.DownloadManager.Request req =
                        new android.app.DownloadManager.Request(Uri.parse(url));
                req.setMimeType(mimeType);
                req.setNotificationVisibility(
                        android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                        android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType));
                if (dm != null) dm.enqueue(req);
            } catch (Exception e) { /* blob files AndroidFiles bridge se save hoti hain */ }
        });
        webView.loadUrl("file:///android_asset/index.html");
        root.addView(webView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        // Ads preload app start par hi shuru: 5s splash ke doran banner,
        // interstitial, rewarded aur app-open load ho jate hain.
        // Premium user ke liye chaaron band (har load premiumActive check karta hai).
        setupBanner();
        loadRewarded();
        loadInterstitial();
        loadAppOpen();
    }

    @Override public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
