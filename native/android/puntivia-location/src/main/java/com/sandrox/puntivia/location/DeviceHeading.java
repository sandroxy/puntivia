package com.sandrox.puntivia.location;

import android.content.Context;
import android.hardware.GeomagneticField;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.function.Consumer;

/** True bearing of the handset's natural top edge, derived only while a provider session has a position. */
final class DeviceHeading implements SensorEventListener {
    private final SensorManager sensors;
    private final LinkedHashSet<Consumer<Double>> listeners = new LinkedHashSet<>();
    private final float[] matrix = new float[9], orientation = new float[3];
    private boolean registered;
    private Float declination;
    private Double last;

    DeviceHeading(Context context) { sensors = (SensorManager)context.getSystemService(Context.SENSOR_SERVICE); }
    Subscription observe(Consumer<Double> listener) {
        Consumer<Double> observer = listener::accept;
        listeners.add(observer);
        listen();
        observer.accept(last);
        return () -> {
            PuntiviaLocation.requireMain();
            listeners.remove(observer);
            if (listeners.isEmpty())
                stopSensor();
        };
    }
    void position(LocationFix fix) {
        if (listeners.isEmpty())
            return;
        declination =
                new GeomagneticField((float)fix.coordinate.latitude, (float)fix.coordinate.longitude,
                                     fix.details.altitudeMeters == null ? 0f : fix.details.altitudeMeters.floatValue(),
                                     fix.receivedAtMs)
                        .getDeclination();
        listen();
    }
    private void listen() {
        if (registered || sensors == null || declination == null || listeners.isEmpty())
            return;
        Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor != null)
            registered = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
    }
    private void publish(Double degrees) {
        if (java.util.Objects.equals(last, degrees))
            return;
        last = degrees;
        for (Consumer<Double> listener : new ArrayList<>(listeners))
            if (listeners.contains(listener))
                listener.accept(degrees);
    }
    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE)
            publish(null);
    }
    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!registered || declination == null || event.accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) {
            publish(null);
            return;
        }
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        SensorManager.getOrientation(matrix, orientation);
        double value = (Math.toDegrees(orientation[0]) + declination + 360) % 360;
        publish(Double.isFinite(value) ? (double)(Math.round(value) % 360) : null);
    }
    private void stopSensor() {
        if (registered)
            sensors.unregisterListener(this);
        registered = false;
        publish(null);
    }
    void stop() {
        declination = null;
        stopSensor();
    }
    void revoke() {
        stop();
        listeners.clear();
    }
}
