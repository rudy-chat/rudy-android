package org.rudy.chat.messenger;

import android.location.Address;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Addresses without Google: Rudy's Photon geocoder (OpenStreetMap data) in place of Android's {@code Geocoder},
 * whose backend is Google's. The answers are made into {@link Address} objects the way Google's geocoder fills them,
 * so the address strings are built by the same code as before.
 * <p>
 * Search: {@code https://rudy.chat/geo/api?q=&lat=&lon=&lang=&limit=}, reverse: {@code https://rudy.chat/geo/reverse?lat=&lon=&lang=};
 * both answer a GeoJSON FeatureCollection with Photon's properties. Called off the UI thread; a network error gives
 * an empty list.
 */
public final class RudyGeocoder {

    public static final String BASE_URL = "https://rudy.chat/geo/";

    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;
    private static final LruCache<String, List<Address>> cache = new LruCache<>(128);

    private RudyGeocoder() {
    }

    /** The geocoder's languages: Persian, otherwise English. */
    public static String language(Locale locale) {
        if (locale != null && ("fa".equals(locale.getLanguage()) || "per".equals(locale.getISO3Language()))) {
            return "fa";
        }
        return "en";
    }

    /** As {@code Geocoder.getFromLocation(lat, lon, 1)}: the address at a point, cached per point (about 1 m) and language. */
    public static List<Address> getFromLocation(double lat, double lon, Locale locale) {
        final String lang = language(locale);
        final String key = String.format(Locale.US, "r|%.5f|%.5f|%s", lat, lon, lang);
        final List<Address> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        final String url = String.format(Locale.US, "%sreverse?lat=%.6f&lon=%.6f&lang=%s", BASE_URL, lat, lon, lang);
        final List<Address> result = request(url, locale, 1);
        if (result != null) {
            cache.put(key, result);
            return result;
        }
        return Collections.emptyList();
    }

    /** As {@code Geocoder.getFromLocationName(query, limit)}, nearer results first around {@code near} when given. */
    public static List<Address> getFromLocationName(String query, int limit, Locale locale, android.location.Location near) {
        if (TextUtils.isEmpty(query) || TextUtils.isEmpty(query.trim())) {
            return Collections.emptyList();
        }
        final String lang = language(locale);
        final StringBuilder url = new StringBuilder(BASE_URL).append("api?q=");
        try {
            url.append(URLEncoder.encode(query.trim(), "UTF-8"));
        } catch (Exception e) {
            return Collections.emptyList();
        }
        String nearKey = "";
        if (near != null) {
            // rounded to ~1 km: nearby searches share the cache
            url.append(String.format(Locale.US, "&lat=%.2f&lon=%.2f", near.getLatitude(), near.getLongitude()));
            nearKey = String.format(Locale.US, "%.2f|%.2f", near.getLatitude(), near.getLongitude());
        }
        url.append("&lang=").append(lang).append("&limit=").append(limit);
        final String key = "s|" + lang + "|" + limit + "|" + nearKey + "|" + query.trim();
        final List<Address> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        final List<Address> result = request(url.toString(), locale, limit);
        if (result != null) {
            cache.put(key, result);
            return result;
        }
        return Collections.emptyList();
    }

    /** null on a network or format error (not cached). */
    private static List<Address> request(String url, Locale locale, int limit) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", "RudyAndroid/" + BuildVars.BUILD_VERSION_STRING);
            connection.setRequestProperty("Accept", "application/json");
            final int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                FileLog.d("geocoder: HTTP " + code);
                return null;
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                final byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    if (out.size() > MAX_RESPONSE_BYTES) {
                        return null;
                    }
                }
            }
            return parse(new JSONObject(out.toString("UTF-8")), locale, limit);
        } catch (Exception e) {
            FileLog.e(e, false);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static List<Address> parse(JSONObject collection, Locale locale, int limit) throws Exception {
        final JSONArray features = collection.optJSONArray("features");
        if (features == null) {
            return Collections.emptyList();
        }
        final ArrayList<Address> addresses = new ArrayList<>();
        for (int i = 0; i < features.length() && addresses.size() < limit; i++) {
            final JSONObject feature = features.optJSONObject(i);
            if (feature == null) {
                continue;
            }
            final JSONObject geometry = feature.optJSONObject("geometry");
            final JSONArray coordinates = geometry != null ? geometry.optJSONArray("coordinates") : null;
            final JSONObject properties = feature.optJSONObject("properties");
            if (coordinates == null || coordinates.length() < 2 || properties == null) {
                continue;
            }
            addresses.add(toAddress(properties, coordinates.getDouble(1), coordinates.getDouble(0), locale));
        }
        return Collections.unmodifiableList(addresses);
    }

    /**
     * Photon's properties as Google's geocoder fills an Address: house number = sub-thoroughfare, street =
     * thoroughfare, district = sub-locality, city = locality, county = sub-admin area, state = admin area.
     * A feature that is itself a street, a city and so on fills that field with its name.
     */
    private static Address toAddress(JSONObject p, double lat, double lon, Locale locale) {
        final Address address = new Address(locale != null ? locale : Locale.US);
        address.setLatitude(lat);
        address.setLongitude(lon);

        final String name = str(p, "name");
        final String type = str(p, "type");
        final String osmKey = str(p, "osm_key");
        final String osmValue = str(p, "osm_value");
        String street = str(p, "street");
        String district = str(p, "district");
        if (district == null) {
            district = str(p, "locality");
        }
        String city = str(p, "city");
        String county = str(p, "county");
        String state = str(p, "state");
        String country = str(p, "country");

        if (name != null && type != null) {
            switch (type) {
                case "street":
                    if (street == null) street = name;
                    break;
                case "locality":
                case "district":
                    if (district == null) district = name;
                    break;
                case "city":
                    if (city == null) city = name;
                    break;
                case "county":
                    if (county == null) county = name;
                    break;
                case "state":
                    if (state == null) state = name;
                    break;
                case "country":
                    if (country == null) country = name;
                    break;
            }
        }
        if (street == null && name != null && "highway".equals(osmKey)) {
            street = name;
        }

        final String houseNumber = str(p, "housenumber");
        address.setSubThoroughfare(houseNumber);
        address.setThoroughfare(street);
        address.setSubLocality(district);
        address.setLocality(city);
        address.setSubAdminArea(county);
        address.setAdminArea(state);
        address.setCountryName(country);
        final String countryCode = str(p, "countrycode");
        address.setCountryCode(countryCode != null ? countryCode.toUpperCase(Locale.US) : null);
        address.setPostalCode(str(p, "postcode"));
        address.setFeatureName(name != null ? name : houseNumber);

        // a named place (a shop, a school...) rather than a part of an address
        final boolean place = name != null && !TextUtils.equals(name, street) && !TextUtils.equals(name, district)
            && !TextUtils.equals(name, city) && !TextUtils.equals(name, county) && !TextUtils.equals(name, state)
            && !TextUtils.equals(name, country) && !"place".equals(osmKey) && !"boundary".equals(osmKey) && !"highway".equals(osmKey);

        final ArrayList<String> line = new ArrayList<>();
        if (place) {
            line.add(name);
        }
        if (street != null) {
            line.add(houseNumber != null ? street + " " + houseNumber : street);
        }
        addDistinct(line, district);
        addDistinct(line, city);
        addDistinct(line, state);
        addDistinct(line, country);
        if (!line.isEmpty()) {
            address.setAddressLine(0, TextUtils.join(", ", line));
        }

        final Bundle extras = new Bundle();
        extras.putString("osm_key", osmKey);
        extras.putString("osm_value", osmValue);
        extras.putString("type", type);
        extras.putBoolean("place", place);
        address.setExtras(extras);
        return address;
    }

    /** A named place (a shop, a school...) found by a search, not a street or a city. */
    public static boolean isPlace(Address address) {
        final Bundle extras = address != null ? address.getExtras() : null;
        return extras != null && extras.getBoolean("place", false);
    }

    private static void addDistinct(ArrayList<String> list, String value) {
        if (value != null && !list.contains(value)) {
            list.add(value);
        }
    }

    private static String str(JSONObject object, String key) {
        if (object.isNull(key)) {
            return null;
        }
        final String value = object.optString(key, null);
        return TextUtils.isEmpty(value) ? null : value.trim();
    }
}
