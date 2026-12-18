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
import android.os.Handler;
import android.os.Looper;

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

    public class AdsBridge {
        @JavascriptInterface public void showRewardedAd(String chapterNo) {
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
                if (changed) { setupBanner(); rewardedAd = null; interstitialAd = null; appOpenAd = null; loadRewarded(); loadInterstitial(); loadAppOpen(); }
            });
        }
        @JavascriptInterface public void showInterstitial() {
            runOnUiThread(() -> {
                if (interstitialAd != null) {
                    interstitialAd.show(MainActivity.this);
                    loadInterstitial();
                }
            });
        }
    }

    private void loadRewarded() {
        RewardedAd.load(this, rewardedId, new AdRequest.Builder().build(),
            new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError e) { rewardedAd = null; retryHandler.postDelayed(() -> loadRewarded(), 5000); }
            });
    }

    private void loadInterstitial() {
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
        AppOpenAd.load(this, appOpenId, new AdRequest.Builder().build(),
            new AppOpenAd.AppOpenAdLoadCallback() {
                @Override public void onAdLoaded(AppOpenAd ad) {
                    appOpenAd = ad;
                    if (!appOpenShown) {
                        appOpenShown = true;
                        // Show once, after splash (2.3s) has passed
                        retryHandler.postDelayed(() -> {
                            if (appOpenAd != null) { appOpenAd.show(MainActivity.this); appOpenAd = null; }
                        }, 3500);
                    }
                }
                @Override public void onAdFailedToLoad(LoadAdError e) { appOpenAd = null; }
            });
    }

    private void setupBanner() {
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
        SharedPreferences sp = getSharedPreferences("pg_ads", MODE_PRIVATE);
        bannerId = sp.getString("banner", DEF_BANNER);
        interstitialId = sp.getString("interstitial", DEF_INTERSTITIAL);
        rewardedId = sp.getString("rewarded", DEF_REWARDED);
        appOpenId = sp.getString("appOpen", DEF_APP_OPEN);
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
        webView.addJavascriptInterface(new AdsBridge(), "AndroidAds");
        webView.evaluateJavascript(
            "window.print = function(){ if(window.AndroidPrint) AndroidPrint.print(); };", null);
        webView.loadUrl("file:///android_asset/index.html");
        root.addView(webView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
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
