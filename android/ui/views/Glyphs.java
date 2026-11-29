package spatch;

import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * Draws one of Spatch's geometric icons, in the layout crates/core/src/shapes.rs gives them. It needs no native code,
 * so the home-screen widget can draw the app's icons before the library is loaded.
 */
final class Glyphs {
    private static final CornerPathEffect CORNER = new CornerPathEffect(1.4f);

    /** `points` holds subpaths on a 24-unit grid: a vertex count (negative for a closed fill), then x, y pairs. */
    static void draw(Canvas canvas, Paint paint, Path path, float[] points, int color, float size) {
        canvas.save();
        canvas.scale(size / 24f, size / 24f);
        paint.setColor(color);
        paint.setStrokeWidth(2);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (int i = 0; i < points.length;) {
            int count = (int) points[i++];
            path.rewind();
            path.moveTo(points[i++], points[i++]);
            for (int j = 1; j < Math.abs(count); j++) path.lineTo(points[i++], points[i++]);
            if (count < 0) path.close();
            paint.setStyle(count < 0 ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setPathEffect(count < 0 ? CORNER : null);
            canvas.drawPath(path, paint);
        }
        paint.setPathEffect(null);
        canvas.restore();
    }
}
