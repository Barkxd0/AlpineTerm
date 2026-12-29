package dev.aiwolfie.alpineterm;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.stream.Stream;

public class WorkspaceTest {
    interface Operation { void run() throws Exception; }
    static void reject(Operation operation) throws Exception {
        try { operation.run(); throw new AssertionError("Unexpected success"); }
        catch(IOException expected) {}
    }
    public static void main(String[] args) throws Exception {
        Path tmp=Files.createTempDirectory("workspace-check");
        try {
            Workspace ws=new Workspace();
            Path project=Files.createDirectory(tmp.resolve("project"));
            Path state=tmp.resolve("state");
            Path source=Files.createDirectories(project.resolve("src")).resolve("main.py");
            Files.writeString(source,"def hello(): pass");
            Files.writeString(project.resolve(".env"),"hidden");
            Files.writeString(Files.createDirectories(project.resolve("build")).resolve("other.py"),"def generated(): pass");
            Files.createSymbolicLink(project.resolve("outside"),tmp);
            reject(()->Workspace.resolve(project,"../state"));
            reject(()->Workspace.resolve(project,"outside/file"));
            reject(()->Workspace.resolve(project,"/tmp"));
            assert ws.index(project,"hello",false).contains("main.py");
            assert ws.index(project,"",false).contains("reused 1");
            assert !ws.index(project,"generated",false).contains("other.py");
            Files.writeString(source,"def changed(): pass");
            assert ws.index(project,"changed",false).contains("reused 0");
            assert ws.index(project,"changed",true).contains("reused 0");
            String log="Building\nmain.cpp:12:4: error: expected expression\nwarning: unused\nwarning: unused";
            Files.writeString(project.resolve("build/output.log"),log);
            String issues=Workspace.diagnose(project,"build/output.log","");
            assert issues.equals(Workspace.diagnose(project,"",log));
            assert issues.contains("Log line 2") && issues.indexOf("unused")==issues.lastIndexOf("unused");
            assert Workspace.diagnose(project,"","done").contains("unconfirmed");
            reject(()->Workspace.diagnose(project,"outside/file",""));
            ws.memory(state,"append","use Java");
            assert new Workspace().memory(state,"read","").contains("use Java");
            assert !ws.memory(tmp.resolve("other"),"read","").contains("use Java");
            reject(()->ws.memory(state,"append","x".repeat(16384)));
            ws.memory(state,"clear","");
            assert !ws.memory(state,"read","").contains("use Java");
            ws.snapshot(project,state,"create","");
            String id=ws.snapshot(project,state,"list","");
            Files.writeString(source,"new");
            ws.snapshot(project,state,"restore",id);
            Path restored=project.resolve("Recovered-"+id);
            assert Files.readString(restored.resolve("src/main.py")).contains("changed");
            assert Files.readString(source).equals("new");
            assert !Files.exists(restored.resolve(".env")) && !Files.exists(restored.resolve("build"));
            assert !Files.exists(restored.resolve("outside"));
            reject(()->ws.snapshot(project,state,"restore",id));
            reject(()->ws.snapshot(project,state,"delete","../project"));
            ws.snapshot(project,state,"delete",id);
            assert ws.snapshot(project,state,"list","").equals("No snapshots");
            Files.write(project.resolve("large"),new byte[8388609]);
            reject(()->ws.snapshot(project,state,"create",""));
            try(Stream<Path> entries=Files.list(state)){assert entries.count()==0;}
            assert Workspace.health(100,100,true,"Unreachable").contains("low memory");
            assert Workspace.health(100,100,false,"Responding").contains("low storage");
            System.out.println("Workspace index, diagnostics, snapshots, memory, health and isolation passed");
        } finally {
            try(Stream<Path> paths=Files.walk(tmp)){
                for(Path path:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
            }
        }
    }
}
