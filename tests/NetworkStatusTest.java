package dev.aiwolfie.alpineterm;

public class NetworkStatusTest {
    public static void main(String[] args) {
        assert NetworkStatus.status(false,false,true,true).equals("Offline");
        assert NetworkStatus.status(true,true,true,true).equals("Sign in required");
        assert NetworkStatus.status(true,false,false,false).equals("Local only");
        assert NetworkStatus.status(true,false,false,true).equals("Internet unverified");
        assert NetworkStatus.status(true,false,true,true).equals("Online");
        NetworkStatus log = new NetworkStatus();
        log.changed("01","Wi-Fi");
        log.record("02","Test");
        log.changed("03","Wi-Fi");
        assert log.history().equals("02   Test\n\n01   Wi-Fi");
        for (int i=0;i<14;i++) log.changed("time","Change "+i);
        assert log.history().split("\n\n").length == 12;
        assert log.history().startsWith("time   Change 13");
        assert log.history().endsWith("time   Change 2");
        log.clear();
        assert log.history().isEmpty();
    }
}
