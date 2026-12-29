package dev.aiwolfie.alpineterm;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** One file browser root. Guest symlinks are never resolved as Android paths. */
final class LocalFiles {
    private static final int MAX=512*1024;
    private final Path root;
    LocalFiles(File base) throws IOException {
        if(base==null)throw new IOException("Storage unavailable");
        root=base.toPath().toAbsolutePath().normalize();
        directory("");
    }
    static String join(String dir,String name) throws IOException {
        if(name==null||name.trim().isEmpty()||name.equals(".")||name.equals("..")
                ||name.contains("/")||name.indexOf(0)>=0)throw new IOException("Invalid name");
        return dir.isEmpty()?name:dir+"/"+name;
    }
    private Path resolve(String rel) throws IOException {
        Path p=root;
        if(!Files.isDirectory(p,NOFOLLOW_LINKS))throw new IOException("Folder unavailable");
        if(!rel.isEmpty())for(String part:rel.split("/",-1)){
            join("",part);
            p=p.resolve(part);
            if(Files.isSymbolicLink(p))throw new IOException("Links open only in Alpine");
        }
        return p;
    }
    Path directory(String rel) throws IOException {
        Path p=resolve(rel);
        if(!Files.isDirectory(p,NOFOLLOW_LINKS))throw new IOException("Folder unavailable");
        return p;
    }
    static final class Entry {
        final String name;
        final boolean folder;
        final long size;
        Entry(Path p,BasicFileAttributes a){
            name=p.getFileName().toString();folder=a.isDirectory();size=a.size();
        }
    }
    List<Entry> list(String rel) throws IOException {
        List<Entry> out=new ArrayList<>();
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(directory(rel))){
            for(Path p:entries){
                try{
                    BasicFileAttributes a=Files.readAttributes(p,BasicFileAttributes.class,NOFOLLOW_LINKS);
                    if(a.isDirectory()||a.isRegularFile())out.add(new Entry(p,a));
                }catch(NoSuchFileException gone){/* A shell removed it during listing. */}
            }
        }
        out.sort(Comparator.comparing((Entry e)->!e.folder).thenComparing(e->e.name,String.CASE_INSENSITIVE_ORDER));
        return out;
    }
    void create(String dir,String name,boolean folder) throws IOException {
        Path target=resolve(join(dir,name));
        if(folder)Files.createDirectory(target);else Files.createFile(target);
    }
    void rename(String dir,String old,String name) throws IOException {
        Path target=resolve(join(dir,name));
        if(Files.exists(target,NOFOLLOW_LINKS))throw new IOException("Name already exists");
        Files.move(resolve(join(dir,old)),target);
    }
    void delete(String dir,String name) throws IOException {
        Files.delete(resolve(join(dir,name))); // Only files or empty directories.
    }
    String read(String rel) throws IOException {
        Path p=resolve(rel);
        if(!Files.isRegularFile(p,NOFOLLOW_LINKS))throw new IOException("Not a regular file");
        if(Files.size(p)>MAX)throw new IOException("Editor limit is 512 KiB");
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        try(InputStream in=Files.newInputStream(p,StandardOpenOption.READ,NOFOLLOW_LINKS)){
            byte[] buf=new byte[8192];
            int n;
            while((n=in.read(buf))!=-1){
                if(raw.size()+n>MAX)throw new IOException("Editor limit is 512 KiB");
                raw.write(buf,0,n);
            }
        }
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw.toByteArray())).toString();}
        catch(CharacterCodingException e){throw new IOException("Only UTF-8 text can be edited");}
        if(text.indexOf(0)>=0)throw new IOException("Binary file");
        return text;
    }
    void save(String rel,String previous,String text) throws IOException {
        Path p=resolve(rel);
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        if(data.length>MAX)throw new IOException("Editor limit is 512 KiB");
        Path temp=Files.createTempFile(p.getParent(),".edit-",".tmp");
        try{
            try(FileOutputStream stream=new FileOutputStream(temp.toFile())){
                stream.write(data);stream.getFD().sync();
            }
            try{
                Set<PosixFilePermission> mode=Files.getPosixFilePermissions(p,NOFOLLOW_LINKS);
                if(!mode.equals(Files.getPosixFilePermissions(temp,NOFOLLOW_LINKS)))
                    Files.setPosixFilePermissions(temp,mode);
            }catch(UnsupportedOperationException unsupported){
                if(Files.isExecutable(p)&&!temp.toFile().setExecutable(true,true))
                    throw new IOException("Cannot preserve executable flag");
            }
            if(!previous.equals(read(rel)))throw new IOException("File changed in Alpine. Copy your edits before reopening.");
            Files.move(temp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }
    static long bytes(File base)throws IOException{
        final long[] size={0};
        Files.walkFileTree(base.toPath(),new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult visitFileFailed(Path p,IOException error)throws IOException{
                // PRoot creates inaccessible bind mount targets. Count readable files only.
                if(p.equals(base.toPath()))throw error;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException{
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(a.isRegularFile())size[0]+=a.size();
                return FileVisitResult.CONTINUE;
            }
        });
        return size[0];
    }
}
