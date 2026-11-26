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
        pin.cubicTo(11, 30, 3, 20, 3, 13);
        pin.cubicTo(3, -1, 23, -1, 23, 13);
        pin.cubicTo(23, 20, 15, 30, 13, 34);
        pin.close();
        paint.setColor(0xfffcfbf5);
        canvas.drawPath(pin, paint);
        paint.setColor(0xff233e31);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.4f);
        canvas.drawPath(pin, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(13, 13, 3, paint);
        return BitmapDescriptorFactory.fromBitmap(image);
    }
    static BitmapDescriptor heading(Context context) {
        float scale = context.getResources().getDisplayMetrics().density;
        Bitmap image = Bitmap.createBitmap(Math.round(36 * scale), Math.round(36 * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path tip = new Path();
        tip.moveTo(18, 1);
        tip.lineTo(12, 11);
        tip.lineTo(24, 11);
        tip.close();
        paint.setColor(0xffc7522b);
        canvas.drawPath(tip, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        paint.setColor(0xfffcfbf5);
        canvas.drawPath(tip, paint);
        return BitmapDescriptorFactory.fromBitmap(image);
    }
    private MapSymbols() {}
}
