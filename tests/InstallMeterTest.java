package dev.aiwolfie.alpineterm;
public final class InstallMeterTest {
    public static void main(String[] args) {
        assert InstallMeter.percent("0.0%")==0;
        assert InstallMeter.percent("1.4%")==1;
        assert InstallMeter.percent("####   40%")==40;
        assert InstallMeter.percent("#=#=-    99.9%")==99;
        assert InstallMeter.percent("100.0%")==100;
        assert InstallMeter.percent("101%")==-1;
        assert InstallMeter.percent("error after 40%")==-1;
        assert InstallMeter.percent("#=#=")==-1;
        System.out.println("8 installer meter cases passed");
    }
}
