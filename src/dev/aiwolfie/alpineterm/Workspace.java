package dev.aiwolfie.alpineterm;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Local, bounded workspace operations. Only the index lives in RAM. */
final class Workspace {
    private static final int MB=1024*1024;
    private static final Pattern SOURCE=Pattern.compile("(?i).+\\.(java|kt|kts|c|cc|cpp|h|hpp|cs|py|go|rs|sh|js|jsx|ts|tsx|rb|php|swift|dart|lua|vue|html|css|gradle|xml|md|toml|json|yaml|yml|sql)|Makefile|Dockerfile");
    private static final Pattern SYMBOL=Pattern.compile(".*\\b(class|interface|enum|record|struct|def|fun|function|func|fn|type|const|public|private|protected|void)\\s+.*|^#+ .*");
    private static final Pattern ISSUE=Pattern.compile("(?i)\\b(error|warning|fatal|exception|failed|failure|undefined reference|cannot find symbol|not found|unresolved reference)\\b|\\w+Exception:|^[ew]: |^Caused by:");
    private static final Set<String> SKIP=new HashSet<>(Arrays.asList("node_modules","target","build","dist","out","__pycache__","venv","vendor"));
    private static final class Entry {
        final long size;
        final java.nio.file.attribute.FileTime modified;
        final String symbols;
        Entry(BasicFileAttributes a,String symbols) {
            size=a.size(); modified=a.lastModifiedTime(); this.symbols=symbols;
        }
    }
    private final Map<Path,Entry> cache=new LinkedHashMap<Path,Entry>(128,.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Path,Workspace.Entry> e){return size()>2048;}
    };

    static Path resolve(Path base,String relative) throws IOException {
        if(relative.startsWith("/") || relative.contains("\\")) throw new IOException("Use a relative project path");
        Path root=base.toAbsolutePath().normalize();
        if(!Files.isDirectory(root,NOFOLLOW_LINKS)) throw new IOException("Workspace unavailable");
        Path p=root;
        for(String part:relative.split("/")) {
            if(part.isEmpty() || part.equals(".")) continue;
            if(part.startsWith(".")) throw new IOException("Hidden paths and traversal are excluded");
            p=p.resolve(part);
            if(Files.isSymbolicLink(p)) throw new IOException("Symlinks are excluded");
        }
        return p;
    }

    private static byte[] read(Path p,int limit) throws IOException {
        if(!Files.isRegularFile(p,NOFOLLOW_LINKS)) throw new IOException("Expected a regular file");
        try(InputStream in=Files.newInputStream(p,NOFOLLOW_LINKS);
            ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] bytes=new byte[8192];
            for(int n;(n=in.read(bytes))!=-1;) {
                if(out.size()+n>limit) throw new IOException("File or operation exceeds size limit");
                out.write(bytes,0,n);
            }
            return out.toByteArray();
        }
    }

    private interface Visit {void file(Path file,BasicFileAttributes attrs) throws IOException;}
    private static void walk(Path root,Visit visit) throws IOException {
        if(!Files.isDirectory(root,NOFOLLOW_LINKS)) throw new IOException("Project directory not found");
        Files.walkFileTree(root,new SimpleFileVisitor<Path>() {
            int count;
            void check() throws IOException {
                if(++count>12000) throw new IOException("Too many entries. Choose a smaller project directory");
            }
            public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes a) throws IOException {
                check();
                String name=p.getFileName().toString();
                if(!p.equals(root) && (name.startsWith(".") || SKIP.contains(name) || name.startsWith("Recovered-")))
                    return FileVisitResult.SKIP_SUBTREE;
                if(p.getNameCount()-root.getNameCount()>48) throw new IOException("Project nested too deeply");
                return FileVisitResult.CONTINUE;
            }
            public FileVisitResult visitFile(Path p,BasicFileAttributes a) throws IOException {
                check();
                String name=p.getFileName().toString();
                if(a.isRegularFile() && !name.startsWith(".") && !name.matches("(?i).+\\.(pem|key|jks|keystore|p12)"))
                    visit.file(p,a);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    synchronized String index(Path root,String query,boolean refresh) throws IOException {
        String q=query.trim().toLowerCase(Locale.ROOT);
        StringBuilder result=new StringBuilder();
        int[] stats=new int[4]; // scanned, reused, skipped, bytes read
        walk(root,(p,a)->{
            if(!SOURCE.matcher(p.getFileName().toString()).matches()) return;
            Entry e=cache.get(p);
            if(!refresh && e!=null && e.size==a.size() && e.modified.equals(a.lastModifiedTime())) stats[1]++;
            else {
                if(a.size()>512*1024 || stats[3]+a.size()>24*MB) {stats[2]++; return;}
                byte[] data=read(p,512*1024);
                stats[3]+=data.length;
                StringBuilder outline=new StringBuilder();
                BufferedReader lines=new BufferedReader(new StringReader(new String(data,UTF_8)));
                int number=0;
                for(String line;(line=lines.readLine())!=null && outline.length()<1200;) {
                    number++;
                    if(line.length()>240 || !SYMBOL.matcher(line).matches()) continue;
                    outline.append(number).append(' ').append(line.trim()).append('\n');
                }
                e=new Entry(a,outline.toString());
                cache.put(p,e);
            }
            stats[0]++;
            String path=root.relativize(p).toString();
            boolean match=path.toLowerCase(Locale.ROOT).contains(q);
            if(result.length()>=16000 || !(match || e.symbols.toLowerCase(Locale.ROOT).contains(q))) return;
            result.append(path).append('\n');
            if(!q.isEmpty()) result.append(e.symbols);
        });
        return "Indexed "+stats[0]+" · reused "+stats[1]+" · size skipped "+stats[2]
                +(result.length()>=16000?" · results capped":"")+"\n"+result;
    }

    private static boolean has(Path root,String relative) {
        try { return Files.isRegularFile(resolve(root,relative),NOFOLLOW_LINKS); }
        catch(IOException ignored) { return false; }
    }

    // Only probe known filenames. Never source a script or echo its body into instructions.
    static String buildPlan(Path root) throws IOException {
        if(!Files.isDirectory(root,NOFOLLOW_LINKS)) throw new IOException("Project unavailable");
        List<String> steps=new ArrayList<>();
        if(has(root,"tests/check.sh")) steps.add("Project checks: inspect tests/check.sh, then bash tests/check.sh");
        if(has(root,"build.sh")) steps.add("Project build: inspect build.sh, then bash build.sh");
        if(has(root,"gradlew") || has(root,"build.gradle") || has(root,"build.gradle.kts")
                || has(root,"settings.gradle") || has(root,"settings.gradle.kts")) {
            String gradle=has(root,"gradlew")?"sh gradlew":"gradle";
            boolean android=has(root,"app/src/main/AndroidManifest.xml") || has(root,"src/main/AndroidManifest.xml");
            steps.add("Gradle: "+gradle+" tasks --all. Confirm available tasks before "+
                    gradle+(android?" testDebugUnitTest assembleDebug (requires Android SDK)":" check build"));
        }
        if(has(root,"pom.xml")) steps.add("Maven: "+(has(root,"mvnw")?"sh mvnw":"mvn")+" verify");
        if(has(root,"package.json")) {
            List<String> managers=new ArrayList<>();
            if(has(root,"pnpm-lock.yaml")) managers.add("pnpm");
            if(has(root,"package-lock.json") || has(root,"npm-shrinkwrap.json")) managers.add("npm");
            if(has(root,"yarn.lock")) managers.add("yarn");
            if(has(root,"bun.lock") || has(root,"bun.lockb")) managers.add("bun");
            String manager=managers.size()==1?managers.get(0):null;
            steps.add("Node: "+(manager==null?"Check packageManager in package.json before choosing a runner. Lockfile matches "+managers:
                    "Lockfile suggests "+manager+". Use "+manager+" run <script>")+
                    ". Inspect scripts in package.json for lint, typecheck, test and build. Only run defined scripts.");
        }
        if(has(root,"Cargo.toml")) steps.add("Rust: cargo check, then cargo test");
        if(has(root,"go.mod")) steps.add("Go: go test ./... and go build ./...");
        if(has(root,"pyproject.toml") || has(root,"requirements.txt") || has(root,"setup.py") || has(root,"pytest.ini"))
            steps.add("Python: inspect test configuration. If pytest is configured, use python3 -m pytest");
        if(has(root,"CMakeLists.txt")) steps.add("CMake: cmake -S . -B build, then cmake --build build");
        else if(has(root,"Makefile")) steps.add("Make: inspect Makefile for build and test targets");
        if(steps.isEmpty()) steps.add("No recognized build entry point here. Use workspace_index to locate a module or project instructions.");
        StringBuilder plan=new StringBuilder("Candidates only. Nothing was executed. Review project scripts and respect approvals.\n");
        for(String file:new String[]{"AGENTS.md","README.md","CONTRIBUTING.md"})
            if(has(root,file)) plan.append("Read ").append(file).append(" for project conventions.\n");
        return plan.append(String.join("\n",steps)).toString();
    }

    private static final Pattern ANSI=Pattern.compile("\u001b\\[[0-9;]*m");
    private static final Pattern WARNING=Pattern.compile("(?i)^(w: |.*\\bwarning\\b)");
    static String diagnose(Path root,String file,String log) throws IOException {
        if(!file.isEmpty()) log=new String(read(resolve(root,file),2*MB),UTF_8);
        if(log.length()>2*MB) throw new IOException("Build log too long. Send the failing section.");
        if(log.trim().isEmpty()) throw new IOException("Provide build output or a relative build log path");
        Map<String,Integer> errors=new LinkedHashMap<>(), warnings=new LinkedHashMap<>();
        BufferedReader lines=new BufferedReader(new StringReader(log));
        int number=0;
        for(String line;(line=lines.readLine())!=null;) {
            number++;
            String s=ANSI.matcher(line.substring(0,Math.min(600,line.length()))).replaceAll("").trim();
            if(!ISSUE.matcher(s).find()) continue;
            Map<String,Integer> bucket=WARNING.matcher(s).find()?warnings:errors;
            if(bucket.size()<30) bucket.putIfAbsent(s,number);
            if(errors.size()==30) break;
        }
        StringBuilder result=new StringBuilder();
        int count=0;
        for(Map<String,Integer> group:Arrays.asList(errors,warnings))
            for(Map.Entry<String,Integer> issue:group.entrySet()) {
                if(count++>=30) break;
                result.append("Log line ").append(issue.getValue()).append(" · ").append(issue.getKey()).append('\n');
            }
        if(result.length()==0) return "No recognized diagnostics. Build success is unconfirmed.";
        if(errors.isEmpty()) result.append("Only warnings recognized. Check the exit code before claiming success.");
        return result.toString();
    }

    synchronized String memory(Path state,String action,String text) throws IOException {
        Path notes=state.resolve("notes.txt");
        String previous=Files.exists(notes)?new String(read(notes,16384),UTF_8):"";
        if(action.equals("read")) return previous.isEmpty()?"No project notes":previous;
        if(action.equals("clear")) {Files.deleteIfExists(notes);return "Project notes cleared";}
        if(!action.equals("append") || text.trim().isEmpty()) throw new IOException("Expected read, append with text, or clear");
        byte[] data=(previous+text.trim()+"\n").getBytes(UTF_8);
        if(data.length>16384) throw new IOException("Project notes exceed 16 KiB");
        Files.createDirectories(state);
        Path tmp=Files.createTempFile(state,"notes",".tmp");
        try {
            Files.write(tmp,data);
            Files.move(tmp,notes,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(tmp);}
        return "Project note saved";
    }

    private static void remove(Path dir) throws IOException {
        Files.walkFileTree(dir,new SimpleFileVisitor<Path>() {
            public FileVisitResult visitFile(Path p,BasicFileAttributes a) throws IOException {
                Files.delete(p);return FileVisitResult.CONTINUE;
            }
            public FileVisitResult postVisitDirectory(Path p,IOException error) throws IOException {
                if(error!=null) throw error;
                Files.delete(p);return FileVisitResult.CONTINUE;
            }
        });
    }

    synchronized String snapshot(Path root,Path state,String action,String id) throws IOException {
        Files.createDirectories(state);
        List<String> ids=new ArrayList<>();
        try(DirectoryStream<Path> dirs=Files.newDirectoryStream(state,"snap-*")) {
            for(Path dir:dirs) ids.add(dir.getFileName().toString());
        }
        Collections.sort(ids);
        if(action.equals("list")) return ids.isEmpty()?"No snapshots":String.join("\n",ids);
        boolean create=action.equals("create");
        if(create) {
            if(ids.size()>=5) throw new IOException("Five snapshots saved. Delete an older snapshot first");
            id="snap-"+System.currentTimeMillis();
        } else if(!ids.contains(id)) throw new IOException("Unknown snapshot ID. List saved snapshots first");
        Path saved=state.resolve(id);
        if(action.equals("delete")) {remove(saved);return "Deleted "+id;}
        if(!create && !action.equals("restore")) throw new IOException("Invalid snapshot action");
        Path source=create?root:saved;
        Path destination=create?saved:root.resolve("Recovered-"+id);
        if(Files.exists(destination,NOFOLLOW_LINKS)) throw new IOException("Destination exists. Move it before restoring again");
        Path tmp=Files.createTempDirectory(create?state:root,".copy-");
        int[] stats=new int[2];
        try {
            walk(source,(p,a)->{
                if(a.size()>8*MB || stats[0]+a.size()>32*MB)
                    throw new IOException("Snapshot exceeds 8 MiB per file or 32 MiB total. Choose a smaller directory");
                Path target=tmp.resolve(source.relativize(p));
                Files.createDirectories(target.getParent());
                byte[] bytes=read(p,Math.min(8*MB,32*MB-stats[0]));
                Files.write(target,bytes,StandardOpenOption.CREATE_NEW);
                stats[0]+=bytes.length;
                stats[1]++;
            });
            if(stats[1]==0) throw new IOException("No eligible project files");
            Files.move(tmp,destination);
        } finally {if(Files.exists(tmp,NOFOLLOW_LINKS)) remove(tmp);}
        return (create?"Saved ":"Recovered to ")+destination.getFileName()+" · "+stats[1]+" files · "+stats[0]+" bytes";
    }

    static String health(long free,long available,boolean low,String service) {
        return "OpenCode · "+service+"\nData storage · "+free/MB+" MiB free"+(free<256L*MB?" · low storage":"")
                +"\nDevice memory · "+available/MB+" MiB available"+(low?" · low memory":"");
    }
}
