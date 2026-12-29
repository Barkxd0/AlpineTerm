package dev.aiwolfie.alpineterm;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class ServiceLaunchTest {
    public static void main(String[] args) throws Exception {
        assert ServiceLaunch.await(()->"started",()->false).equals("started");
        CountDownLatch release=new CountDownLatch(1), cleaned=new CountDownLatch(1);
        AtomicInteger checks=new AtomicInteger();
        try {
            String result=ServiceLaunch.await(()->{
                try {
                    if(!release.await(5,TimeUnit.SECONDS)) throw new IOException("waited for launcher");
                    return "late";
                } finally { cleaned.countDown(); }
            },()->checks.incrementAndGet()==2);
            assert result.isEmpty() && checks.get()==2 && cleaned.getCount()==1;
        } finally { release.countDown(); }
        assert cleaned.await(2,TimeUnit.SECONDS);
        assert ServiceLaunch.await(()->{Thread.sleep(430);return "startup diagnostic";},
                ()->false).equals("startup diagnostic");
        try {
            ServiceLaunch.await(()->{throw new IOException("failed");},()->false);
            throw new AssertionError("exception lost");
        } catch(IOException expected) { assert expected.getMessage().equals("failed"); }
        System.out.println("Launcher checks passed: immediate exit, delayed health, cleanup, no service, exception");
    }
}
