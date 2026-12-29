package dev.aiwolfie.alpineterm;

import java.nio.file.*;
import java.io.IOException;
import java.util.Comparator;

public final class LocalFilesTest {
    interface Op { void run() throws Exception; }
    static void reject(Op action)throws Exception{
        try{action.run();throw new AssertionError("Unexpected success");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception {
        Path tmp=Files.createTempDirectory("alpine-files");
        try{
            Path home=Files.createDirectory(tmp.resolve("home"));
            LocalFiles f=new LocalFiles(home.toFile());
            f.create("","project",true);
            f.create("project","main.sh",false);
            String code="echo \u2603\r\n";
            f.save("project/main.sh","",code);
            assert f.read("project/main.sh").equals(code);
            reject(()->f.save("project/main.sh","","conflict"));
            assert f.read("project/main.sh").equals(code);
            reject(()->f.create("project","main.sh",false));
            reject(()->f.create("project","../other",false));
            reject(()->f.delete("","project"));
            Files.createSymbolicLink(home.resolve("link"),tmp);
            reject(()->f.create("link","outside",false));
            assert f.list("").size()==1;
            assert LocalFiles.bytes(home.toFile())==code.getBytes("UTF-8").length;
            f.rename("project","main.sh","new.sh");
            f.delete("project","new.sh");
            f.delete("","project");
            Files.write(home.resolve("binary"),new byte[]{0});
            reject(()->f.read("binary"));
            Files.write(home.resolve("huge"),new byte[524289]);
            reject(()->f.read("huge"));
            System.out.println("Files checks passed");
        }finally{
            try(var files=Files.walk(tmp)){
                files.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete());
            }
        }
    }
}
