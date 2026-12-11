package com.peek.wristpad;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lienzo a pantalla completa.
 * Fondo casi negro, tinta blanca y trazo grueso.
 * Al terminar cada trazo guarda solo una PNG de 320x302 recortada a la zona escrita.
 * No muestra texto, botones ni avisos.
 */
public class InkCanvasView extends View {

    private static final String TAG = "PeekPad";
    private static final int BG_COLOR = 0xFF0A0A0B;
    private static final int INK_COLOR = 0xFFFFFFFF;
    /** Espera tras el ultimo trazo antes de exportar. */
    private static final long EXPORT_DELAY_MS = 180L;
    /** Duracion maxima y minima de un toque de dos dedos. */
    private static final long TWO_FINGER_TAP_MS = 900L;
    private static final long TWO_FINGER_MIN_MS = 60L;

    private static final Paint.Style STROKE = Paint.Style.STROKE;

    private static final class Stroke {
        final Path path = new Path();
        final RectF bounds = new RectF();
        float lastX;
        float lastY;
        float lastRawX;
        float lastRawY;
        float downX;
        float downY;
        float maxDistance;
        int points;
    }

    private final List<Stroke> strokes = new ArrayList<>();
    private final RectF inkBounds = new RectF();
    private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File outputDir;

    private Stroke current;
    private float strokeWidthDp = 9f;
    private float strokeWidth = 24f;
    private int activePointerId = -1;
    private boolean multiTouch;
    private long multiDownTime;
    private float multiMove;
    private float multiLastX;
    private float multiLastY;
    private int multiMaxPointers;
    private Runnable pendingExport;

    public InkCanvasView(Context context) {
        this(context, null);
    }

