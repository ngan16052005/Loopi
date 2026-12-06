package com.campus.share.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;

import androidx.exifinterface.media.ExifInterface;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Shared, bounded JPEG preparation for Firebase and Cloudinary transports. */
final class ListingPhotoEncoder {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_EDGE = 1600;
    private static final long MAX_SOURCE_BYTES = 25L * 1024 * 1024;
    private static final long MAX_SOURCE_PIXELS = 120_000_000L;
    private static final int[] JPEG_QUALITIES = {88, 78, 68, 58};
    private final Context context;

    ListingPhotoEncoder(Context context) {
        this.context = context.getApplicationContext();
    }

    byte[] encode(Uri uri) throws Exception {
        try {
            return decodeAndCompress(uri);
        } catch (OutOfMemoryError tooLarge) {
            throw new EncodingFailure("Ảnh quá lớn để xử lý. Hãy chọn ảnh có kích thước nhỏ hơn.");
        }
    }

    private byte[] decodeAndCompress(Uri uri) throws Exception {
        if ("file".equals(uri.getScheme())) requirePrivateFile(uri);
        byte[] source;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw invalidImage();
            source = readBounded(input);
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(source, 0, source.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                || (long) bounds.outWidth * bounds.outHeight > MAX_SOURCE_PIXELS) throw invalidImage();

        Bitmap bitmap = null;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.Source imageSource = ImageDecoder.createSource(ByteBuffer.wrap(source));
                bitmap = ImageDecoder.decodeBitmap(imageSource, (decoder, info, ignored) -> {
                    int width = info.getSize().getWidth();
                    int height = info.getSize().getHeight();
                    float scale = Math.min(1f, MAX_EDGE / (float) Math.max(width, height));
                    decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            } else {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > MAX_EDGE * 2) {
                    options.inSampleSize *= 2;
                }
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                bitmap = BitmapFactory.decodeByteArray(source, 0, source.length, options);
                if (bitmap == null) throw invalidImage();
                Matrix orientation = orientationMatrix(source);
                if (!orientation.isIdentity()) {
                    Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), orientation, true);
                    if (rotated != bitmap) bitmap.recycle();
                    bitmap = rotated;
                }
            }
            if (bitmap == null) throw invalidImage();
            int edge = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (edge > MAX_EDGE) {
                float scale = MAX_EDGE / (float) edge;
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                        Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
                if (scaled != bitmap) bitmap.recycle();
                bitmap = scaled;
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            for (int quality : JPEG_QUALITIES) {
                output.reset();
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) throw invalidImage();
                if (output.size() <= MAX_BYTES) return output.toByteArray();
            }
            throw new EncodingFailure("Ảnh vẫn quá lớn sau khi nén. Hãy chọn ảnh khác rồi thử lại.");
        } finally {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private static Matrix orientationMatrix(byte[] source) throws IOException {
        ExifInterface exif;
        try {
            exif = new ExifInterface(new ByteArrayInputStream(source));
        } catch (IOException unsupportedMetadata) {
            // A successfully decoded image can still lack usable orientation metadata.
            return new Matrix();
        }
        int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180: matrix.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE: matrix.setRotate(90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90: matrix.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE: matrix.setRotate(-90); matrix.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270: matrix.setRotate(-90); break;
            default: break;
        }
        return matrix;
    }

    private void requirePrivateFile(Uri uri) throws IOException {
        if (uri.getPath() == null) throw invalidImage();
        File file = new File(uri.getPath()).getCanonicalFile();
        String path = file.getPath();
        String files = context.getFilesDir().getCanonicalPath() + File.separator;
        String cache = context.getCacheDir().getCanonicalPath() + File.separator;
        if (!(path.startsWith(files) || path.startsWith(cache)) || !file.isFile()
                || file.length() <= 0 || file.length() > MAX_SOURCE_BYTES) throw invalidImage();
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + (long) read > MAX_SOURCE_BYTES) {
                throw new EncodingFailure("Ảnh gốc quá lớn. Hãy chọn ảnh nhỏ hơn 25 MB.");
            }
            output.write(buffer, 0, read);
        }
        if (output.size() == 0) throw invalidImage();
        return output.toByteArray();
    }

    private static EncodingFailure invalidImage() {
        return new EncodingFailure("Ảnh sản phẩm chưa hợp lệ. Hãy chọn lại ảnh từ thư viện.");
    }

    static final class EncodingFailure extends IOException {
        EncodingFailure(String message) { super(message); }
    }
}
