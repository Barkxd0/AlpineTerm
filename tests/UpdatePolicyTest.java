package dev.aiwolfie.alpineterm;

public final class UpdatePolicyTest {
    public static void main(String[] args){
        String tag="v0.1-beta", name="AlpineTerm-v0.1-beta.apk";
        String url=UpdatePolicy.ROOT+tag+"/"+name;
        String hash="sha256:e236c71b0df461aeb0d09d723d0b900a692b581058a7a26c03bf87c5430773fa";
        assert UpdatePolicy.code("Android 9 or later. Android version code 8.")==8;
        assert UpdatePolicy.code("versionCode: 12")==12;
        assert UpdatePolicy.code("Android version code 1.")==1;
        assert UpdatePolicy.code("v0.1-beta")==0;
        assert UpdatePolicy.valid(tag,name,url,hash,7554881);
        assert !UpdatePolicy.valid(tag,name,url.replace("github.com","example.org"),hash,1);
        assert !UpdatePolicy.valid(tag,name,url,"",1);
        assert !UpdatePolicy.valid(tag,name,url,hash,0);
        assert !UpdatePolicy.valid(tag,name,url,hash,200000000);
        assert !UpdatePolicy.valid(tag,"../"+name,url,hash,1);
        assert UpdatePolicy.due(100,0);
        assert !UpdatePolicy.due(43200000,1);
        assert UpdatePolicy.due(43200001,1);
        System.out.println("Release code, APK URL, digest format, size limits and check interval passed");
    }
}
