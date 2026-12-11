package org.rudy.chat.messenger;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Bundle;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;
import androidx.core.util.Consumer;

import org.osmdroid.api.IGeoPoint;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.events.MapListener;
import org.osmdroid.events.ScrollEvent;
import org.osmdroid.events.ZoomEvent;
import org.osmdroid.tileprovider.tilesource.XYTileSource;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.Projection;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Overlay;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.IMyLocationProvider;
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps on OpenStreetMap data with osmdroid: Rudy's own raster tiles (rudy.chat/tiles), no Google key or Google
 * services needed. The same surface as {@link GoogleMapsProvider}; zoom levels are on Google's scale (the views ask
 * for {@code getMaxZoomLevel() - 4} and the like), the tiles themselves go up to {@link #TILE_MAX_ZOOM}.
 */
public class OSMDroidMapsProvider implements IMapsProvider {

    public static final String TILE_URL = "https://rudy.chat/tiles/";
    public static final int TILE_MAX_ZOOM = 19;
    public static final String ATTRIBUTION = "© OpenStreetMap contributors";

    /** Google's maximum zoom, which the location screens count down from. */
    private static final float REPORTED_MAX_ZOOM = 21f;
    private static final double MIN_ZOOM = 2.0;
    private static final long DEFAULT_ANIMATION_MS = 400;
    private static final long CAMERA_IDLE_MS = 200;
    private static final double MAX_LATITUDE = 85.05112877980658;

    private static final XYTileSource TILE_SOURCE = new XYTileSource("Rudy", 0, TILE_MAX_ZOOM, 256, ".png", new String[]{TILE_URL}, ATTRIBUTION);

    private static boolean configured;

    /** osmdroid reads its configuration when a map view is made: tile cache in the app's cache, our user agent. */
    private static synchronized void configure(Context context) {
        if (configured) {
            return;
        }
        configured = true;
        try {
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            IConfigurationProvider config = Configuration.getInstance();
            config.load(app, app.getSharedPreferences("osmdroid", Context.MODE_PRIVATE));
            File base = new File(app.getCacheDir(), "osmdroid");
            config.setOsmdroidBasePath(base);
            config.setOsmdroidTileCache(new File(base, "tiles"));
            config.setTileFileSystemCacheMaxBytes(128L * 1024 * 1024);
            config.setTileFileSystemCacheTrimBytes(96L * 1024 * 1024);
            config.setUserAgentValue("RudyAndroid/" + BuildVars.BUILD_VERSION_STRING);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public void initializeMaps(Context context) {
        configure(context);
    }

    @Override
    public IMapView onCreateMapView(Context context) {
        configure(context);
        return new OSMMapView(context);
    }

    @Override
    public IMarkerOptions onCreateMarkerOptions() {
        return new OSMMarkerOptions();
    }

    @Override
    public ICircleOptions onCreateCircleOptions() {
        return new OSMCircleOptions();
    }

    @Override
    public ILatLngBoundsBuilder onCreateLatLngBoundsBuilder() {
        return new OSMLatLngBoundsBuilder();
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLng(LatLng latLng) {
        return new OSMCameraUpdate(toGeo(latLng), null, null, 0);
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLngZoom(LatLng latLng, float zoom) {
        return new OSMCameraUpdate(toGeo(latLng), (double) zoom, null, 0);
    }

    @Override
    public ICameraUpdate newCameraUpdateLatLngBounds(ILatLngBounds bounds, int padding) {
        return new OSMCameraUpdate(null, null, ((OSMLatLngBounds) bounds).bounds, padding);
    }

    @Override
    public IMapStyleOptions loadRawResourceStyle(Context context, int resId) {
        // the screens' styles are Google's JSON for night maps: here a night map is a color filter on the tiles
        return new OSMMapStyleOptions(resId != 0);
    }

    /** No maps app is needed to show a map. */
    @Override
    public String getMapsAppPackageName() {
        return null;
    }

    @Override
    public int getInstallMapsString() {
        return R.string.InstallGoogleMaps;
    }

    @Override
    public boolean supportsMapTypes() {
        return false;
    }

    private static GeoPoint toGeo(LatLng latLng) {
        return new GeoPoint(latLng.latitude, latLng.longitude);
    }

    private static LatLng toLatLng(IGeoPoint point) {
        return new LatLng(point.getLatitude(), point.getLongitude());
    }

    /** Night: lightness inverted, hues kept (invert, then a hue turn of 180°), a little darker. */
    private static ColorMatrixColorFilter createNightFilter() {
        ColorMatrix matrix = new ColorMatrix(new float[]{
            -1, 0, 0, 0, 255,
            0, -1, 0, 0, 255,
            0, 0, -1, 0, 255,
            0, 0, 0, 1, 0
        });
        // hue-rotate(180deg) as in CSS filters
        final float lr = 0.213f, lg = 0.715f, lb = 0.072f;
        final float cos = -1f;
        ColorMatrix hue = new ColorMatrix(new float[]{
            lr + cos * (1 - lr), lg - cos * lg, lb - cos * lb, 0, 0,
            lr - cos * lr, lg + cos * (1 - lg), lb - cos * lb, 0, 0,
            lr - cos * lr, lg - cos * lg, lb + cos * (1 - lb), 0, 0,
            0, 0, 0, 1, 0
        });
        matrix.postConcat(hue);
        ColorMatrix dim = new ColorMatrix();
        dim.setScale(0.85f, 0.85f, 0.9f, 1f);
        matrix.postConcat(dim);
        return new ColorMatrixColorFilter(matrix);
    }

    /** The OpenStreetMap attribution (ODbL), at the bottom of the map's padded area like Google's logo. */
    private static final class AttributionOverlay extends Overlay {
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private int paddingLeft, paddingBottom;

        AttributionOverlay() {
            textPaint.setTextSize(AndroidUtilities.dp(10));
            setNight(false);
        }

        void setNight(boolean night) {
            textPaint.setColor(night ? 0xffd0d0d0 : 0xff303030);
            backgroundPaint.setColor(night ? 0x99000000 : 0x99ffffff);
        }

        void setPadding(int left, int bottom) {
            paddingLeft = left;
            paddingBottom = bottom;
        }

        @Override
        public void draw(Canvas canvas, Projection projection) {
            projection.save(canvas, false, false);
            final int pad = AndroidUtilities.dp(3);
            final float width = textPaint.measureText(ATTRIBUTION);
            final float left = paddingLeft + AndroidUtilities.dp(6);
            final float bottom = projection.getHeight() - paddingBottom - AndroidUtilities.dp(4);
            final float top = bottom - textPaint.getTextSize() - pad * 2;
            rect.set(left, top, left + width + pad * 2, bottom);
            canvas.drawRoundRect(rect, AndroidUtilities.dp(4), AndroidUtilities.dp(4), backgroundPaint);
            canvas.drawText(ATTRIBUTION, left + pad, bottom - pad - textPaint.descent(), textPaint);
            projection.restore(canvas, false);
        }
    }

    public final static class OSMMapImpl implements IMap {
        private final OSMMapView owner;
        private final MapView mapView;
        private final AttributionOverlay attribution = new AttributionOverlay();
        private final Runnable idleRunnable = this::dispatchIdle;

        private MyLocationNewOverlay myLocationOverlay;
        private Consumer<Location> myLocationListener;
        private Runnable cameraIdleListener;
        private Runnable cameraMoveListener;
        private OnCameraMoveStartedListener cameraMoveStartedListener;
        private OnMarkerClickListener markerClickListener;
        private boolean touching, gestureMoving;
        private boolean night;
        private Runnable pendingAnimationEnd;
        private ICancelableCallback pendingAnimationCallback;
        private int paddingLeft, paddingTop, paddingRight, paddingBottom;

        private OSMMapImpl(OSMMapView owner) {
            this.owner = owner;
            this.mapView = owner.mapView;
            mapView.getOverlayManager().add(attribution);
            mapView.addMapListener(new MapListener() {
                @Override
                public boolean onScroll(ScrollEvent event) {
                    onCameraChanged();
                    return false;
                }

                @Override
                public boolean onZoom(ZoomEvent event) {
                    onCameraChanged();
                    return false;
                }
            });
        }

        private void onTouch(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touching = true;
                    gestureMoving = false;
                    cancelPendingAnimation();
                    AndroidUtilities.cancelRunOnUIThread(idleRunnable);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    touching = false;
                    if (gestureMoving) {
                        scheduleIdle();
                    }
                    break;
            }
        }

        private void onCameraChanged() {
            if (touching && !gestureMoving) {
                gestureMoving = true;
                if (cameraMoveStartedListener != null) {
                    cameraMoveStartedListener.onCameraMoveStarted(OnCameraMoveStartedListener.REASON_GESTURE);
                }
            }
            if (cameraMoveListener != null) {
                cameraMoveListener.run();
            }
            scheduleIdle();
        }

        private void scheduleIdle() {
            AndroidUtilities.cancelRunOnUIThread(idleRunnable);
            AndroidUtilities.runOnUIThread(idleRunnable, CAMERA_IDLE_MS);
        }

        private void dispatchIdle() {
            if (touching) {
                return;
            }
            gestureMoving = false;
            if (cameraIdleListener != null) {
                cameraIdleListener.run();
            }
        }

        private void onDeveloperMove() {
            if (cameraMoveStartedListener != null) {
                cameraMoveStartedListener.onCameraMoveStarted(OnCameraMoveStartedListener.REASON_DEVELOPER_ANIMATION);
            }
        }

        /** Overlays added by the screens go under the my-location dot and the attribution, which stay on top. */
        private void addOverlay(Overlay overlay) {
            List<Overlay> overlays = mapView.getOverlayManager();
            int index = overlays.size();
            while (index > 0 && (overlays.get(index - 1) == attribution || overlays.get(index - 1) == myLocationOverlay)) {
                index--;
            }
            overlays.add(index, overlay);
            mapView.invalidate();
        }

        private void removeOverlay(Overlay overlay) {
            mapView.getOverlayManager().remove(overlay);
            mapView.invalidate();
        }

        @Override
        public void setMapType(int mapType) {
            // one map style: Rudy's tiles have no satellite imagery
        }

        private double clampZoom(double zoom) {
            return Math.max(MIN_ZOOM, Math.min(TILE_MAX_ZOOM, zoom));
        }

        /** A camera animation still running is cut short by a new camera move or a touch, as with Google's. */
        private void cancelPendingAnimation() {
            if (pendingAnimationEnd != null) {
                AndroidUtilities.cancelRunOnUIThread(pendingAnimationEnd);
                pendingAnimationEnd = null;
                ICancelableCallback callback = pendingAnimationCallback;
                pendingAnimationCallback = null;
                if (callback != null) {
                    callback.onCancel();
                }
            }
        }

        private void applyCamera(ICameraUpdate update, boolean animated, long duration, ICancelableCallback callback) {
            final OSMCameraUpdate u = (OSMCameraUpdate) update;
            cancelPendingAnimation();
            onDeveloperMove();
            if (u.bounds != null) {
                if (!mapView.isLayoutOccurred() || mapView.getWidth() == 0 || mapView.getHeight() == 0) {
                    mapView.addOnFirstLayoutListener((v, left, top, right, bottom) -> mapView.zoomToBoundingBox(u.bounds, false, u.padding, TILE_MAX_ZOOM, null));
                } else {
                    mapView.zoomToBoundingBox(u.bounds, animated, u.padding, TILE_MAX_ZOOM, animated ? duration : null);
                }
            } else if (animated) {
                mapView.getController().animateTo(u.target, u.zoom == null ? null : clampZoom(u.zoom), duration);
            } else {
                if (u.zoom != null) {
                    mapView.getController().setZoom(clampZoom(u.zoom));
                }
                mapView.getController().setCenter(u.target);
            }
            if (animated) {
                pendingAnimationCallback = callback;
                pendingAnimationEnd = () -> {
                    pendingAnimationEnd = null;
                    ICancelableCallback finished = pendingAnimationCallback;
                    pendingAnimationCallback = null;
                    if (finished != null) {
                        finished.onFinish();
                    }
                };
                AndroidUtilities.runOnUIThread(pendingAnimationEnd, duration);
            } else {
                if (callback != null) {
                    callback.onFinish();
                }
                scheduleIdle();
            }
        }

        @Override
        public void animateCamera(ICameraUpdate update) {
            applyCamera(update, true, DEFAULT_ANIMATION_MS, null);
        }

        @Override
        public void animateCamera(ICameraUpdate update, ICancelableCallback callback) {
            applyCamera(update, true, DEFAULT_ANIMATION_MS, callback);
        }

        @Override
        public void animateCamera(ICameraUpdate update, int duration, ICancelableCallback callback) {
            applyCamera(update, true, duration, callback);
        }

        @Override
        public void moveCamera(ICameraUpdate update) {
            applyCamera(update, false, 0, null);
        }

        @Override
        public float getMaxZoomLevel() {
            return REPORTED_MAX_ZOOM;
        }

        @Override
        public float getMinZoomLevel() {
            return (float) MIN_ZOOM;
        }

        @SuppressLint("MissingPermission")
        @Override
        public void setMyLocationEnabled(boolean enabled) {
            try {
                if (enabled) {
                    if (myLocationOverlay == null) {
                        GpsMyLocationProvider provider = new GpsMyLocationProvider(mapView.getContext());
                        myLocationOverlay = new MyLocationNewOverlay(provider, mapView) {
                            @Override
                            public void onLocationChanged(Location location, IMyLocationProvider source) {
                                super.onLocationChanged(location, source);
                                if (location != null) {
                                    AndroidUtilities.runOnUIThread(() -> {
                                        if (myLocationListener != null) {
                                            myLocationListener.accept(location);
                                        }
                                    });
                                }
                            }
                        };
                        Bitmap dot = createMyLocationDot();
                        myLocationOverlay.setPersonIcon(dot);
                        myLocationOverlay.setDirectionIcon(dot);
                        myLocationOverlay.setPersonAnchor(0.5f, 0.5f);
                        myLocationOverlay.setDirectionAnchor(0.5f, 0.5f);
                        myLocationOverlay.setDrawAccuracyEnabled(true);
                        List<Overlay> overlays = mapView.getOverlayManager();
                        int index = overlays.indexOf(attribution);
                        overlays.add(index < 0 ? overlays.size() : index, myLocationOverlay);
                    }
                    if (!myLocationOverlay.isMyLocationEnabled()) {
                        myLocationOverlay.enableMyLocation();
                    }
                } else if (myLocationOverlay != null) {
                    myLocationOverlay.disableMyLocation();
                }
                mapView.invalidate();
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }

        private Bitmap createMyLocationDot() {
            final int size = AndroidUtilities.dp(22);
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0x33000000);
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
            paint.setColor(0xffffffff);
            canvas.drawCircle(size / 2f, size / 2f, size / 2f - AndroidUtilities.dp(1), paint);
            paint.setColor(0xff4285f4);
            canvas.drawCircle(size / 2f, size / 2f, size / 2f - AndroidUtilities.dp(4), paint);
            return bitmap;
        }

        private void stopMyLocation() {
            if (myLocationOverlay != null) {
                try {
                    myLocationOverlay.disableMyLocation();
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        }

        @Override
        public IUISettings getUiSettings() {
            return new OSMUISettings(mapView);
        }

        @Override
        public void setOnCameraIdleListener(Runnable callback) {
            cameraIdleListener = callback;
        }

        @Override
        public void setOnCameraMoveStartedListener(OnCameraMoveStartedListener onCameraMoveStartedListener) {
            cameraMoveStartedListener = onCameraMoveStartedListener;
        }

        /** The point at the centre of the padded area, where the screens put their pin. */
        @Override
        public CameraPosition getCameraPosition() {
            Projection projection = mapView.getProjection();
            IGeoPoint center = projection.fromPixels(projection.getScreenCenterX(), projection.getScreenCenterY());
            return new CameraPosition(toLatLng(center), (float) mapView.getZoomLevelDouble());
        }

        @Override
        public void setOnMapLoadedCallback(Runnable callback) {
            if (callback == null) {
                return;
            }
            if (mapView.isLayoutOccurred()) {
                AndroidUtilities.runOnUIThread(callback);
            } else {
                mapView.addOnFirstLayoutListener((v, left, top, right, bottom) -> AndroidUtilities.runOnUIThread(callback));
            }
        }

        @Override
        public IProjection getProjection() {
            return new OSMProjection(mapView.getProjection());
        }

        /** As Google's padding: the camera's target is the centre of the padded area and stays the target. */
        @Override
        public void setPadding(int left, int top, int right, int bottom) {
            if (left == paddingLeft && top == paddingTop && right == paddingRight && bottom == paddingBottom) {
                return;
            }
            paddingLeft = left;
            paddingTop = top;
            paddingRight = right;
            paddingBottom = bottom;
            final boolean keepTarget = mapView.isLayoutOccurred() && pendingAnimationEnd == null;
            final GeoPoint target = keepTarget ? toGeo(getCameraPosition().target) : null;
            mapView.setMapCenterOffset((left - right) / 2, (top - bottom) / 2);
            attribution.setPadding(left, bottom);
            if (target != null) {
                mapView.getController().setCenter(target);
            }
            mapView.invalidate();
        }

        @Override
        public void setMapStyle(IMapStyleOptions style) {
            night = style instanceof OSMMapStyleOptions && ((OSMMapStyleOptions) style).night;
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(night ? createNightFilter() : null);
            mapView.getOverlayManager().getTilesOverlay().setLoadingBackgroundColor(night ? 0xff1f2124 : 0xffe9e5dc);
            mapView.getOverlayManager().getTilesOverlay().setLoadingLineColor(night ? 0xff2a2d31 : 0xffdedad0);
            attribution.setNight(night);
            mapView.invalidate();
        }

        @Override
        public IMarker addMarker(IMarkerOptions markerOptions) {
            OSMMarkerOptions options = (OSMMarkerOptions) markerOptions;
            Marker marker = new Marker(mapView);
            marker.setInfoWindow(null);
            marker.setPanToView(false);
            if (options.position != null) {
                marker.setPosition(toGeo(options.position));
            }
            Drawable icon = options.resolveIcon(mapView.getContext());
            if (icon != null) {
                marker.setIcon(icon);
            }
            marker.setAnchor(options.anchorU, options.anchorV);
            marker.setFlat(options.flat);
            if (options.title != null) {
                marker.setTitle(options.title);
            }
            if (options.snippet != null) {
                marker.setSnippet(options.snippet);
            }
            OSMMarker abs = new OSMMarker(marker);
            marker.setOnMarkerClickListener((m, map) -> markerClickListener == null || markerClickListener.onClick(abs));
            addOverlay(marker);
            return abs;
        }

        @Override
        public void setOnMyLocationChangeListener(Consumer<Location> callback) {
            myLocationListener = callback;
        }

        @Override
        public void setOnMarkerClickListener(OnMarkerClickListener markerClickListener) {
            this.markerClickListener = markerClickListener;
        }

        @Override
        public void setOnCameraMoveListener(Runnable callback) {
            cameraMoveListener = callback;
        }

        @Override
        public ICircle addCircle(ICircleOptions circleOptions) {
            OSMCircleOptions options = (OSMCircleOptions) circleOptions;
            OSMCircle circle = new OSMCircle(options);
            addOverlay(circle.polygon);
            return circle;
        }

        public final class OSMMarker implements IMarker {
            private final Marker marker;
            private Object tag;

            private OSMMarker(Marker marker) {
                this.marker = marker;
            }

            @Override
            public Object getTag() {
                return tag;
            }

            @Override
            public void setTag(Object tag) {
                this.tag = tag;
            }

            @Override
            public LatLng getPosition() {
                return toLatLng(marker.getPosition());
            }

            @Override
            public void setPosition(LatLng latLng) {
                marker.setPosition(toGeo(latLng));
                mapView.invalidate();
            }

            @Override
            public void setRotation(float rotation) {
                marker.setRotation(rotation);
                mapView.invalidate();
            }

            @Override
            public void setIcon(Bitmap bitmap) {
                marker.setIcon(new BitmapDrawable(mapView.getResources(), bitmap));
                mapView.invalidate();
            }

            @Override
            public void setIcon(int resId) {
                Drawable drawable = ContextCompat.getDrawable(mapView.getContext(), resId);
                if (drawable != null) {
                    marker.setIcon(drawable);
                    mapView.invalidate();
                }
            }

            @Override
            public void remove() {
                removeOverlay(marker);
            }
        }

        public final class OSMCircle implements ICircle {
            private final Polygon polygon = new Polygon();
            private GeoPoint center;
            private double radius;

            private OSMCircle(OSMCircleOptions options) {
                center = options.center != null ? toGeo(options.center) : new GeoPoint(0.0, 0.0);
                radius = options.radius;
                polygon.setFillColor(options.fillColor);
                polygon.setStrokeColor(options.strokeColor);
                polygon.setStrokeWidth(options.strokeWidth);
                if (options.pattern != null) {
                    polygon.getOutlinePaint().setPathEffect(options.pattern);
                }
                polygon.setOnClickListener((p, map, point) -> false);
                updatePoints();
            }

            private void updatePoints() {
                polygon.setPoints(Polygon.pointsAsCircle(center, Math.max(radius, 0.1)));
                mapView.invalidate();
            }

            @Override
            public void setStrokeColor(int color) {
                polygon.setStrokeColor(color);
                mapView.invalidate();
            }

            @Override
            public void setFillColor(int color) {
                polygon.setFillColor(color);
                mapView.invalidate();
            }

            @Override
            public void setRadius(double radius) {
                this.radius = radius;
                updatePoints();
            }

            @Override
            public double getRadius() {
                return radius;
            }

            @Override
            public void setCenter(LatLng latLng) {
                center = toGeo(latLng);
                updatePoints();
            }

            @Override
            public void remove() {
                removeOverlay(polygon);
            }
        }
    }

    public final static class OSMProjection implements IProjection {
        private final Projection projection;

        private OSMProjection(Projection projection) {
            this.projection = projection;
        }

        @Override
        public Point toScreenLocation(LatLng latLng) {
            return projection.toPixels(toGeo(latLng), null);
        }
    }

    public final static class OSMUISettings implements IUISettings {
        private final MapView mapView;

        private OSMUISettings(MapView mapView) {
            this.mapView = mapView;
        }

        @Override
        public void setZoomControlsEnabled(boolean enabled) {
            mapView.getZoomController().setVisibility(enabled ? CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT : CustomZoomButtonsController.Visibility.NEVER);
        }

        @Override
        public void setMyLocationButtonEnabled(boolean enabled) {
            // the screens draw their own button
        }

        @Override
        public void setCompassEnabled(boolean enabled) {
            // the map does not rotate
        }
    }

    public final static class OSMCircleOptions implements ICircleOptions {
        private LatLng center;
        private double radius;
        private int strokeColor = 0xff000000;
        private int fillColor;
        private int strokeWidth = 10;
        private DashPathEffect pattern;

        @Override
        public ICircleOptions center(LatLng latLng) {
            center = latLng;
            return this;
        }

        @Override
        public ICircleOptions radius(double radius) {
            this.radius = radius;
            return this;
        }

        @Override
        public ICircleOptions strokeColor(int color) {
            strokeColor = color;
            return this;
        }

        @Override
        public ICircleOptions fillColor(int color) {
            fillColor = color;
            return this;
        }

        @Override
        public ICircleOptions strokePattern(List<PatternItem> patternItems) {
            ArrayList<Float> intervals = new ArrayList<>();
            for (PatternItem item : patternItems) {
                if (item instanceof PatternItem.Dash) {
                    if (intervals.size() % 2 == 1) {
                        intervals.add(0f);
                    }
                    intervals.add((float) ((PatternItem.Dash) item).length);
                } else if (item instanceof PatternItem.Gap) {
                    if (intervals.size() % 2 == 0) {
                        intervals.add(0f);
                    }
                    intervals.add((float) ((PatternItem.Gap) item).length);
                }
            }
            if (intervals.size() % 2 == 1) {
                intervals.add(0f);
            }
            if (intervals.size() >= 2) {
                float[] array = new float[intervals.size()];
                for (int i = 0; i < array.length; i++) {
                    array[i] = intervals.get(i);
                }
                pattern = new DashPathEffect(array, 0);
            } else {
                pattern = null;
            }
            return this;
        }

        @Override
        public ICircleOptions strokeWidth(int width) {
            strokeWidth = width;
            return this;
        }
    }

    public final static class OSMMarkerOptions implements IMarkerOptions {
        private LatLng position;
        private Bitmap iconBitmap;
        private int iconRes;
        private float anchorU = 0.5f, anchorV = 1f;
        private String title, snippet;
        private boolean flat;

        private Drawable resolveIcon(Context context) {
            if (iconBitmap != null) {
                return new BitmapDrawable(context.getResources(), iconBitmap);
            }
            if (iconRes != 0) {
                return ContextCompat.getDrawable(context, iconRes);
            }
            return null;
        }

        @Override
        public IMarkerOptions position(LatLng latLng) {
            position = latLng;
            return this;
        }

        @Override
        public IMarkerOptions icon(Bitmap bitmap) {
            iconBitmap = bitmap;
            iconRes = 0;
            return this;
        }

        @Override
        public IMarkerOptions icon(int resId) {
            iconRes = resId;
            iconBitmap = null;
            return this;
        }

        @Override
        public IMarkerOptions anchor(float lat, float lng) {
            anchorU = lat;
            anchorV = lng;
            return this;
        }

        @Override
        public IMarkerOptions title(String title) {
            this.title = title;
            return this;
        }

        @Override
        public IMarkerOptions snippet(String snippet) {
            this.snippet = snippet;
            return this;
        }

        @Override
        public IMarkerOptions flat(boolean flat) {
            this.flat = flat;
            return this;
        }
    }

    public final static class OSMLatLngBoundsBuilder implements ILatLngBoundsBuilder {
        private final ArrayList<GeoPoint> points = new ArrayList<>();

        @Override
        public ILatLngBoundsBuilder include(LatLng latLng) {
            points.add(toGeo(latLng));
            return this;
        }

        @Override
        public ILatLngBounds build() {
            return new OSMLatLngBounds(BoundingBox.fromGeoPoints(points));
        }
    }

    public final static class OSMLatLngBounds implements ILatLngBounds {
        private final BoundingBox bounds;

        private OSMLatLngBounds(BoundingBox bounds) {
            this.bounds = bounds;
        }

        @Override
        public LatLng getCenter() {
            return toLatLng(bounds.getCenterWithDateLine());
        }
    }

    public final static class OSMMapView implements IMapView {
        private final MapView mapView;
        private OSMMapImpl map;
        private ITouchInterceptor dispatchInterceptor;
        private ITouchInterceptor interceptInterceptor;
        private Runnable onLayoutListener;
        private Runnable onDrawListener;
        private boolean destroyed;

        private OSMMapView(Context context) {
            mapView = new MapView(context) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent ev) {
                    if (dispatchInterceptor != null) {
                        return dispatchInterceptor.onInterceptTouchEvent(ev, this::dispatchToMap);
                    }
                    return dispatchToMap(ev);
                }

                /**
                 * The map has no child views to intercept from: the screens' intercept hooks (the pin lifting on
                 * a drag, the address fetched on release) see every event here, before the map handles it.
                 */
                private boolean dispatchToMap(MotionEvent ev) {
                    if (map != null) {
                        map.onTouch(ev);
                    }
                    if (interceptInterceptor != null) {
                        interceptInterceptor.onInterceptTouchEvent(ev, e -> false);
                    }
                    return super.dispatchTouchEvent(ev);
                }

                @Override
                protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    super.onLayout(changed, left, top, right, bottom);
                    if (onLayoutListener != null) {
                        onLayoutListener.run();
                    }
                }

                @Override
                protected void dispatchDraw(Canvas canvas) {
                    super.dispatchDraw(canvas);
                    if (onDrawListener != null) {
                        onDrawListener.run();
                    }
                }
            };
            mapView.setTileSource(TILE_SOURCE);
            mapView.setTilesScaledToDpi(true);
            mapView.setMultiTouchControls(true);
            mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
            mapView.setMinZoomLevel(MIN_ZOOM);
            mapView.setMaxZoomLevel((double) TILE_MAX_ZOOM);
            mapView.setHorizontalMapRepetitionEnabled(true);
            mapView.setVerticalMapRepetitionEnabled(false);
            mapView.setScrollableAreaLimitLatitude(MAX_LATITUDE, -MAX_LATITUDE, 0);
            mapView.getController().setZoom(MIN_ZOOM + 1);
            // the screens destroy the map themselves
            mapView.setDestroyMode(false);
        }

        @Override
        public View getView() {
            return mapView;
        }

        @Override
        public void getMapAsync(Consumer<IMap> callback) {
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) {
                    return;
                }
                if (map == null) {
                    map = new OSMMapImpl(this);
                }
                callback.accept(map);
            });
        }

        @Override
        public void onResume() {
            mapView.onResume();
        }

        @Override
        public void onPause() {
            mapView.onPause();
        }

        @Override
        public void onCreate(Bundle savedInstance) {
            // nothing to load ahead: the screens may call this off the UI thread
        }

        @Override
        public void onDestroy() {
            destroyed = true;
            if (map != null) {
                map.stopMyLocation();
                if (map.pendingAnimationEnd != null) {
                    AndroidUtilities.cancelRunOnUIThread(map.pendingAnimationEnd);
                    map.pendingAnimationEnd = null;
                }
                AndroidUtilities.cancelRunOnUIThread(map.idleRunnable);
            }
            mapView.onDetach();
        }

        @Override
        public void onLowMemory() {
        }

        @Override
        public void setOnDispatchTouchEventInterceptor(ITouchInterceptor touchInterceptor) {
            dispatchInterceptor = touchInterceptor;
        }

        @Override
        public void setOnInterceptTouchEventInterceptor(ITouchInterceptor touchInterceptor) {
            interceptInterceptor = touchInterceptor;
        }

        @Override
        public void setOnLayoutListener(Runnable callback) {
            onLayoutListener = callback;
        }

        @Override
        public void setOnDrawListener(Runnable callback) {
            onDrawListener = callback;
        }
    }

    public final static class OSMCameraUpdate implements ICameraUpdate {
        private final GeoPoint target;
        private final Double zoom;
        private final BoundingBox bounds;
        private final int padding;

        private OSMCameraUpdate(GeoPoint target, Double zoom, BoundingBox bounds, int padding) {
            this.target = target;
            this.zoom = zoom;
            this.bounds = bounds;
            this.padding = padding;
        }
    }

    public final static class OSMMapStyleOptions implements IMapStyleOptions {
        private final boolean night;

        private OSMMapStyleOptions(boolean night) {
            this.night = night;
        }
    }
}