    public InkCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        outputDir = context.getExternalFilesDir(null);
        inkPaint.setStyle(STROKE);
        inkPaint.setStrokeCap(Paint.Cap.ROUND);
        inkPaint.setStrokeJoin(Paint.Join.ROUND);
        inkPaint.setColor(INK_COLOR);
        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setAntiAlias(true);
        dotPaint.setColor(INK_COLOR);
        updateStrokeWidth(getResources().getDisplayMetrics().widthPixels);
        setBackgroundColor(BG_COLOR);
        setKeepScreenOn(true);
    }

    private void updateStrokeWidth(int widthPx) {
        float density = getResources().getDisplayMetrics().density;
        float minPx = strokeWidthDp * density;
        strokeWidth = Math.max(minPx, widthPx * 0.022f);
        inkPaint.setStrokeWidth(strokeWidth);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateStrokeWidth(w);
        if (oldw != 0 && (w != oldw || h != oldh)) {
            // Al girar la tablet se empieza de cero.
            clearAll();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        drawStrokes(canvas);
    }

    private void drawStrokes(Canvas canvas) {
        float dotRadius = strokeWidth / 2f;
        canvas.save();
        for (Stroke s : strokes) {
            if (s.points < 2) {
                canvas.drawCircle(s.downX, s.downY, dotRadius, dotPaint);
            } else {
                canvas.drawPath(s.path, inkPaint);
            }
        }
        if (current != null && current.points < 2) {
            canvas.drawCircle(current.downX, current.downY, dotRadius, dotPaint);
        }
        canvas.restore();
    }

    // ---------------------------------------------------------------- trazos

    private void startStroke(float x, float y) {
        Stroke s = new Stroke();
        s.path.moveTo(x, y);
        s.lastX = x;
        s.lastY = y;
        s.lastRawX = x;
        s.lastRawY = y;
        s.downX = x;
        s.downY = y;
        s.points = 1;
        s.bounds.set(x, y, x, y);
        current = s;
        strokes.add(s);
        growBounds(s.bounds);
    }

    private void addPoint(float x, float y) {
        Stroke s = current;
        if (s == null) {
            return;
        }
        float dx = x - s.lastRawX;
        float dy = y - s.lastRawY;
        float step = (float) Math.hypot(dx, dy);
        if (step < 1.5f) {
            return;
        }
        s.maxDistance = Math.max(s.maxDistance, (float) Math.hypot(x - s.downX, y - s.downY));
        s.lastRawX = x;
        s.lastRawY = y;
        // Curva suave: punto medio como destino del cuadratico.
        float mx = (s.lastX + x) / 2f;
        float my = (s.lastY + y) / 2f;
        s.path.quadTo(s.lastX, s.lastY, mx, my);
        s.lastX = x;
        s.lastY = y;
        s.points++;
        s.bounds.union(x, y);
        growBounds(s.bounds);
        invalidate();
    }

    private void endStroke() {
        if (current != null && current.points > 1) {
            current.path.lineTo(current.lastX, current.lastY);
        }
        current = null;
        invalidate();
        scheduleExport();
    }

    /** Suma al recorte la caja del trazo con su margen. */
    private void growBounds(RectF r) {
        float pad = strokeWidth / 2f + 1f;
        RectF outer = new RectF(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad);
        if (inkBounds.isEmpty()) {
            inkBounds.set(outer);
        } else {
            inkBounds.union(outer);
        }
    }

    private void recomputeBounds() {
        inkBounds.setEmpty();
        for (Stroke s : strokes) {
            growBounds(s.bounds);
        }
    }

    // --------------------------------------------------------------- gestos

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = event.getPointerId(0);
                multiTouch = event.getPointerCount() > 1;
                multiDownTime = event.getEventTime();
                multiMove = 0f;
                multiLastX = event.getX(0);
                multiLastY = event.getY(0);
                multiMaxPointers = 1;
                startStroke(event.getX(), event.getY());
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                multiTouch = true;
                multiDownTime = event.getEventTime();
                multiLastX = event.getX(0);
                multiLastY = event.getY(0);
                multiMaxPointers = Math.max(multiMaxPointers, event.getPointerCount());
                // Un dedo apoyado de paso no debe dejar un punto.
                dropStrayDot();
                break;

            case MotionEvent.ACTION_MOVE:
                if (!multiTouch) {
                    int index = event.findPointerIndex(activePointerId);
                    if (index >= 0) {
                        addPoint(event.getX(index), event.getY(index));
                    }
                } else {
                    multiMove += Math.abs(event.getX(0) - multiLastX)
                            + Math.abs(event.getY(0) - multiLastY);
                    multiLastX = event.getX(0);
                    multiLastY = event.getY(0);
                }
                break;

            case MotionEvent.ACTION_UP:
                endStroke();
                if (isClearGesture(event)) {
                    clearAll();
                }
                resetTouch();
                break;

            case MotionEvent.ACTION_CANCEL:
                endStroke();
                resetTouch();
                break;

            default:
                break;
        }
        return true;
    }

    /** Dos dedos quietos, toque corto: borrar. Si se mueve el dedo, no borra. */
    private boolean isClearGesture(MotionEvent event) {
        if (!multiTouch || multiMaxPointers > 2) {
            return false;
        }
        long duration = event.getEventTime() - multiDownTime;
        if (duration < TWO_FINGER_MIN_MS || duration > TWO_FINGER_TAP_MS) {
            return false;
        }
        float limit = 40f * getResources().getDisplayMetrics().density;
        return multiMove < limit;
    }

    private void resetTouch() {
        activePointerId = -1;
        multiTouch = false;
        current = null;
    }

    /** Quita el ultimo trazo si es solo un punto reciente (dedo de paso). */
    private void dropStrayDot() {
        if (strokes.isEmpty()) {
            return;
        }
        Stroke last = strokes.get(strokes.size() - 1);
        if (last.points <= 2 && last.maxDistance < 24f) {
            strokes.remove(strokes.size() - 1);
            current = null;
            recomputeBounds();
            invalidate();
        }
    }

    // -------------------------------------------------------------- borrado

    public void clearAll() {
        strokes.clear();
        current = null;
        inkBounds.setEmpty();
        cancelPendingExport();
        invalidate();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                File f = new File(outputDir, NoteExporter.FILE_NAME);
                if (f.exists() && f.delete()) {
                    Log.d(TAG, "clear: note.png borrada");
                }
            }
        });
    }

    // -------------------------------------------------------------- export

    private void cancelPendingExport() {
        if (pendingExport != null) {
            handler.removeCallbacks(pendingExport);
            pendingExport = null;
        }
    }

    private void scheduleExport() {
        cancelPendingExport();
        pendingExport = new Runnable() {
            @Override
            public void run() {
                pendingExport = null;
                exportNow();
            }
        };
        handler.postDelayed(pendingExport, EXPORT_DELAY_MS);
    }

    private void exportNow() {
        if (strokes.isEmpty()) {
            return;
        }
        final RectF crop = cropRect();
        if (crop.isEmpty()) {
            return;
        }
        int w = (int) Math.ceil(crop.width());
        int h = (int) Math.ceil(crop.height());
        if (w < 1 || h < 1) {
            return;
        }
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(BG_COLOR);
        canvas.translate(-crop.left, -crop.top);
        drawStrokes(canvas);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                long t0 = SystemClock.uptimeMillis();
                Bitmap out = null;
                try {
                    out = NoteExporter.fit(bitmap);
                    boolean ok = NoteExporter.save(out, outputDir);
                    long ms = SystemClock.uptimeMillis() - t0;
                    Log.d(TAG, "export " + (ok ? "ok" : "fail") + " -> " + NoteExporter.OUT_W + "x"
                            + NoteExporter.OUT_H + " en " + ms + " ms");
                } finally {
                    if (out != null && !out.isRecycled()) {
                        out.recycle();
                    }
                    if (!bitmap.isRecycled()) {
                        bitmap.recycle();
                    }
                }
            }
        });
    }

    /** Zona escrita, con margen y tamano minimo. */
    private RectF cropRect() {
        RectF r = new RectF(inkBounds);
        float pad = strokeWidth * 0.6f;
        r.inset(-pad, -pad);
        float minSize = strokeWidth * 3f;
        if (r.width() < minSize) {
            float cx = r.centerX();
            r.left = cx - minSize / 2f;
            r.right = cx + minSize / 2f;
        }
        if (r.height() < minSize) {
            float cy = r.centerY();
            r.top = cy - minSize / 2f;
            r.bottom = cy + minSize / 2f;
        }
        float left = Math.max(0f, r.left);
        float top = Math.max(0f, r.top);
        float right = Math.min(getWidth(), r.right);
        float bottom = Math.min(getHeight(), r.bottom);
        if (right <= left || bottom <= top) {
            return new RectF();
        }
        return new RectF(left, top, right, bottom);
    }
}
