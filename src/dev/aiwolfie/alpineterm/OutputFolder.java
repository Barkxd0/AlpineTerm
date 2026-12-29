package dev.aiwolfie.alpineterm;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

final class OutputFolder {
    static final String GUEST="/mnt/output";

    private static File directory(File parent,String name) {
        if(parent==null) return null;
        File child=new File(parent,name);
        try {
            if(Files.isSymbolicLink(child.toPath())) return null;
            if(!child.isDirectory() && !child.mkdir() && !child.isDirectory()) return null;
            return child.canWrite() && child.canRead() ? child : null;
        } catch(SecurityException denied) { return null; }
    }

    static File ensure(File shared,File projects) {
        File output=directory(directory(shared,"AlpineTerm"),"Output");
        return output!=null ? output : directory(projects,"Output");
    }

    static File resolve(File folder,String path) throws java.io.IOException {
        if(GUEST.equals(path)) return folder;
        if(!path.startsWith(GUEST+"/")) throw new SecurityException("Invalid output path");
        File child=new File(folder,path.substring(GUEST.length()+1));
        if(!child.getCanonicalPath().startsWith(folder.getCanonicalPath()+File.separator))
            throw new SecurityException("Path escapes output folder");
        return child;
    }

    static void bind(File folder,List<String> command) {
        if(folder==null) return;
        command.add("-b");
        command.add(folder.getAbsolutePath()+":"+GUEST);
    }
}
