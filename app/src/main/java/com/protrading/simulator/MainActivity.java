package com.protrading.simulator;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.amazon.device.drm.LicensingService;
import com.amazon.device.iap.PurchasingListener;
import com.amazon.device.iap.PurchasingService;
import com.amazon.device.iap.model.FulfillmentResult;
import com.amazon.device.iap.model.Product;
import com.amazon.device.iap.model.ProductDataResponse;
import com.amazon.device.iap.model.PurchaseResponse;
import com.amazon.device.iap.model.PurchaseUpdatesResponse;
import com.amazon.device.iap.model.Receipt;
import com.amazon.device.iap.model.UserDataResponse;

import org.json.JSONObject;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends AppCompatActivity implements PurchasingListener {

    private WebView webView;
    private static final Set<String> SKUS = new HashSet<>(Arrays.asList(
            "chips_pack_starter",
            "chips_pack_bronze",
            "chips_pack_popular",
            "chips_pack_value",
            "chips_pack_vip",
            "chips_pack_emperor"
    ));

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Fullscreen immersive mode
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );

        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setAllowFileAccess(true);

        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new IapBridge(), "AndroidIAP");
        webView.loadUrl("file:///android_asset/index.html");

        // Register Amazon IAP Listener
        PurchasingService.registerListener(getApplicationContext(), this);

        // Handle Hardware Back Button
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript("if(window.handleAndroidBack){window.handleAndroidBack();}", null);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        PurchasingService.getUserData();
        PurchasingService.getProductData(SKUS);
        PurchasingService.getPurchaseUpdates(false);
    }

    public class IapBridge {
        @JavascriptInterface
        public void purchase(String sku) {
            runOnUiThread(() -> PurchasingService.purchase(sku));
        }
    }

    private void evalJs(String js) {
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    @Override
    public void onUserDataResponse(UserDataResponse response) {
        // Optional user data tracking
    }

    @Override
    public void onProductDataResponse(ProductDataResponse response) {
        if (response.getRequestStatus() == ProductDataResponse.RequestStatus.SUCCESSFUL) {
            try {
                JSONObject prices = new JSONObject();
                Map<String, Product> products = response.getProductData();
                for (Map.Entry<String, Product> entry : products.entrySet()) {
                    if (entry.getValue() != null && entry.getValue().getPrice() != null) {
                        prices.put(entry.getKey(), entry.getValue().getPrice());
                    }
                }
                String safeJson = JSONObject.quote(prices.toString());
                evalJs("if(window.onAmazonPricesLoaded){window.onAmazonPricesLoaded(" + safeJson + ");}");
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onPurchaseResponse(PurchaseResponse response) {
        PurchaseResponse.RequestStatus status = response.getRequestStatus();
        if (status == PurchaseResponse.RequestStatus.SUCCESSFUL) {
            Receipt receipt = response.getReceipt();
            if (receipt != null && !receipt.isCanceled()) {
                String sku = receipt.getSku();
                String receiptId = receipt.getReceiptId();
                PurchasingService.notifyFulfillment(receiptId, FulfillmentResult.FULFILLED);
                evalJs("if(window.onAmazonPurchaseSuccess){window.onAmazonPurchaseSuccess("
                        + JSONObject.quote(sku) + "," + JSONObject.quote(receiptId) + ");}");
            }
        } else {
            String reason = status != null ? status.name() : "CANCELLED";
            evalJs("if(window.onAmazonPurchaseFailed){window.onAmazonPurchaseFailed("
                    + JSONObject.quote(reason) + ");}");
        }
    }

    @Override
    public void onPurchaseUpdatesResponse(PurchaseUpdatesResponse response) {
        if (response.getRequestStatus() == PurchaseUpdatesResponse.RequestStatus.SUCCESSFUL) {
            for (Receipt receipt : response.getReceipts()) {
                if (!receipt.isCanceled()) {
                    String sku = receipt.getSku();
                    String receiptId = receipt.getReceiptId();
                    PurchasingService.notifyFulfillment(receiptId, FulfillmentResult.FULFILLED);
                    evalJs("if(window.onAmazonPurchaseSuccess){window.onAmazonPurchaseSuccess("
                            + JSONObject.quote(sku) + "," + JSONObject.quote(receiptId) + ");}");
                }
            }
            if (response.hasMore()) {
                PurchasingService.getPurchaseUpdates(false);
            }
        }
    }
}
