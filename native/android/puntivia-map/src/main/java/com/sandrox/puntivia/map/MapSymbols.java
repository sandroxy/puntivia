package com.sandrox.puntivia.map;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import com.baidu.mapapi.map.BitmapDescriptor;
import com.baidu.mapapi.map.BitmapDescriptorFactory;

final class MapSymbols {
    static BitmapDescriptor selection(Context context) {
        float scale = context.getResources().getDisplayMetrics().density;
        Bitmap image = Bitmap.createBitmap(Math.round(26 * scale), Math.round(36 * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path pin = new Path();
        pin.moveTo(13, 34);
        pin.cubicTo(13, 34, 22, 22, 22, 15);
        pin.arcTo(new android.graphics.RectF(4, 6, 22, 24), 0, -180);
        pin.cubicTo(4, 22, 13, 34, 13, 34);
        pin.close();
        paint.setColor(0xfffcfbf5);
        canvas.drawPath(pin, paint);
        paint.setColor(0xff1a3028);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        canvas.drawPath(pin, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(13, 15, 3, paint);
        return BitmapDescriptorFactory.fromBitmap(image);
    }
    static BitmapDescriptor device(Context context, boolean showsHeading) {
        float scale = context.getResources().getDisplayMetrics().density;
        int side = 2 * Math.round((showsHeading ? 33 : 14) * scale);
        Bitmap image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.translate(side / 2f, side / 2f);
        canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // One anchor keeps the dot round and the pointer attached at every zoom and pitch.
        paint.setColor(0xffffffff);
        canvas.drawCircle(0, 0, 13, paint);
        paint.setColor(0xffc7522b);
        canvas.drawCircle(0, 0, 8.65f, paint);
        if (showsHeading) drawHeading(canvas, paint, scale);
        return BitmapDescriptorFactory.fromBitmap(image);
    }

    private static void drawHeading(Canvas canvas, Paint paint, float scale) {
        Path tip = new Path();
        tip.moveTo(-1.1f, -28.6f);
        tip.quadTo(0, -30.7f, 1.1f, -28.6f);
        tip.lineTo(8.7f, -14.8f);
        tip.quadTo(9.5f, -13, 7.6f, -13.6f);
        tip.lineTo(1.3f, -16.2f);
        tip.quadTo(0, -16.7f, -1.3f, -16.2f);
        tip.lineTo(-7.6f, -13.6f);
        tip.quadTo(-9.5f, -13, -8.7f, -14.8f);
        tip.close();
        paint.setColor(0xffd65b29);
        paint.setShadowLayer(2 * scale, 0, 0, 0x60352218);
        canvas.drawPath(tip, paint);
        paint.clearShadowLayer();
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setColor(0xfffffcf5);
        canvas.drawPath(tip, paint);
    }
    private MapSymbols() {}
}
