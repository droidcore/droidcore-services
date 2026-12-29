package online.bindb.droidcore.dcs;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Only the verified public update APK is available via a one-file read grant. */
public final class UpdateFileProvider extends ContentProvider {
    static final Uri URI=Uri.parse("content://online.bindb.droidcore.dcs.update/verified-dcs-update.apk");
    @Override public boolean onCreate(){return true;}
    private File valid(Uri uri)throws FileNotFoundException {if(!URI.equals(uri))throw new FileNotFoundException();File f=new File(new File(getContext().getCacheDir(),"verified-update"),UpdateClient.APK);if(!f.isFile())throw new FileNotFoundException();return f;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException {if(!"r".equals(mode))throw new FileNotFoundException();return ParcelFileDescriptor.open(valid(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
    @Override public String getType(Uri uri){return URI.equals(uri)?"application/vnd.android.package-archive":null;}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){try{File f=valid(uri);MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE});c.addRow(new Object[]{UpdateClient.APK,f.length()});return c;}catch(FileNotFoundException e){return null;}}
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] a){throw new UnsupportedOperationException();}
}
