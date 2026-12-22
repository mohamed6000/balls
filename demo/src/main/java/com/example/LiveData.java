package com.example;

import static org.lwjgl.opengl.GL11.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static com.example.MathHelper.*;

enum LiveDataMode {
    DASHBOARD,
    BARS,
    SURFACE,
    HEATMAP,
}

public class LiveData {
    private Window window;
    private Renderer r;
    private LiveDataMode live_data_mode;
    private Font font;
    private ParticleEmitter emitter;
    private Camera camera;
    private long last_data_id;

    private float player[];
    private float player_velocity[];
    private float player_friction;
    private float player_speed;

    AtomicReference<List<LiveDataRow>> latest_data;

    public LiveData(Window window, Renderer r, Font font, ParticleEmitter emitter, Camera camera) throws Exception {
        this.window = window;
        this.r = r;
        this.font = font;
        this.emitter = emitter;
        this.camera = camera;

        player = new float[]{0, 0, 0};
        player_velocity = new float[]{0, 0, 0};
        player_friction = 0.25f;
        player_speed    = 20.0f;

        camera.UpdateParams(-89, 89, 1, 45, 3.2f);
        player[0] = 0;
        player[1] = 1.5f;
        player[2] = 0;
        camera.SetTarget(player);

        live_data_mode = LiveDataMode.DASHBOARD;
        last_data_id = Long.MIN_VALUE;

        Map<String, String> env = LoadEnvFile(".env");
        String project_url = env.get("SUPABASE_URL");
        String anon_key = env.get("SUPABASE_ANON_KEY");

        if (project_url == null || anon_key == null) {
            throw new IllegalStateException("Missing SUPABASE_URL or SUPABASE_ANON_KEY in .env or environment.");
        }

        String end_point = project_url + "/rest/v1/live_data?select=id,created_at,temp,humidity,pressure&order=id.asc";
        long poll_interval_ms = 2000;

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        HttpRequest request = HttpRequest.newBuilder(URI.create(end_point))
                                .header("apikey", anon_key)
                                .header("Authorization", "Bearer " + anon_key)
                                .header("Accept", "Application/json")
                                .GET()
                                .build();

        latest_data = new AtomicReference<>(List.of());

        Thread fetcher_thread = new Thread(() -> {
            while (true) {
                try {
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        latest_data.set(ParseLiveDataRows(response.body()));
                    } else {
                        System.out.println("HTTP " + response.statusCode() + ": " + response.body());
                    }
                } catch (Exception e) {
                    System.out.println("Failed to fetch data: " + e.getMessage());
                }

                try {
                    Thread.sleep(poll_interval_ms);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        fetcher_thread.setDaemon(true); // Do not prevent the JVM from exiting when main program finishes.
        fetcher_thread.start(); // Start fetching in the background.
    }

    public void ResetState() {
        player_friction = 0.25f;
        player_speed    = 20.0f;

        camera.UpdateParams(-89, 89, 1, 45, 3.2f);
        player[0] = 0;
        player[1] = 1.5f;
        player[2] = 0;
        camera.SetTarget(player);

        live_data_mode = LiveDataMode.DASHBOARD;
    }

    static Map<String, String> LoadEnvFile(String filename) throws IOException {
        Map<String, String> env = new HashMap<>();
        Path path = Path.of(filename);
        if (!Files.exists(path)) {
            return env;
        }

        List<String> lines = Files.readAllLines(path);
        for (String raw_line : lines) {
            String line = raw_line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;

            int eq = line.indexOf('=');
            if (eq <= 0) continue;

            String key   = line.substring(0, eq).trim();
            String value = line.substring(eq+1).trim();

            if (value.length() >= 2 &&
                    ((value.startsWith("\"") && value.endsWith("\"")) ||
                    (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1);
            }

            env.put(key, value);
        }

        return env;
    }

    public static final class LiveDataRow {
        public final long id;
        public final Instant created_at;
        public final double temp;
        public final double humidity;
        public final double pressure;

        public LiveDataRow(long id, Instant created_at, double temp, double humidity, double pressure) {
            this.id         = id;
            this.created_at = created_at;
            this.temp       = temp;
            this.humidity   = humidity;
            this.pressure   = pressure;
        }
    }

    private static final Pattern OBJECT_PATTERN = Pattern.compile("\\{[^{}]*\\}");
    private static final Pattern CREATED_AT_PATTERN = Pattern.compile("\"created_at\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(-?\\d+)");
    private static final Pattern TEMP_PATTERN = Pattern.compile("\"temp\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern HUMIDITY_PATTERN = Pattern.compile("\"humidity\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");
    private static final Pattern PRESSURE_PATTERN = Pattern.compile("\"pressure\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)");

    private static List<LiveDataRow> ParseLiveDataRows(String json) {
        List<LiveDataRow> rows = new ArrayList<>();
        Matcher object_matcher = OBJECT_PATTERN.matcher(json);

        while (object_matcher.find()) {
            String obj = object_matcher.group();
            Matcher id_matcher = ID_PATTERN.matcher(obj);
            Matcher created_at_matcher = CREATED_AT_PATTERN.matcher(obj);
            Matcher temp_matcher = TEMP_PATTERN.matcher(obj);
            Matcher humidity_matcher = HUMIDITY_PATTERN.matcher(obj);
            Matcher pressure_matcher = PRESSURE_PATTERN.matcher(obj);

            if (id_matcher.find() && created_at_matcher.find() && 
                temp_matcher.find() && humidity_matcher.find() && 
                pressure_matcher.find()) {
                long id = Long.parseLong(id_matcher.group(1));
                Instant created_at = OffsetDateTime.parse(created_at_matcher.group(1)).toInstant();
                double temp     = Double.parseDouble(temp_matcher.group(1));
                double humidity = Double.parseDouble(humidity_matcher.group(1));
                double pressure = Double.parseDouble(pressure_matcher.group(1));
                rows.add(new LiveDataRow(id, created_at, temp, humidity, pressure));
            }
        }
        return rows;
    }

    public void Update(float dt, boolean enable_camera_control) {
        if (enable_camera_control) {
            float input_vector[] = {0, 0, 0};
            // Determine the movement vector.
            if (window.IsButtonDown(Button.MOVE_UP)) {
                input_vector[2] = -1;
            }
            if (window.IsButtonDown(Button.MOVE_DOWN)) {
                input_vector[2] = 1;
            }
            if (window.IsButtonDown(Button.MOVE_LEFT)) {
                input_vector[0] = -1;
            }
            if (window.IsButtonDown(Button.MOVE_RIGHT)) {
                input_vector[0] = 1;
            }
            
            float input_length = Length3(input_vector);
            if (input_length != 0) {
                input_vector[0] /= input_length;
                input_vector[2] /= input_length;
            }

            camera.SetTarget(player);

            // Apply acceleration to velocity.
            player_velocity[0] += input_vector[0] * player_speed * dt;
            player_velocity[2] += input_vector[2] * player_speed * dt;

            // Apply friction to velocity.
            player_velocity[0] *= (float)Math.pow(player_friction, dt);
            player_velocity[2] *= (float)Math.pow(player_friction, dt);

            float delta_px = player_velocity[0] * dt;
            float delta_pz = player_velocity[2] * dt;

            player[0] += delta_px;
            player[2] += delta_pz;
        } else {
            int delta = live_data_mode.ordinal();
            if (window.IsButtonPressed(Button.MOVE_LEFT)) {
                delta -= 1;
            } else if (window.IsButtonPressed(Button.MOVE_RIGHT)) {
                delta += 1;
            }
            delta = Math.max(0, Math.min(LiveDataMode.values().length-1, delta));
            live_data_mode = LiveDataMode.values()[delta];
        }

        // Particles.
        List<LiveDataRow> particle_rows = latest_data.get();
        if (!particle_rows.isEmpty()) {
            LiveDataRow latest = particle_rows.get(particle_rows.size()-1);
            if (last_data_id == Long.MIN_VALUE) {
                last_data_id = latest.id;
            } else if (latest.id > last_data_id) {
                float x, y, z;
                if (live_data_mode == LiveDataMode.DASHBOARD) {
                    float n = (float)(Normalize(latest.temp,     TEMP_MIN,     TEMP_MAX) +
                                      Normalize(latest.humidity, HUMIDITY_MIN, HUMIDITY_MAX) +
                                      Normalize(latest.pressure, PRESSURE_MIN, PRESSURE_MAX)) / 3.0f;
                    x = 4.05f;
                    y = -0.78f + n*1.9f;
                    z = 0.055f;
                } else {
                    int visible = Math.min(24, particle_rows.size());
                    float step = 7.0f / (live_data_mode == LiveDataMode.SURFACE ? Math.max(1, visible-1) : visible);
                    x = live_data_mode == LiveDataMode.SURFACE ? 3.5f : -3.5f + (visible-0.5f)*step;
                    y = (GetMetricHeight(latest, 0) + GetMetricHeight(latest, 1) + GetMetricHeight(latest, 2)) / 3;
                    z = 0;
                }
                emitter.SpawnBurst(x, y, z, 40, 2.98f, 1, 6, 0.3f, 2,0.8f,0.2f);
                last_data_id = latest.id;
            }
        }
    }

    private static final double TEMP_MIN = -20.0;
    private static final double TEMP_MAX = 50.0;
    private static final double HUMIDITY_MIN = 0.0;
    private static final double HUMIDITY_MAX = 100.0;
    private static final double PRESSURE_MIN = 900.0;
    private static final double PRESSURE_MAX = 1100.0;

    private float GetMetricHeight(LiveDataRow row, int metric) {
        double value, min, max;
        float normalized;
        if (metric == 0) {
            // Temp.
            value = row.temp;
            min = TEMP_MIN;
            max = TEMP_MAX;
        } else if (metric == 1) {
            // Humidity.
            value = row.humidity;
            min = HUMIDITY_MIN;
            max = HUMIDITY_MAX;
        } else {
            // Pressure.
            value = row.pressure;
            min = PRESSURE_MIN;
            max = PRESSURE_MAX;
        }
        normalized = Normalize(value, min, max);
        return 0.22f + normalized * 2.45f;
    }

    private void DrawDashboard(List<LiveDataRow> all_rows) {
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glDisable(GL_CULL_FACE);
        glDisable(GL_DEPTH_TEST);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        glColor4f(0.025f, 0.045f, 0.075f, 1);
        glBegin(GL_QUADS);
        glVertex3f(-4.8f, -1.65f, -0.1f);
        glVertex3f( 4.8f, -1.65f, -0.1f);
        glVertex3f( 4.8f,  4.25f, -0.1f);
        glVertex3f(-4.8f,  4.25f, -0.1f);
        glEnd();

        glColor4f(0.065f, 0.125f, 0.19f, 1);
        glBegin(GL_QUADS);
        glVertex3f(-4.8f, 3.45f, -0.04f);
        glVertex3f( 4.8f, 3.45f, -0.04f);
        glVertex3f( 4.8f, 4.25f, -0.04f);
        glVertex3f(-4.8f, 4.25f, -0.04f);
        glEnd();

        glEnable(GL_TEXTURE_2D);
        font.PrepareText3D("LIVE SENSOR DASHBOARD", 0.48f);
        glPushMatrix();
        glTranslatef(-4.42f, 3.81f, 0.02f);
        font.DrawPreparedQuads(1.15f, 1.25f, 1.4f, 1);
        glPopMatrix();

        font.PrepareText3D("REAL TIME ENVIRONMENT MONITOR", 0.19f);
        glPushMatrix();
        glTranslatef(-4.4f, 3.51f, 0.02f);
        font.DrawPreparedQuads(0.45f, 0.75f, 0.92f, 1);
        glPopMatrix();

        int count = all_rows.size();
        LiveDataRow latest = all_rows.get(count-1);
        String timestamp = latest.created_at == null ? "TIME UNAVAILABLE" :
                DateTimeFormatter.ofPattern("dd MMM yyyy  HH:mm:ss").withZone(ZoneId.systemDefault()).format(latest.created_at);

        float card_left[]  = {-4.45f, -1.48f, 1.49f};
        float card_right[] = {-1.6f, 1.37f, 4.34f};
        float card_colors[][] = {
            {1.75f, 0.42f, 0.08f},
            {0.1f,  1.55f, 1.85f},
            {1.35f, 0.18f, 1.75f},
        };
        String metric_names[] = {"TEMPERATURE", "HUMIDITY", "PRESSURE"};
        String metric_values[] = {
            String.format("%.1f", latest.temp),
            String.format("%.1f", latest.humidity),
            String.format("%.1f", latest.pressure)
        };
        String metric_units[] = {"DEG C", "PERCENT", "hPa"};

        for (int index = 0; index < 3; index++) {
            glDisable(GL_TEXTURE_2D);

            glColor4f(0.075f, 0.145f, 0.205f, 1);
            glBegin(GL_QUADS);
            glVertex3f(card_left[index],  2.02f, -0.01f);
            glVertex3f(card_right[index], 2.02f, -0.01f);
            glVertex3f(card_right[index], 3.28f, -0.01f);
            glVertex3f(card_left[index],  3.28f, -0.01f);
            glEnd();

            glColor4f(card_colors[index][0], card_colors[index][1], card_colors[index][2], 1);
            glBegin(GL_QUADS);
            glVertex3f(card_left[index], 2.02f, 0.015f);
            glVertex3f(card_left[index] + 0.055f, 2.02f, 0.015f);
            glVertex3f(card_left[index] + 0.055f, 3.28f, 0.015f);
            glVertex3f(card_left[index], 3.28f, 0.015f);
            glEnd();

            glEnable(GL_TEXTURE_2D);

            font.PrepareText3D(metric_names[index], 0.19f);
            glPushMatrix();
            glTranslatef(card_left[index] + 0.2f, 2.98f, 0.06f);
            font.DrawPreparedQuads(0.7f, 0.78f, 0.88f, 1);
            glPopMatrix();

            font.PrepareText3D(metric_values[index], 0.57f);
            glPushMatrix();
            glTranslatef(card_left[index] + 0.2f, 2.36f, 0.06f);
            font.DrawPreparedQuads(1.35f, 1.4f, 1.5f, 1);
            glPopMatrix();

            font.PrepareText3D(metric_units[index], 0.17f);
            glPushMatrix();
            glTranslatef(card_left[index] + 0.2f, 2.13f, 0.06f);
            font.DrawPreparedQuads(card_colors[index][0], card_colors[index][1], card_colors[index][2], 1);
            glPopMatrix();
        }

        glDisable(GL_TEXTURE_2D);
        glColor4f(0.055f, 0.095f, 0.15f, 1);
        glBegin(GL_QUADS);
        glVertex3f(-4.45f, -1.32f, -0.01f);
        glVertex3f( 4.34f, -1.32f, -0.01f);
        glVertex3f( 4.34f,  1.78f, -0.01f);
        glVertex3f(-4.45f,  1.78f, -0.01f);
        glEnd();
        glEnable(GL_TEXTURE_2D);

        font.PrepareText3D("RECENT SENSOR HISTORY", 0.22f);
        glPushMatrix();
        glTranslatef(-4.2f, 1.43f, 0.04f);
        font.DrawPreparedQuads(0.85f, 0.92f, 1, 1);
        glPopMatrix();

        font.PrepareText3D("LATEST #" + latest.id + "   " + timestamp, 0.15f);
        glPushMatrix();
        glTranslatef(-4.20f, -1.1f, 0.04f);
        font.DrawPreparedQuads(0.55f, 0.68f, 0.78f, 1);
        glPopMatrix();

        // Draw 2d grid.
        int visible = Math.min(60, count);
        int first = count - visible;
        float plot_left = -4.15f, plot_right = 4.05f;
        float plot_bottom = -0.78f, plot_top = 1.12f;
        glDisable(GL_TEXTURE_2D);
        glLineWidth(1);
        glColor4f(0.34f, 0.46f, 0.6f, 0.55f);
        glBegin(GL_LINES);
        for (int index = 0; index <= 4; index++) {
            float y = plot_bottom + (plot_top - plot_bottom) * index / 4.0f;
            glVertex3f(plot_left, y, 0.025f);
            glVertex3f(plot_right, y, 0.025f);
        }
        for (int index = 0; index <= 10; index++) {
            float x = plot_left + (plot_right - plot_left) * index / 10.0f;
            glVertex3f(x, plot_bottom, 0.025f);
            glVertex3f(x, plot_top, 0.025f);
        }
        glEnd();

        // Draw history graph.
        float history_colors[][] = {
            {1.85f, 0.3f,  0.03f},
            {0.05f, 1.75f, 1.9f},
            {1.65f, 0.08f, 1.85f},
        };
        glLineWidth(3.2f);
        for (int series = 0; series < 3; series++) {
            glColor4f(history_colors[series][0],history_colors[series][1],history_colors[series][2],1);
            glBegin(GL_LINE_STRIP);
            for (int index = 0; index < visible; index++) {
                LiveDataRow row = all_rows.get(first+index);
                double normalized;
                if (series == 0)
                    normalized = Normalize(row.temp, TEMP_MIN, TEMP_MAX);
                else if (series == 1)
                    normalized = Normalize(row.humidity, HUMIDITY_MIN, HUMIDITY_MAX);
                else
                    normalized = Normalize(row.pressure, PRESSURE_MIN, PRESSURE_MAX);
                float x = visible <= 1 ? plot_left : plot_left + (plot_right-plot_left) * index / (visible-1.0f);
                float y = plot_bottom + (plot_top-plot_bottom) * (float)normalized;
                glVertex3f(x, y, 0.055f + series * 0.002f);
            }
            glEnd();
        }
        glPointSize(7);
        glEnable(GL_POINT_SMOOTH);
        for (int series = 0; series < 3; series++) {
            glColor4f(history_colors[series][0],history_colors[series][1],history_colors[series][2],1);
            glBegin(GL_POINTS);
            for (int index = 0; index < visible; index++) {
                LiveDataRow row = all_rows.get(first+index);
                double normalized;
                if (series == 0)
                    normalized = Normalize(row.temp, TEMP_MIN, TEMP_MAX);
                else if (series == 1)
                    normalized = Normalize(row.humidity, HUMIDITY_MIN, HUMIDITY_MAX);
                else
                    normalized = Normalize(row.pressure, PRESSURE_MIN, PRESSURE_MAX);
                float x = visible <= 1 ? plot_left : plot_left + (plot_right-plot_left) * index / (visible-1.0f);
                float y = plot_bottom + (plot_top-plot_bottom) * (float)normalized;
                glVertex3f(x, y, 0.055f + series * 0.002f);
            }
            glEnd();
        }
        glDisable(GL_POINT_SMOOTH);
        glEnable(GL_TEXTURE_2D);

        // Draw legend.
        font.PrepareText3D("TEMP", 0.17f);
        glPushMatrix();
        glTranslatef(1.35f, 1.42f, 0.06f);
        font.DrawPreparedQuads(1.85f, 0.3f, 0.03f, 1);
        glPopMatrix();

        font.PrepareText3D("HUMIDITY", 0.17f);
        glPushMatrix();
        glTranslatef(2.1f, 1.42f, 0.06f);
        font.DrawPreparedQuads(0.05f, 1.75f, 1.9f, 1);
        glPopMatrix();

        font.PrepareText3D("PRESSURE", 0.17f);
        glPushMatrix();
        glTranslatef(3.25f, 1.42f, 0.06f);
        font.DrawPreparedQuads(1.65f, 0.08f, 1.85f, 1);
        glPopMatrix();

        font.PrepareText3D("LEFT/RIGHT: CHANGE VIEW", 0.15f);
        glPushMatrix();
        glTranslatef(2.2f, -1.48f, 0.04f);
        font.DrawPreparedQuads(0.55f, 0.68f, 0.78f, 1);
        glPopMatrix();

        glDisable(GL_BLEND);
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_LIGHTING);
    }

    private void Draw3DFrame() {
        glLineWidth(1);
        glColor4f(0.3f, 0.43f, 0.56f, 0.34f);
        glBegin(GL_LINES);
        for (int index = 0; index <= 12; index++) {
            float x = -3.6f + index * 0.6f;
            glVertex3f(x, 0.08f, -1.8f);
            glVertex3f(x, 0.08f,  1.8f);
            float z = -1.8f + index * 0.3f;
            glVertex3f(-3.6f, 0.08f, z);
            glVertex3f( 3.6f, 0.08f, z);
        }
        for (int index = 1; index <= 4; index++) {
            float y = index * 0.6f;
            // Back grid lines.
            glVertex3f(-3.6f, y, -1.8f);
            glVertex3f( 3.6f, y, -1.8f);
            // Left grid lines.
            glVertex3f(-3.6f, y, -1.8f);
            glVertex3f(-3.6f, y,  1.8f);
        }
        glEnd();

        // Graph lanes.
        float lane_z[] = {-1.25f, 0.0f, 1.25f};
        float lane_colors[][] = {
            {1.8f,  0.42f, 0.16f},
            {0.12f, 1.55f, 1.35f},
            {1.15f, 0.35f, 1.8f}
        };
        for (int index = 0; index < 3; index++) {
            float z = lane_z[index];
            r.DrawBlock(-3.65f, 0.075f, z-0.43f, 3.65f, 0.105f, z+0.43f,
                        0.075f + lane_colors[index][0]*0.035f,
                        0.09f  + lane_colors[index][1]*0.035f,
                        0.13f  + lane_colors[index][2]*0.035f, 1);
        }

        // 3D Axes.
        glLineWidth(2.2f);
        glBegin(GL_LINES);
        glColor4f(1.8f,0.42f,0.16f,1);
        glVertex3f(-3.7f, 0.08f, -1.8f);
        glVertex3f( 3.7f, 0.08f, -1.8f);

        glColor4f(0.25f,1.65f,0.75f,1);
        glVertex3f(-3.7f, 0.08f, -1.8f);
        glVertex3f(-3.7f, 2.85f, -1.8f);

        glColor4f(0.3f,0.75f,2,1);
        glVertex3f(-3.7f, 0.08f, -1.8f);
        glVertex3f(-3.7f, 0.08f,  1.8f);
        glEnd();

        // Labels.
        glEnable(GL_TEXTURE_2D);
        glDisable(GL_DEPTH_TEST);
        String[] names = {"TEMPERATURE  C", "HUMIDITY  %", "PRESSURE  hPa"};
        float[] label_z = {-1.25f, 0.0f, 1.25f};
        float[][] colors = {
            {1.8f,  0.48f, 0.25f},
            {0.25f, 1.95f, 0.82f},
            {0.72f, 0.48f, 1.8f}
        };
        for (int index = 0; index < 3; index++) {
            float w = font.PrepareText3D(names[index], 0.19f);
            glPushMatrix();
            glTranslatef(-3.55f, 2.94f, label_z[index]-w*0.5f);
            font.DrawPreparedQuads(colors[index][0],colors[index][1],colors[index][2],1);
            glPopMatrix();
        }
    }

    private void Draw3DTitle(String title, List<LiveDataRow> data) {
        float w = font.PrepareText3D(title, 0.27f);
        glPushMatrix();
        glTranslatef(-w*0.5f, 3.48f, 0);
        font.DrawPreparedQuads(0.88f,0.94f,1,1);
        glPopMatrix();
        String subtitle = "LAST " + data.size() + " SAMPLES    (LEFT/RIGHT: SWITCH GRAPH MODE)";
        float sw = font.PrepareText3D(subtitle, 0.13f);
        glPushMatrix();
        glTranslatef(-sw*0.5f, 3.18f, 0);
        font.DrawPreparedQuads(0.48f,0.63f,0.76f,1);
        glPopMatrix();
    }

    private List<LiveDataRow> GetVisibleGraphRows(List<LiveDataRow> rows) {
        int visible = Math.min(24, rows.size());
        return rows.subList(rows.size()-visible, rows.size());
    }

    private void DrawBarGraph(List<LiveDataRow> all_rows) {
        List<LiveDataRow> rows = GetVisibleGraphRows(all_rows);
        int count = rows.size();
        
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        Draw3DFrame();

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_TEXTURE_2D);

        Draw3DTitle("BARS", rows);

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_LIGHTING);

        float step = 7.0f / count;
        float bar_width = Math.min(0.19f, step * 0.24f);
        float lane_z[] = {-1.25f, 0, 1.25f};
        float colors[][] = {
            {1.8f,  0.42f, 0.16f},
            {0.12f, 1.55f, 1.35f},
            {1.15f, 0.35f, 1.8f}
        };
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        for (int index = 0; index < count; index++) {
            float x = -3.5f + (index+0.5f)*step;
            for (int metric = 0; metric < 3; metric++) {
                float h = GetMetricHeight(rows.get(index), metric);
                float z = lane_z[metric];
                float shade = index == count-1 ? 1.0f : 0.78f;
                r.DrawBlock(x-bar_width,0.11f,z-0.25f,x+bar_width,h,z+0.25f,
                            colors[metric][0]*shade,colors[metric][1]*shade,colors[metric][2]*shade,0.96f);
            }
        }
        glDisable(GL_BLEND);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_LIGHTING);
    }

