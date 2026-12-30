package dev.aiwolfie.alpineterm;

public final class UpdatePolicyTest {
    public static void main(String[] args) throws Exception {
        var manifest = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                .newDocumentBuilder().parse("AndroidManifest.xml").getDocumentElement();
        String currentTag = "v" + manifest.getAttribute("android:versionName");
        long currentCode = Long.parseLong(manifest.getAttribute("android:versionCode"));
        String notes = java.nio.file.Files.readString(java.nio.file.Path.of("RELEASE.md"));
        // The published release may lag behind the development branch.
        long publishedCode = UpdatePolicy.code(notes);
        assert publishedCode > 0 && publishedCode <= currentCode
                : "Check the Android version code in RELEASE.md";
        var link = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(UpdatePolicy.ROOT)
                + "(v[0-9][A-Za-z0-9._+-]*)/AlpineTerm-\\1[.]apk").matcher(notes);
        assert link.find() : "Missing release download";
        String download = link.group();
        assert currentTag.equals(link.group(1)) == (publishedCode == currentCode)
                : "A different release must have a different version code";
        assert java.nio.file.Files.readString(java.nio.file.Path.of("README.md")).contains(download)
                : "Check the APK link in README.md";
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
        for(long size:new long[]{1,32768,7810574,128L*1024*1024}){
            assert UpdatePolicy.percent(0,size)==0;
            assert UpdatePolicy.percent(size-1,size)<100;
            assert UpdatePolicy.percent(size,size)==100;
        }
        assert UpdatePolicy.percent(123,1000)==12;
        assert UpdatePolicy.percent(500,1000)==50;
        assert UpdatePolicy.due(100,0);
        assert !UpdatePolicy.due(43200000,1);
        assert UpdatePolicy.due(43200001,1);
        System.out.println("Release code, APK URL, digest format, size limits and check interval passed");
    }
}
