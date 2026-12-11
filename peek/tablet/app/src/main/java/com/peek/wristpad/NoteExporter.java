package com.peek.wristpad;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Recorta, escala y guarda la nota como PNG de 320x302.
 * Se llama desde un hilo de trabajo, nunca desde el hilo de la interfaz.
 */
final class NoteExporter {

    static final int OUT_W = 320;
    static final int OUT_H = 302;
    static final int OUT_BG = 0xFF0A0A0B;
    static final String FILE_NAME = "note.png";

    private NoteExporter() {
    }

    /** Escala sin deformar y centra en un lienzo 320x302. */
    static Bitmap fit(Bitmap src) {
        float scale = Math.min((float) OUT_W / src.getWidth(), (float) OUT_H / src.getHeight());
        int dw = Math.max(1, Math.round(src.getWidth() * scale));
        int dh = Math.max(1, Math.round(src.getHeight() * scale));

        Bitmap cur = src;
        int cw = src.getWidth();
        int ch = src.getHeight();
        // Reduccion en dos pasos: menos perdida de trazo.
        while (cw / 2 >= dw && ch / 2 >= dh) {
            cw = Math.max(dw, cw / 2);
            ch = Math.max(dh, ch / 2);
            Bitmap half = Bitmap.createScaledBitmap(cur, cw, ch, true);
            if (cur != src) {
                cur.recycle();
            }
            cur = half;
        }

        Bitmap out = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(OUT_BG);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        canvas.drawBitmap(cur, (OUT_W - dw) / 2f, (OUT_H - dh) / 2f, paint);
        if (cur != src) {
            cur.recycle();
        }
        return out;
    }

    /** Guarda la PNG de forma atomica: primero .tmp, luego renombra. */
    static boolean save(Bitmap image, File dir) {
        if (dir == null) {
            return false;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            return false;
        }
        File target = new File(dir, FILE_NAME);
        File tmp = new File(dir, FILE_NAME + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                return false;
            }
            out.flush();
            out.getFD().sync();
            out.close();
            out = null;
            return tmp.renameTo(target);
        } catch (Exception e) {
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (tmp.exists() && !target.exists()) {
                tmp.delete();
            }
        }
    }
}
