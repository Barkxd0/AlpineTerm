package dev.aiwolfie.alpineterm;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Locale;

public final class AlpineDocuments extends DocumentsProvider {
    static final String AUTHORITY = "dev.aiwolfie.alpineterm.documents";
    private static final String HOME = "home:";
    private static final String PROJECTS = HOME + "storage/projects";
    private static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID,Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE,Root.COLUMN_SUMMARY,Root.COLUMN_ICON,Root.COLUMN_FLAGS,
            Root.COLUMN_MIME_TYPES,Root.COLUMN_AVAILABLE_BYTES};
    private static final String[] FILE_COLUMNS = {Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};

    @Override public boolean onCreate() { return true; }

    private File home() { return new File(getContext().getFilesDir(),"rootfs/root"); }
    private static boolean valid(String name) {
        return name != null && !name.isEmpty() && !".".equals(name) && !"..".equals(name)
                && name.indexOf('/') < 0 && name.indexOf(0) < 0;
    }
    private static String child(String id,String name) throws FileNotFoundException {
        if (!valid(name)) throw new FileNotFoundException("Invalid filename");
        return id + (HOME.equals(id) ? "" : "/") + name;
    }
    private static String parent(String id) {
        int slash = id.lastIndexOf('/');
        return slash < 0 ? HOME : id.substring(0,slash);
    }

    // Never follow guest symlinks. Only the known project mount has a host mapping.
    private File resolve(String id) throws FileNotFoundException {
        if (id == null || !id.startsWith(HOME) || id.endsWith("/")) throw new FileNotFoundException();
        File root = home();
        String path = id.substring(HOME.length());
        if (id.equals(PROJECTS) || id.startsWith(PROJECTS + "/")) {
            try {
                if (Files.isSymbolicLink(root.toPath()) || Files.isSymbolicLink(new File(root,"storage").toPath()))
                    throw new FileNotFoundException();
                if (!"/mnt/android-projects".equals(Files.readSymbolicLink(
                        new File(root,"storage/projects").toPath()).toString()))
                    throw new FileNotFoundException();
                root = ProjectStorage.projects(getContext());
                path = id.equals(PROJECTS) ? "" : id.substring(PROJECTS.length()+1);
            } catch (IOException ex) {
                // A user-created, ordinary storage/projects directory stays within home.
                root = home();
            }
        }
        if (root == null || !Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new FileNotFoundException("Storage unavailable");
        File f = root;
        if (!path.isEmpty()) for (String part : path.split("/",-1)) {
            if (!valid(part)) throw new FileNotFoundException();
            f = new File(f,part);
            if (Files.isSymbolicLink(f.toPath())) throw new FileNotFoundException();
        }
        if (!f.isDirectory() && !Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new FileNotFoundException();
        return f;
    }

    @Override public Cursor queryRoots(String[] projection) {
        MatrixCursor out = new MatrixCursor(projection == null ? ROOT_COLUMNS : projection);
        if (Files.isDirectory(home().toPath(), LinkOption.NOFOLLOW_LINKS)) {
            out.newRow().add(Root.COLUMN_ROOT_ID,"alpine").add(Root.COLUMN_DOCUMENT_ID,HOME)
                    .add(Root.COLUMN_TITLE,"Alpine").add(Root.COLUMN_SUMMARY,"Home folder · /root")
                    .add(Root.COLUMN_ICON,R.drawable.icon).add(Root.COLUMN_MIME_TYPES,"*/*")
                    .add(Root.COLUMN_FLAGS,Root.FLAG_LOCAL_ONLY | Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD)
                    .add(Root.COLUMN_AVAILABLE_BYTES,home().getUsableSpace());
        }
        out.setNotificationUri(getContext().getContentResolver(),DocumentsContract.buildRootsUri(AUTHORITY));
        return out;
    }

    private static String mime(File f) {
        if (f.isDirectory()) return Document.MIME_TYPE_DIR;
        String name = f.getName().toLowerCase(Locale.ROOT);
        String ext = name.substring(name.lastIndexOf('.')+1);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (type != null) return type;
        if (name.startsWith(".") || " makefile dockerfile md c h cpp hpp sh rs go toml yaml yml py js ts kt java conf ini ".contains(" "+ext+" "))
            return "text/plain";
        return "application/octet-stream";
    }

    private void row(MatrixCursor out,String id) throws FileNotFoundException {
        File f = resolve(id);
        int flags = 0;
        if (f.canWrite()) flags |= f.isDirectory() ? Document.FLAG_DIR_SUPPORTS_CREATE : Document.FLAG_SUPPORTS_WRITE;
        if (!HOME.equals(id) && !PROJECTS.equals(id) && !id.equals(HOME+"storage"))
            flags |= Document.FLAG_SUPPORTS_RENAME | Document.FLAG_SUPPORTS_DELETE;
        out.newRow().add(Document.COLUMN_DOCUMENT_ID,id)
                .add(Document.COLUMN_DISPLAY_NAME,HOME.equals(id) ? "Alpine" : PROJECTS.equals(id) ? "projects" : f.getName())
                .add(Document.COLUMN_MIME_TYPE,mime(f)).add(Document.COLUMN_FLAGS,flags)
                .add(Document.COLUMN_LAST_MODIFIED,f.lastModified())
                .add(Document.COLUMN_SIZE,f.isDirectory() ? null : f.length());
    }

    @Override public Cursor queryDocument(String id,String[] projection) throws FileNotFoundException {
        MatrixCursor out = new MatrixCursor(projection == null ? FILE_COLUMNS : projection);
        row(out,id);
        return out;
    }
    @Override public Cursor queryChildDocuments(String id,String[] projection,String order) throws FileNotFoundException {
        MatrixCursor out = new MatrixCursor(projection == null ? FILE_COLUMNS : projection);
        String[] names = resolve(id).list();
        if (names == null) throw new FileNotFoundException("Cannot list directory");
        for (String name : names) {
            try { row(out,child(id,name)); } catch (FileNotFoundException ignored) { }
        }
        out.setNotificationUri(getContext().getContentResolver(),DocumentsContract.buildChildDocumentsUri(AUTHORITY,id));
        return out;
    }

    @Override public boolean isChildDocument(String parentId,String id) {
        if (parentId == null || id == null || id.equals(parentId)
                || !id.startsWith(parentId + (HOME.equals(parentId) ? "" : "/"))) return false;
        try { resolve(id); return resolve(parentId).isDirectory(); }
        catch (FileNotFoundException e) { return false; }
    }
    private void changed(String parentId) {
        getContext().getContentResolver().notifyChange(DocumentsContract.buildChildDocumentsUri(AUTHORITY,parentId),null);
    }
    @Override public ParcelFileDescriptor openDocument(String id,String mode,CancellationSignal cancel)
            throws FileNotFoundException {
        if (cancel != null) cancel.throwIfCanceled();
        File f = resolve(id);
        if (!f.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode));
    }
    @Override public synchronized String createDocument(String dir,String type,String name) throws FileNotFoundException {
        File base = resolve(dir);
        if (!valid(name)) throw new FileNotFoundException("Invalid name");
        for (int n=0; n<1000; n++) {
            int dot = name.lastIndexOf('.');
            if (dot < 1 || Document.MIME_TYPE_DIR.equals(type)) dot = name.length();
            String next = n==0 ? name : name.substring(0,dot)+" ("+n+")"+name.substring(dot);
            String id = child(dir,next);
            File f = new File(base,next);
            if (Files.exists(f.toPath(),LinkOption.NOFOLLOW_LINKS)) continue;
            try {
                if (Document.MIME_TYPE_DIR.equals(type) ? f.mkdir() : f.createNewFile()) {
                    changed(dir);
                    return id;
                }
            } catch (IOException e) { throw new FileNotFoundException(e.getMessage()); }
            break;
        }
        throw new FileNotFoundException("Cannot create document");
    }
    private void checkMutable(String id) throws FileNotFoundException {
        if (HOME.equals(id) || PROJECTS.equals(id) || (HOME+"storage").equals(id))
            throw new FileNotFoundException("Reserved folder");
    }
    @Override public synchronized String renameDocument(String id,String name) throws FileNotFoundException {
        checkMutable(id);
        File src=resolve(id);
        String next=child(parent(id),name);
        if (next.equals(id)) return id;
        try { Files.move(src.toPath(),new File(src.getParentFile(),name).toPath()); }
        catch (IOException e) { throw new FileNotFoundException(e.getMessage()); }
        changed(parent(id));
        return next;
    }
    @Override public synchronized void deleteDocument(String id) throws FileNotFoundException {
        checkMutable(id);
        if (!resolve(id).delete()) throw new FileNotFoundException("Folder must be empty or file writable");
        changed(parent(id));
    }
}
