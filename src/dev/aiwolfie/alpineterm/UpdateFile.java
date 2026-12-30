package dev.aiwolfie.alpineterm;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** A read-only grant for the installer, restricted to the staged package. */
public final class UpdateFile extends ContentProvider {
    static final Uri URI=Uri.parse("content://dev.aiwolfie.alpineterm.update/AlpineTerm.apk");
    static final String MIME="application/vnd.android.package-archive";
    static File apk(Context c){return new File(c.getCacheDir(),"AlpineTerm-update.apk");}
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return URI.equals(uri)?MIME:null;}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!URI.equals(uri)||!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(apk(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] columns,String selection,String[] args,String order){
        if(!URI.equals(uri))return null;
        if(columns==null)columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(columns);
        MatrixCursor.RowBuilder row=c.newRow();
        for(String key:columns){
            if(OpenableColumns.DISPLAY_NAME.equals(key))row.add("AlpineTerm.apk");
            else if(OpenableColumns.SIZE.equals(key))row.add(apk(getContext()).length());
            else row.add(null);
        }
        return c;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] args){throw new UnsupportedOperationException();}
}