    private void DrawSurfaceGraph(List<LiveDataRow> all_rows) {
        List<LiveDataRow> rows = GetVisibleGraphRows(all_rows);
        int count = rows.size();

        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        Draw3DFrame();

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_TEXTURE_2D);

        Draw3DTitle("3D SURFACES", rows);

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_LIGHTING);

        float step = 7.0f / Math.max(1,count-1);
        float lane_z[] = {-1.25f,0,1.25f};
        float colors[][] = {
            {1.7f,  0.38f, 0.12f},
            {0.08f, 1.45f, 1.2f},
            {1.1f,  0.28f, 1.7f}
        };
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        for (int metric = 0; metric < 3; metric++) {
            float z = lane_z[metric];
            glBegin(GL_QUADS);
            for (int index = 0; index < count-1; index++) {
                float x0 = -3.5f + index*step;
                float x1 = x0+step;
                float y0 = GetMetricHeight(rows.get(index), metric);
                float y1 = GetMetricHeight(rows.get(index+1), metric);
                float alpha = (index == (count-2)) ? 0.88f : 0.66f;
                glColor4f(colors[metric][0],colors[metric][1],colors[metric][2],alpha);
                glVertex3f(x0,0.11f,z-0.38f);
                glVertex3f(x1,0.11f,z-0.38f);
                glVertex3f(x1,y1,z-0.38f);
                glVertex3f(x0,y0,z-0.38f);
                glVertex3f(x0,0.11f,z+0.38f);
                glVertex3f(x1,0.11f,z+0.38f);
                glVertex3f(x1,y1,z+0.38f);
                glVertex3f(x0,y0,z+0.38f);
                glVertex3f(x0,y0,z-0.38f);
                glVertex3f(x1,y1,z-0.38f);
                glVertex3f(x1,y1,z+0.38f);
                glVertex3f(x0,y0,z+0.38f);
            }
            glEnd();

            r.DrawBlock(-3.5f,0.105f,z-0.4f,3.5f,0.14f,z+0.4f,
                        colors[metric][0]*0.10f,colors[metric][1]*0.10f,colors[metric][2]*0.10f,0.9f);
        }
        glDisable(GL_BLEND);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_LIGHTING);
    }

    private void DrawHeatmapGraph(List<LiveDataRow> all_rows) {
        List<LiveDataRow> rows = GetVisibleGraphRows(all_rows);
        int count = rows.size();
        
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        Draw3DFrame();

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_TEXTURE_2D);

        Draw3DTitle("3D HEATMAP", rows);

        glEnable(GL_DEPTH_TEST);
        glEnable(GL_LIGHTING);

        float step = 7.0f / count;
        float tile_width = step*0.43f;
        float lane_z[] = {-1.25f,0,1.25f};
        float colors[][] = {
            {1.0f,  0.25f, 0.08f},
            {0.08f, 0.95f, 0.82f},
            {0.65f, 0.25f, 1}
        };
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        for (int index = 0; index < count; index++) {
            float x = -3.5f + (index+0.5f)*step;
            for (int metric = 0; metric < 3; metric++) {
                float n = (GetMetricHeight(rows.get(index), metric)-0.22f)/2.45f;
                float k = 0.2f;
                float b = k * 0.4f;
                float intensity = k + n*(1-k);
                float z = lane_z[metric];
                float red   = b + colors[metric][0]*intensity;
                float green = b + colors[metric][1]*intensity;
                float blue  = b + colors[metric][2]*intensity;
                float h = 0.14f + n*0.72f;
                r.DrawBlock(x-tile_width,0.12f,z-0.38f,x+tile_width,0.12f+h,z+0.38f,
                            red,green,blue,0.98f);
            }
        }
        glDisable(GL_BLEND);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_LIGHTING);
    }

    public void Render() {
        List<LiveDataRow> current_data = latest_data.get();
        int count = current_data.size();
        if (count <= 0) {
            glDisable(GL_LIGHTING);
            glEnable(GL_TEXTURE_2D);
            float k = 1.6f;
            float wait_width = font.PrepareText3D("Waiting for data...", 0.65f);
            glPushMatrix();
            glTranslatef(-wait_width*0.5f, 0, 0);
            font.DrawPreparedQuads(k,k,k,k);
            glPopMatrix();
            glEnable(GL_LIGHTING);
            return;
        }

        switch (live_data_mode) {
            case LiveDataMode.DASHBOARD:
                DrawDashboard(current_data);
            break;
                
            case LiveDataMode.BARS:
                DrawBarGraph(current_data);
            break;

            case LiveDataMode.SURFACE:
                DrawSurfaceGraph(current_data);
            break;

            case LiveDataMode.HEATMAP:
                DrawHeatmapGraph(current_data);
            break;
        }
    }
}
