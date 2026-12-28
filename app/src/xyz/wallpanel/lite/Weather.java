package xyz.wallpanel.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Weather from MET Norway (api.met.no, CC BY 4.0, free for commercial use, no API key)
 * and place search from OpenStreetMap Nominatim (ODbL), with a small SharedPreferences cache.
 */
public final class Weather {

    /**
     * Identifying User-Agent required by api.met.no and Nominatim.
     * For a public/commercial release put a real contact URL or e-mail here.
     */
    private static final String USER_AGENT = "WallPanelLite/1.5 (Android kiosk app)";

    public interface PlaceCallback {
        void onResult(Place place);
    }

    public interface WeatherCallback {
        void onResult(WeatherData data);
    }

    public static class Place {
        public String name;
        public double lat;
        public double lon;
    }

    public static class DayForecast {
        public String date; // yyyy-MM-dd (local date)
        public int code;
        public float max;
        public float min;
        public float precipMm;
    }

    public static class WeatherData {
        public float temp;
        public float feels;
        public float max;
        public float min;
        public float humidity;
        public int code;
        public long fetchedAt;
        public List<DayForecast> days = new ArrayList<>();
    }

    private Weather() {
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Place search through OpenStreetMap Nominatim (user-triggered only, manual search). */
    public static void searchPlace(final Context ctx, final String query, final PlaceCallback callback) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            Place place = null;
            try {
                String url = "https://nominatim.openstreetmap.org/search?q="
                        + URLEncoder.encode(query, "UTF-8")
                        + "&format=jsonv2&limit=1&accept-language="
                        + (Language.isEnglish(ctx) ? "en" : "it")
                        + "&addressdetails=1";
                String body = httpGet(url);
                if (body != null) {
                    JSONArray arr = new JSONArray(body);
                    if (arr.length() > 0) {
                        JSONObject r = arr.getJSONObject(0);
                        String nm = r.optString("name", "");
                        if (nm.isEmpty()) {
                            String disp = r.optString("display_name", query);
                            int comma = disp.indexOf(',');
                            nm = comma > 0 ? disp.substring(0, comma) : disp;
                        }
                        if (nm.isEmpty()) nm = query;
                        String admin = "";
                        JSONObject addr = r.optJSONObject("address");
                        if (addr != null) {
                            admin = addr.optString("state", "");
                            if (admin.isEmpty()) admin = addr.optString("region", "");
                        }
                        Place p = new Place();
                        p.name = (!admin.isEmpty() && !admin.equalsIgnoreCase(nm))
                                ? nm + ", " + admin : nm;
                        p.lat = Double.parseDouble(r.optString("lat", "NaN"));
                        p.lon = Double.parseDouble(r.optString("lon", "NaN"));
                        if (!Double.isNaN(p.lat) && !Double.isNaN(p.lon)) place = p;
                    }
                }
            } catch (Exception ignored) {
                place = null;
            }
            final Place result = place;
            new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result));
        }, "geocode").start();
    }

    /** Fetches current weather plus the next 3 days from MET Norway Locationforecast 2.0. */
    public static void fetch(final Context ctx, final double lat, final double lon,
                             final WeatherCallback callback) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            WeatherData d = null;
            try {
                // api.met.no requires coordinates truncated to max 4 decimals.
                String url = String.format(Locale.US,
                        "https://api.met.no/weatherapi/locationforecast/2.0/compact"
                                + "?lat=%.4f&lon=%.4f",
                        lat, lon);
                String body = httpGet(url);
                if (body != null) d = parseMetNorway(body);
            } catch (Exception ignored) {
                d = null;
            }
            if (d != null) saveCache(app, d);
            final WeatherData result = d;
            new Handler(Looper.getMainLooper()).post(() -> callback.onResult(result));
        }, "weather").start();
    }

    private static class DayAgg {
        String date;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        float precipMm;
        String symbol;
        String nightSymbol;
        int symbolDist = 999;
    }

    private static WeatherData parseMetNorway(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONObject props = root.optJSONObject("properties");
        if (props == null) return null;
        JSONArray ts = props.optJSONArray("timeseries");
        if (ts == null || ts.length() == 0) return null;

        JSONObject firstData = ts.getJSONObject(0).optJSONObject("data");
        if (firstData == null) return null;
        JSONObject firstInstant = firstData.optJSONObject("instant");
        JSONObject firstDetails = firstInstant != null ? firstInstant.optJSONObject("details") : null;
        if (firstDetails == null || !firstDetails.has("air_temperature")) return null;

        WeatherData w = new WeatherData();
        w.temp = (float) firstDetails.optDouble("air_temperature", 0);
        w.humidity = (float) firstDetails.optDouble("relative_humidity", 0);
        double wind = firstDetails.optDouble("wind_speed", 0);
        w.code = codeFromSymbol(symbolOf(firstData));
        w.feels = apparentTemperature(w.temp, w.humidity, wind);

        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat dayFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        Calendar cal = Calendar.getInstance();
        String todayKey = dayFmt.format(new Date());

        Map<String, DayAgg> byDay = new LinkedHashMap<>();
        for (int i = 0; i < ts.length(); i++) {
            JSONObject entry = ts.optJSONObject(i);
            if (entry == null) continue;
            String time = entry.optString("time", "");
            Date dt;
            try {
                dt = iso.parse(time);
            } catch (Exception e) {
                continue;
            }
            if (dt == null) continue;
            cal.setTime(dt);
            String key = dayFmt.format(dt);
            DayAgg agg = byDay.get(key);
            if (agg == null) {
                agg = new DayAgg();
                agg.date = key;
                byDay.put(key, agg);
            }
            JSONObject data = entry.optJSONObject("data");
            if (data == null) continue;
            JSONObject instant = data.optJSONObject("instant");
            JSONObject details = instant != null ? instant.optJSONObject("details") : null;
            if (details != null && details.has("air_temperature")) {
                float t = (float) details.optDouble("air_temperature");
                if (t < agg.min) agg.min = t;
                if (t > agg.max) agg.max = t;
            }
            JSONObject n1 = data.optJSONObject("next_1_hours");
            if (n1 != null) {
                JSONObject d1 = n1.optJSONObject("details");
                if (d1 != null) {
                    agg.precipMm += (float) d1.optDouble("precipitation_amount", 0);
                }
            }
            String sym = symbolOf(data);
            if (sym != null) {
                int hour = cal.get(Calendar.HOUR_OF_DAY);
                if (hour >= 7 && hour <= 20) {
                    int dist = Math.abs(hour - 13);
                    if (agg.symbol == null || dist < agg.symbolDist) {
                        agg.symbol = sym;
                        agg.symbolDist = dist;
                    }
                } else if (agg.nightSymbol == null) {
                    agg.nightSymbol = sym;
                }
            }
        }

        DayAgg today = byDay.get(todayKey);
        if (today != null && today.max >= today.min) {
            w.max = today.max;
            w.min = today.min;
        } else {
            w.max = w.temp;
            w.min = w.temp;
        }

        int added = 0;
        for (DayAgg agg : byDay.values()) {
            if (agg.date == null || agg.date.compareTo(todayKey) <= 0) continue;
            if (agg.max < agg.min) continue;
            DayForecast f = new DayForecast();
            f.date = agg.date;
            String sym = agg.symbol != null ? agg.symbol : agg.nightSymbol;
            f.code = codeFromSymbol(sym);
            f.max = agg.max;
            f.min = agg.min;
            f.precipMm = agg.precipMm;
            w.days.add(f);
            if (++added >= 3) break;
        }
        w.fetchedAt = System.currentTimeMillis();
        return w;
    }

    private static String symbolOf(JSONObject data) {
        if (data == null) return null;
        JSONObject next = data.optJSONObject("next_1_hours");
        if (next == null) next = data.optJSONObject("next_6_hours");
        if (next == null) next = data.optJSONObject("next_12_hours");
        if (next == null) return null;
        JSONObject summary = next.optJSONObject("summary");
        if (summary == null) return null;
        String s = summary.optString("symbol_code", "");
        return s.isEmpty() ? null : s;
    }

    /** Maps MET Norway symbol_code to the WMO codes used by conditionText/conditionEmoji. */
    private static int codeFromSymbol(String symbol) {
        if (symbol == null || symbol.isEmpty()) return 2;
        String s = symbol.toLowerCase(Locale.US);
        int us = s.indexOf('_');
        if (us > 0) s = s.substring(0, us); // strip _day / _night / _polartwilight
        if (s.contains("thunder")) return 95;
        if (s.equals("clearsky")) return 0;
        if (s.equals("fair")) return 1;
        if (s.equals("partlycloudy")) return 2;
        if (s.equals("cloudy")) return 3;
        if (s.equals("fog")) return 45;
        if (s.contains("snow")) {
            if (s.contains("showers")) return 85;
            if (s.startsWith("heavy")) return 75;
            if (s.startsWith("light")) return 71;
            return 73;
        }
        if (s.contains("sleet")) {
            if (s.contains("showers")) return 80;
            return 66;
        }
        if (s.contains("rain")) {
            if (s.contains("showers")) {
                if (s.startsWith("heavy")) return 82;
                if (s.startsWith("light")) return 80;
                return 81;
            }
            if (s.startsWith("heavy")) return 65;
            if (s.startsWith("light")) return 61;
            return 63;
        }
        return 2;
    }

    /** Australian BOM apparent temperature from temperature, humidity and wind (m/s). */
    private static float apparentTemperature(float t, float rh, double windMs) {
        double e = (rh / 100.0) * 6.105 * Math.exp(17.27 * t / (237.7 + t));
        return (float) (t + 0.33 * e - 0.70 * windMs - 4.00);
    }

    private static String serializeForecast(List<DayForecast> days) {
        if (days == null || days.isEmpty()) return "";
        try {
            JSONArray arr = new JSONArray();
            for (DayForecast f : days) {
                JSONObject o = new JSONObject();
                o.put("date", f.date);
                o.put("code", f.code);
                o.put("max", f.max);
                o.put("min", f.min);
                o.put("precip_mm", f.precipMm);
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static List<DayForecast> deserializeForecast(String json) {
        List<DayForecast> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length() && i < 3; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                DayForecast f = new DayForecast();
                f.date = o.optString("date", "");
                f.code = o.optInt("code", 0);
                f.max = (float) o.optDouble("max", 0);
                f.min = (float) o.optDouble("min", 0);
                f.precipMm = (float) o.optDouble("precip_mm", 0);
                out.add(f);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void saveCache(Context app, WeatherData d) {
        Prefs.sp(app).edit()
                .putString(Prefs.KEY_W_PROVIDER, "metno")
                .putFloat(Prefs.KEY_W_TEMP, d.temp)
                .putFloat(Prefs.KEY_W_FEELS, d.feels)
                .putFloat(Prefs.KEY_W_MAX, d.max)
                .putFloat(Prefs.KEY_W_MIN, d.min)
                .putFloat(Prefs.KEY_W_HUM, d.humidity)
                .putInt(Prefs.KEY_W_CODE, d.code)
                .putLong(Prefs.KEY_W_TIME, d.fetchedAt)
                .putString(Prefs.KEY_W_DAYS, serializeForecast(d.days))
                .apply();
    }

    public static WeatherData loadCached(Context ctx) {
        SharedPreferences sp = Prefs.sp(ctx);
        // Discard cache written by the old Open-Meteo provider.
        if (!"metno".equals(sp.getString(Prefs.KEY_W_PROVIDER, ""))) return null;
        long t = sp.getLong(Prefs.KEY_W_TIME, 0L);
        if (t <= 0L) return null;
        WeatherData d = new WeatherData();
        d.temp = sp.getFloat(Prefs.KEY_W_TEMP, 0f);
        d.feels = sp.getFloat(Prefs.KEY_W_FEELS, d.temp);
        d.max = sp.getFloat(Prefs.KEY_W_MAX, d.temp);
        d.min = sp.getFloat(Prefs.KEY_W_MIN, d.temp);
        d.humidity = sp.getFloat(Prefs.KEY_W_HUM, 0f);
        d.code = sp.getInt(Prefs.KEY_W_CODE, 0);
        d.fetchedAt = t;
        d.days = deserializeForecast(sp.getString(Prefs.KEY_W_DAYS, ""));
        return d;
    }

    public static void clearCache(Context ctx) {
        Prefs.sp(ctx).edit()
                .remove(Prefs.KEY_W_PROVIDER)
                .remove(Prefs.KEY_W_TEMP)
                .remove(Prefs.KEY_W_FEELS)
                .remove(Prefs.KEY_W_MAX)
                .remove(Prefs.KEY_W_MIN)
                .remove(Prefs.KEY_W_HUM)
                .remove(Prefs.KEY_W_CODE)
                .remove(Prefs.KEY_W_TIME)
                .remove(Prefs.KEY_W_DAYS)
                .apply();
    }

    public static String conditionText(Context ctx, int code) {
        int res;
        switch (code) {
            case 0: res = R.string.w_clear; break;
            case 1: res = R.string.w_mostly_clear; break;
            case 2: res = R.string.w_partly_cloudy; break;
            case 3: res = R.string.w_overcast; break;
            case 45:
            case 48: res = R.string.w_fog; break;
            case 51:
            case 53:
            case 55: res = R.string.w_drizzle; break;
            case 56:
            case 57: res = R.string.w_freezing_drizzle; break;
            case 61: res = R.string.w_light_rain; break;
            case 63: res = R.string.w_rain; break;
            case 65: res = R.string.w_heavy_rain; break;
            case 66:
            case 67: res = R.string.w_freezing_rain; break;
            case 71: res = R.string.w_light_snow; break;
            case 73: res = R.string.w_snow; break;
            case 75: res = R.string.w_heavy_snow; break;
            case 77: res = R.string.w_snow_grains; break;
            case 80:
            case 81:
            case 82: res = R.string.w_rain_showers; break;
            case 85:
            case 86: res = R.string.w_snow_showers; break;
            case 95: res = R.string.w_thunderstorm; break;
            case 96:
            case 99: res = R.string.w_thunderstorm_hail; break;
            default: res = R.string.w_variable; break;
        }
        return ctx.getString(res);
    }

    public static String conditionEmoji(int code) {
        switch (code) {
            case 0: return "☀️";
            case 1: return "🌤️";
            case 2: return "⛅";
            case 3: return "☁️";
            case 45:
            case 48: return "🌫️";
            case 51:
            case 53:
            case 55: return "🌦️";
            case 56:
            case 57:
            case 61:
            case 63:
            case 65:
            case 66:
            case 67: return "🌧️";
            case 71:
            case 73:
            case 75: return "❄️";
            case 77:
            case 85:
            case 86: return "🌨️";
            case 80:
            case 81:
            case 82: return "🌦️";
            case 95:
            case 96:
            case 99: return "⛈️";
            default: return "⛅";
        }
    }
}
