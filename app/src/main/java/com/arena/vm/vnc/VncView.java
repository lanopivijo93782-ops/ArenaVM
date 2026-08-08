package com.arena.vm.vnc;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Renders the VM's VNC framebuffer and translates touch gestures into VNC
 * pointer events. Tap = left click, drag = move with button held.
 */
public class VncView extends View {

    private final Paint paint = new Paint();
    private Bitmap bitmap;
    private boolean pointerDown;
    private int lastGuestX, lastGuestY;

    public interface PointerSender {
        void sendPointer(int x, int y, int buttonMask);
        void sendTap(int x, int y);
    }

    private PointerSender pointerSender;

    public VncView(Context c) { super(c); init(); }
    public VncView(Context c, AttributeSet a) { super(c, a); init(); }

    private void init() {
        setBackgroundColor(Color.BLACK);
        paint.setFilterBitmap(true);
    }

    public void setBitmap(Bitmap b) {
        bitmap = b;
        postInvalidate();
    }

    public void setPointerSender(PointerSender s) { this.pointerSender = s; }

    /** Map a screen coordinate to guest framebuffer coordinates. */
    private int[] toGuest(float sx, float sy) {
        if (bitmap == null) return new int[]{0, 0};
        int gw = bitmap.getWidth();
        int gh = bitmap.getHeight();
        int vw = getWidth();
        int vh = getHeight();
        if (vw == 0 || vh == 0) return new int[]{0, 0};
        float scale = Math.min((float) vw / gw, (float) vh / gh);
        float dw = gw * scale;
        float dh = gh * scale;
        float ox = (vw - dw) / 2f;
        float oy = (vh - dh) / 2f;
        int gx = (int) ((sx - ox) / scale);
        int gy = (int) ((sy - oy) / scale);
        gx = Math.max(0, Math.min(gw - 1, gx));
        gy = Math.max(0, Math.min(gh - 1, gy));
        return new int[]{gx, gy};
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (pointerSender == null) return true;
        int[] g = toGuest(ev.getX(), ev.getY());
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pointerDown = true;
                lastGuestX = g[0]; lastGuestY = g[1];
                pointerSender.sendPointer(g[0], g[1], 1);
                break;
            case MotionEvent.ACTION_MOVE:
                if (pointerDown) {
                    pointerSender.sendPointer(g[0], g[1], 1);
                } else {
                    pointerSender.sendPointer(g[0], g[1], 0);
                }
                break;
            case MotionEvent.ACTION_UP:
                pointerDown = false;
                if (Math.abs(g[0] - lastGuestX) <= 4 && Math.abs(g[1] - lastGuestY) <= 4) {
                    pointerSender.sendTap(g[0], g[1]);
                }
                pointerSender.sendPointer(g[0], g[1], 0);
                break;
            case MotionEvent.ACTION_CANCEL:
                pointerDown = false;
                pointerSender.sendPointer(g[0], g[1], 0);
                break;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null) return;
        int gw = bitmap.getWidth();
        int gh = bitmap.getHeight();
        int vw = getWidth();
        int vh = getHeight();
        float scale = Math.min((float) vw / gw, (float) vh / gh);
        float dw = gw * scale;
        float dh = gh * scale;
        float ox = (vw - dw) / 2f;
        float oy = (vh - dh) / 2f;
        canvas.drawRect(0, 0, vw, vh, paint); // black bars
        canvas.drawBitmap(bitmap, null, new android.graphics.RectF(ox, oy, ox + dw, oy + dh), paint);
    }
}
