package dev.hakkan.golgollauncher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A touch-rotatable preview of the current app selection. */
public final class SphereStudioPreview extends View {
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
    private static final Comparator<Node> DEPTH_ORDER = Comparator.comparingDouble(node -> node.depth);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Node[] nodes = new Node[0];
    private float yaw = .45f;
    private float pitch = -.12f;
    private float iconScale = 1f;
    private float dragSpeed = 1f;
    private final GestureDetector gestures;
    private Shader globeShading;
    private float yawVelocity;
    private float pitchVelocity;
    private long lastFrame;

    public SphereStudioPreview(Context context, AttributeSet attributes) {
        super(context, attributes);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent down) {
                yawVelocity = 0f;
                pitchVelocity = 0f;
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent down, MotionEvent current, float dx, float dy) {
                float scale = rotationScale();
                rotate(-dx * scale, -dy * scale);
                invalidate();
                return true;
            }

            @Override
            public boolean onFling(MotionEvent down, MotionEvent up, float xVelocity, float yVelocity) {
                float scale = rotationScale();
                yawVelocity = Math.max(-9f, Math.min(9f, xVelocity * scale));
                pitchVelocity = Math.max(-6f, Math.min(6f, yVelocity * scale));
                lastFrame = SystemClock.uptimeMillis();
                postInvalidateOnAnimation();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent event) {
                return performClick();
            }
        });
    }

    void setIcons(List<Drawable> icons) {
        nodes = new Node[icons.size()];
        for (int index = 0; index < nodes.length; index++) {
            float y = 1f - (2f * index + 1f) / nodes.length;
            double angle = index * GOLDEN_ANGLE + Math.PI / 2;
            float ring = (float) Math.sqrt(1 - y * y);
            nodes[index] = new Node(icons.get(index),
                    (float) Math.cos(angle) * ring, y, (float) Math.sin(angle) * ring);
        }
        invalidate();
    }

    void setIconSize(int value) {
        iconScale = .64f + value / 140f;
        invalidate();
    }

    void setSpinSpeed(int value) {
        dragSpeed = Math.max(.25f, value / 100f);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        float radius = globeRadius();
        globeShading = radius > 0f
                ? new RadialGradient(width * .5f - radius * .35f, height * .46f - radius * .46f,
                        radius * 1.6f, new int[]{0xED504130, 0xEF2B251F, 0xFF161411},
                        new float[]{0f, .55f, 1f}, Shader.TileMode.CLAMP)
                : null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (Math.abs(yawVelocity) + Math.abs(pitchVelocity) > .025f) {
            long now = SystemClock.uptimeMillis();
            float elapsed = Math.min(.032f, (now - lastFrame) / 1000f);
            rotate(yawVelocity * elapsed, pitchVelocity * elapsed);
            float decay = (float) Math.exp(-4.5f * elapsed);
            yawVelocity *= decay;
            pitchVelocity *= decay;
            lastFrame = now;
            postInvalidateOnAnimation();
        }
        float cx = getWidth() / 2f;
        float cy = getHeight() * .46f;
        float radius = globeRadius();
        paint.setColor(0xFF28231D);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(globeShading);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setShader(null);
        paint.setColor(0x49F2CC9C);
        paint.setStrokeWidth(1.4f);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setColor(0x24F2CC9C);
        canvas.drawOval(cx - radius * .50f, cy - radius, cx + radius * .50f, cy + radius, paint);
        canvas.drawOval(cx - radius, cy - radius * .38f, cx + radius, cy + radius * .38f, paint);

        float sinY = (float) Math.sin(yaw);
        float cosY = (float) Math.cos(yaw);
        float sinP = (float) Math.sin(pitch);
        float cosP = (float) Math.cos(pitch);
        for (Node node : nodes) {
            float depth = node.z * cosY - node.x * sinY;
            node.screenX = node.x * cosY + node.z * sinY;
            node.screenY = node.y * cosP - depth * sinP;
            node.depth = node.y * sinP + depth * cosP;
        }
        Arrays.sort(nodes, DEPTH_ORDER);
        for (Node node : nodes) {
            if (node.depth <= 0f) continue;
            float perspective = .89f + .11f * node.depth;
            float px = cx + node.screenX * radius * perspective;
            float py = cy - node.screenY * radius * perspective;
            float size = radius * (.25f + .16f * node.depth) * iconScale;
            float width = size * (1f - .37f * Math.abs(node.screenX));
            float height = size * (1f - .26f * Math.abs(node.screenY));
            float alpha = Math.min(1f, node.depth / .18f);
            node.icon.setAlpha(Math.round(alpha * (198f + 57f * node.depth)));
            node.icon.setBounds(Math.round(px - width / 2f), Math.round(py - height / 2f),
                    Math.round(px + width / 2f), Math.round(py + height / 2f));
            canvas.save();
            canvas.rotate(-24f * node.screenX * node.screenY, px, py);
            node.icon.draw(canvas);
            canvas.restore();
        }
    }

    private float globeRadius() {
        return Math.min(getWidth(), getHeight()) * .40f;
    }

    private float rotationScale() {
        return 3.5f * dragSpeed / Math.max(1, getWidth());
    }

    private void rotate(float yawChange, float pitchChange) {
        yaw = (yaw + yawChange) % (float) (2 * Math.PI);
        pitch = Math.max(-1.5f, Math.min(1.5f, pitch + pitchChange));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        boolean handled = gestures.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        return handled || action != MotionEvent.ACTION_DOWN;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private static final class Node {
        final Drawable icon;
        final float x;
        final float y;
        final float z;
        float screenX;
        float screenY;
        float depth;

        Node(Drawable icon, float x, float y, float z) {
            this.icon = icon;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
