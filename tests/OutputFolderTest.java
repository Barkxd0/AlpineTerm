package dev.aiwolfie.alpineterm;

import java.io.File;
import java.nio.file.*;
import java.util.*;

public class OutputFolderTest {
    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory("output-test");
        File projects=Files.createDirectory(tmp.resolve("Projects")).toFile();
        File output=OutputFolder.ensure(tmp.toFile(),projects);
        assert output.equals(tmp.resolve("AlpineTerm/Output").toFile());
        Path keep=Files.createFile(output.toPath().resolve("report"));
        assert OutputFolder.ensure(tmp.toFile(),projects).equals(output);
        assert Files.exists(keep);
        assert OutputFolder.resolve(output,"/mnt/output/report").equals(keep.toFile());
        List<String> binds=new ArrayList<>();
        OutputFolder.bind(output,binds);
        assert binds.equals(Arrays.asList("-b",output+":/mnt/output"));
        Path link=Files.createSymbolicLink(output.toPath().resolve("link"),tmp);
        for(String path:new String[]{"../file","link/file"}) {
            try { OutputFolder.resolve(output,"/mnt/output/"+path); throw new AssertionError(); }
            catch(SecurityException expected) {}
        }
        File fallback=OutputFolder.ensure(null,projects);
        assert fallback.equals(new File(projects,"Output"));
        assert OutputFolder.ensure(null,null)==null;
        for(Path path:new Path[]{keep,link,output.toPath(),output.getParentFile().toPath(),fallback.toPath(),projects.toPath(),tmp}) Files.delete(path);
        System.out.println("Output folder, fallback, binding and path checks passed");
    }
}
