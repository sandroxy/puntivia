package com.sandrox.puntivia.inspector;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** The wake belongs to the played interval. Its head stays on the seek position, even at a section cut. */
final class InspectorTrackTail {
    private static final int LENGTH = 60;
    private static final int HEIGHT = 20;
    private static final int FADE_IN = 26;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final Bitmap texture;
    private final float density;
    private final boolean dark;

    InspectorTrackTail(float density, boolean dark) {
        this.density = density;
        this.dark = dark;
        texture = texture(dark);
    }

    void draw(Canvas canvas, float start, float x, float y) {
        float span = Math.min(LENGTH*density, x - start);
        if (span <= 0) return;
        float half = HEIGHT*density/2;
        bounds.set(x - span, y - half, x + span*3/LENGTH, y + half);
        paint.setAlpha(Math.round(255*Math.min(1, span/(FADE_IN*density))));
        canvas.drawBitmap(texture, null, bounds, paint);
    }

    void drawHead(Canvas canvas, float start, float x, float y) {
        // A short wake has too little contrast for a white tip on a light surface.
        float t = dark ? 1 : Math.min(1, Math.max(0, (x - start)/(FADE_IN*density)));
        paint.setColor(Color.rgb(Math.round(186 + 69*t), Math.round(105 + 149*t), Math.round(24 + 225*t)));
        canvas.drawCircle(x, y, 1.48f*density, paint);
    }

    private static double smooth(double value) {
        double t = Math.min(1, Math.max(0, value));
        return t*t*(3 - 2*t);
    }

    // Sample at 3x when the ruler is created, never while seeking. The falloff matches iOS.
    private static Bitmap texture(boolean dark) {
        int scale = 3, width = (LENGTH + 3)*scale, height = HEIGHT*scale;
        int[] pixels = new int[width*height];
        for (int column = 0; column < width; column++) {
            double back = LENGTH - (column + 0.5)/scale;
            // On a pale rail the light opens out behind the tip, leaving the core sharp.
            double spread = dark ? 1.15 + 2.28*smooth((back + 5)/40) : 1.26 + 3.60*smooth((back + 1)/32);
            double glow = dark ? smooth((58 - back)/41) * (0.74*smooth((back + 1.6)/14))
                               : smooth((58 - back)/38) * (0.50*smooth((back + 2)/15));
            double strength = smooth((49 - back)/39);
            // Let the rail warm to gold before reaching ivory. The halo has no separate contour.
            double ivory = dark ? 1 : smooth((36 - back)/28);
            for (int row = 0; row < height; row++) {
                double y = Math.abs((row + 0.5)/scale - HEIGHT/2.);
                double radius = back < 0 ? Math.hypot(y, back) : y;
                double core = strength*smooth((1.73 - radius)/0.43);
                // Feather the wider daylight halo to zero before reaching the texture boundary.
                double falloff = dark ? 1 : smooth((HEIGHT/2. - y)/4);
                double haze = (1 - core)*glow*Math.exp(-0.5*y*y/(spread*spread))*falloff;
                double alpha = core + haze;
                if (alpha < 0.5/255) continue;
                int red = (int)Math.round((255*core + (dark ? 255 : 228)*haze)/alpha);
                int green = (int)Math.round(((191 + 63*ivory)*core + (dark ? 237 : 151)*haze)/alpha);
                int blue = (int)Math.round(((98 + 151*ivory)*core + (dark ? 205 : 63)*haze)/alpha);
                pixels[row*width + column] = Color.argb((int)Math.round(255*alpha), red, green, blue);
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }
}
