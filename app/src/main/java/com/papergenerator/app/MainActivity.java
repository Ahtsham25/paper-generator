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

// TODO: Replace these TEST ad unit IDs with your own AdMob IDs before publishing.
// Test IDs are Google's official sample IDs and do not earn revenue.
public class MainActivity extends Activity {
    private static final String BANNER_ID = "ca-app-pub-3940256099942544/6300978111";
    private static final String INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712";
    private static final String REWARDED_ID = "ca-app-pub-3940256099942544/5224354917";
    // App Open ad unit (load on launch; shown once after splash if ready)
    private static final String APP_OPEN_ID = "ca-app-pub-3940256099942544/9257395921";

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
        RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(),
            new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError e) { rewardedAd = null; retryHandler.postDelayed(() -> loadRewarded(), 5000); }
            });
    }

    private void loadInterstitial() {
        InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(),
            new InterstitialAdLoadCallback() {
                @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError e) { interstitialAd = null; retryHandler.postDelayed(() -> loadInterstitial(), 5000); }
            });
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MobileAds.initialize(this, status -> {});

        LinearLayout root = new LinearLayout(this);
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

        // Banner ad at bottom
        AdView banner = new AdView(this);
        banner.setAdSize(AdSize.BANNER);
        banner.setAdUnitId(BANNER_ID);
        banner.loadAd(new AdRequest.Builder().build());
        root.addView(banner, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        loadRewarded();
        loadInterstitial();
    }

    @Override public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
