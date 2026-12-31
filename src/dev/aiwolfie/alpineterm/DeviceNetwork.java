package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;
import java.net.URL;
import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;
import javax.net.ssl.HttpsURLConnection;

final class DeviceNetwork {
    private final Activity activity;
    private final ConnectivityManager manager;
    private final TextView headline, details, test, result;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final NetworkStatus log = new NetworkStatus();
    private final Runnable refresh = this::update;
    private boolean active, registered, busy;
    private Network current;
    private int generation;

    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        private void schedule() {
            main.removeCallbacks(refresh);
            main.postDelayed(refresh, 250);
        }
        @Override public void onAvailable(Network network) { schedule(); }
        @Override public void onLost(Network network) { schedule(); }
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) { schedule(); }
    };

    DeviceNetwork(Activity activity, TextView headline, TextView details, TextView test,
                  TextView result, TextView history) {
        this.activity = activity;
        manager = activity.getSystemService(ConnectivityManager.class);
        this.headline = headline;
        this.details = details;
        this.test = test;
        this.result = result;
        test.setOnClickListener(v -> check());
        history.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle("Recent activity")
                .setMessage(log.history().isEmpty() ? "No changes this session." : log.history())
                .setNeutralButton("Clear", (dialog, which) -> log.clear())
                .setPositiveButton("Close", null).show());
    }

    void watch(boolean visible) {
        if (active == visible) return;
        active = visible;
        if (visible) {
            try {
                manager.registerDefaultNetworkCallback(callback, main);
                registered = true;
            } catch (RuntimeException ignored) { registered = false; }
            update();
        } else {
            if (registered) manager.unregisterNetworkCallback(callback);
            registered = false;
            main.removeCallbacks(refresh);
            invalidateTest();
        }
    }

    private void invalidateTest() {
        generation++;
        busy = false;
        test.setText("Test GitHub");
        result.setText("");
        result.setVisibility(android.view.View.GONE);
    }

    private static String now() {
        return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date());
    }

    private void update() {
        if (!active) return;
        Network network = manager.getActiveNetwork();
        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
        if (!Objects.equals(current, network)) invalidateTest();
        current = network;
        boolean portal = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
        boolean valid = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        boolean internet = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        String state = NetworkStatus.status(network != null, portal, valid, internet);
        String transport = caps == null ? "Android" :
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "Android VPN" :
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" :
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Mobile data" :
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Android";
        String title = transport + "  ·  " + state;
        headline.setText(title);
        headline.setTextColor(valid && internet && !portal ? AlpineUi.GREEN : AlpineUi.AMBER);
        String info = network == null ? "Connect to Wi-Fi or mobile data." :
                portal ? "Sign in from Android’s network settings." :
                (manager.isActiveNetworkMetered() ? "Metered" : "Unmetered") +
                (manager.getRestrictBackgroundStatus() == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
                        ? "  ·  Data Saver active" : "");
        details.setText(info + (registered ? "" : "  ·  Reopen to refresh"));
        log.changed(now(), title + "  ·  " + info);
        test.setEnabled(!busy && internet && !portal);
        test.setAlpha(test.isEnabled() ? 1f : .55f);
    }

    private void check() {
        update();
        if (!test.isEnabled() || current == null) return;
        Network network = current;
        int token = ++generation;
        busy = true;
        test.setEnabled(false);
        test.setText("Testing…");
        result.setVisibility(android.view.View.GONE);
        new Thread(() -> {
            String message = probe(network);
            main.post(() -> {
                if (!active || generation != token) return;
                busy = false;
                test.setText("Test GitHub");
                update();
                if (generation != token) return;
                result.setText(message);
                result.setVisibility(android.view.View.VISIBLE);
                log.record(now(), message);
            });
        }, "device-https-check").start();
    }

    private static String probe(Network network) {
        HttpsURLConnection connection = null;
        long start = SystemClock.elapsedRealtime();
        try {
            connection = (HttpsURLConnection) network.openConnection(new URL("https://github.com/"));
            connection.setRequestMethod("HEAD");
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            int code = connection.getResponseCode();
            return "GitHub  ·  HTTP " + code + "  ·  " + (SystemClock.elapsedRealtime() - start) + " ms";
        } catch (java.net.UnknownHostException e) {
            return "DNS couldn’t find github.com.";
        } catch (java.net.SocketTimeoutException e) {
            return "GitHub timed out. Try again.";
        } catch (javax.net.ssl.SSLException e) {
            return "Secure connection failed. Check your device clock.";
        } catch (java.io.IOException | SecurityException e) {
            return "Couldn’t reach GitHub on this network.";
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
