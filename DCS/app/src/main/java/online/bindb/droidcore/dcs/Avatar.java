package online.bindb.droidcore.dcs;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Crop and shrink a chosen picture on the phone, which also drops its metadata. */
final class Avatar {
    private static final int SIZE = 128, LIMIT = 11000;
    private Avatar() {}

    static String encode(ContentResolver resolver, Uri uri) throws IOException {
        Bitmap source = decode(resolver, uri);
        if (source == null) throw new IOException("Not a picture");
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.LTGRAY);
        int side = Math.min(source.getWidth(), source.getHeight()), left = (source.getWidth() - side) / 2, top = (source.getHeight() - side) / 2;
        canvas.drawBitmap(source, new Rect(left, top, left + side, top + side), new Rect(0, 0, SIZE, SIZE), new Paint(Paint.FILTER_BITMAP_FLAG));
        for (int quality = 85; quality >= 25; quality -= 15) {
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, quality, jpeg);
            if (jpeg.size() <= LIMIT) return Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP);
        }
        throw new IOException("Picture too detailed");
    }
    private static Bitmap decode(ContentResolver resolver, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, src) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetSampleSize(Math.max(1, Math.min(info.getSize().getWidth(), info.getSize().getHeight()) / (SIZE * 2)));
        });
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) { BitmapFactory.decodeStream(in, null, options); }
        options.inSampleSize = Math.max(1, Math.min(options.outWidth, options.outHeight) / (SIZE * 2));
        options.inJustDecodeBounds = false;
        try (InputStream in = resolver.openInputStream(uri)) { return BitmapFactory.decodeStream(in, null, options); }
    }
}
