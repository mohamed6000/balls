package com.example;

import static org.lwjgl.opengl.GL11.*;
import java.io.File;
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

import org.lwjgl.glfw.GLFW;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static com.example.MathHelper.*;

enum ProgramState {
    GAME,
    LIVE_DATA,
}

enum LiveDataMode {
    DASHBOARD,
    BARS,
    SURFACE,
    HEATMAP,
}

public class Game {
    private Window window;
    private Renderer r;
    private BloomPass bloom;
    private ProgramState program_state;
    private LiveDataMode live_data_mode;
    private Font font;
    private boolean enable_camera_control;

    private int render_target_width;
    private int render_target_height;

    private int level_width;
    private int level_height;
    private int[] level_data;

    private int tex_container;
    private int tex_container2;
    private int tex_earth;
    private int tex_grass;
    private int tex_particle;
    private int texture_ids[];

    private float goal[];
    private float shadow_matrix[];
    private LightSource light0;
    private Material default_material;
    private Material goal_material;

    private float camera_rotation[];
    private float camera_forward[];
    private float camera_right[];
    private float camera_up[];
    private float camera_target[];
    private float camera_angle_min;
    private float camera_angle_max;
    private float camera_radius_min;
    private float camera_radius_max;
    private float camera_radius;

    private float player[];
    private float player_velocity[];
    private float player_friction;
    private float player_speed;
    private float rotation_axis[];
    private float player_orientation[];
    private float ball_radius;

    private String level_directory_name;
    private File levels_directory;
    private String[] level_files;
    private int level_index;
    private Level level;
    private String level_path;

    private float goal_time_wait;
    private boolean current_goal_reached;

    private ParticleEmitter emitter;
    private long last_data_id;

    public Game() throws Exception {
        window = new Window(1280, 800, "Live Sensor Dashboard");
        r = new Renderer();
        bloom = new BloomPass(1280, 800);
        program_state = ProgramState.LIVE_DATA;
        live_data_mode = LiveDataMode.DASHBOARD;

        font = new Font("C:/windows/fonts/arial.ttf", 128);

        tex_container  = r.CreateTexture("assets/textures/container.jpg", true, true);
        tex_container2 = r.CreateTexture("assets/textures/container2.png", true, true);
        tex_earth      = r.CreateTexture("assets/textures/earth.png", true, true);
        tex_grass      = r.CreateTexture("assets/textures/texGrass.png", true, true);
        tex_particle   = r.CreateTexture("assets/textures/particle.png", true, true);

        texture_ids = new int[]{
            tex_container,
            tex_container2,
            tex_earth,
            tex_grass,
            tex_particle,
        };

        goal = new float[]{0, 0, 0};
        light0 = new LightSource(4, 10, 7);
        default_material = new Material();
        default_material.SetSpecular(0,0,0,1);
        default_material.SetShininess(0);
        goal_material = new Material();
        {
            goal_material.SetDiffuse(0.7f,0,0,1);
            goal_material.SetEmissive(0.7f,0,0,1);
            goal_material.SetShininess(128);
        }

        player = new float[]{0, 0, 0};
        player_orientation = new float[]{0, 0, 0, 1};
        ball_radius = 0.28f;

        camera_rotation  = new float[]{0, 0};
        camera_forward   = new float[]{0, 0, 0};
        camera_right     = new float[]{0, 0, 0};
        camera_up        = new float[]{0, 0, 0};

        shadow_matrix = new float[16];

        emitter = new ParticleEmitter();
        last_data_id = Long.MIN_VALUE;

        player_velocity = new float[]{0, 0, 0};
        player_friction = 0.25f;
        player_speed = 20.0f;
        rotation_axis = new float[]{0, 0, 0};

        level_directory_name = "assets/levels";
        levels_directory = new File(level_directory_name);
        level_files = levels_directory.list();
        level_index = 0;

        goal_time_wait = 0;
        current_goal_reached = false;

        if (level_files.length == 0) {
            throw new Exception("No level was found");
        } 

        // Level.
        level = new Level();
        level_path = level_directory_name + "/" + level_files[level_index];
        if (!level.LoadFromFile(level_path, texture_ids)) {
            throw new Exception("Failed to load level " + level_path);
        }

        level_width  = level.getWidth();
        level_height = level.getHeight();
        level_data   = level.getMap();

        player[0] = level.GetPlayerStartX();
        player[2] = level.GetPlayerStartZ();
        goal[0]   = level.GetGoalX();
        goal[2]   = level.GetGoalZ();

        camera_target = new float[]{0,0,0};
        if (program_state == ProgramState.GAME) {
            camera_angle_min = -80;
            camera_angle_max = 80;
            camera_radius_min = 3;
            camera_radius_max = 18;
            camera_radius = 7;
        } else {
            camera_angle_min = -89;
            camera_angle_max = 89;
            camera_radius_min = 1;
            camera_radius_max = 45;
            camera_radius = 3.2f;

            player[0] = 0;
            player[1] = 1.5f;
            player[2] = 0;
            camera_target[0] = player[0];
            camera_target[1] = player[1];
            camera_target[2] = player[2];
        }
        enable_camera_control = false;
    }

    private void DrawScene(float red, float g, float b, float a, boolean shadow_pass) {
        // Draw stage tiles.
        float half_cube_size = 0.5f;
        for (int y = 0; y < level_height; y++) {
            for (int x = 0; x < level_width; x++) {
                int tile = level_data[y*level_width+x];
                if (tile != 0) {
                    glBindTexture(GL_TEXTURE_2D, tile);
                    r.DrawCube(x, half_cube_size, y, half_cube_size, red,g,b,a);
                }
            }
        }

        // Draw goal object.
        {
            goal_material.Update();
            glBindTexture(GL_TEXTURE_2D, 0);
            r.DrawSphere(goal[0], goal[1] + 0.5f, goal[2], red*0.8f, g*0.2f, b*0.2f, a*1);
        }

        // Draw player ball.
        {
            float scale = ball_radius * 2.0f;
            float angle;
            float axis[] = {1, 0, 0};

            angle = QuaternionToAxisAngle(player_orientation, axis);

            glPushMatrix();
            glTranslatef(player[0], player[1]+ball_radius, player[2]);
            glRotatef((float)Math.toDegrees(angle), axis[0], axis[1], axis[2]);
            glScalef(scale, scale, scale);

            default_material.Update();
            glBindTexture(GL_TEXTURE_2D, tex_earth);
            r.DrawSphere(0, 0, 0, red,g,b,a);
            glPopMatrix();

            glPushMatrix();
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            if (shadow_pass) {
                glEnable(GL_TEXTURE_2D);
                glTranslatef(player[0], player[1]+1, player[2]);
                font.DrawText3D("Player", 0.52f, red,g,b,a);
                glDisable(GL_TEXTURE_2D);
            } else {
                glDisable(GL_LIGHTING);
                glTranslatef(player[0], player[1]+1, player[2]);
                font.DrawText3D("Player", 0.52f, red,g,b,a);
                glEnable(GL_LIGHTING);
            }
            glDisable(GL_BLEND);
            glPopMatrix();
        }
    }

    private void DrawFloor(float r, float g, float b, float a) {
        float step = 1.0f;
        glBindTexture(GL_TEXTURE_2D, tex_grass);
        glColor4f(r,g,b,a);
        glBegin(GL_TRIANGLES);
        for (float x = -level_width; x < level_width; x += step) {
            for (float z = -level_height; z < level_height; z += step) {
                float x0 = x;
                float x1 = x + step;
                float z0 = z;
                float z1 = z + step;
                float y = 0;

                glTexCoord2f(0,0);
                glNormal3f(0,1,0);
                glVertex3f(x0, y, z0);

                glTexCoord2f(1,0);
                glNormal3f(0,1,0);
                glVertex3f(x1, y, z0);

                glTexCoord2f(1,1);
                glNormal3f(0,1,0);
                glVertex3f(x1, y, z1);


                glTexCoord2f(0,0);
                glNormal3f(0,1,0);
                glVertex3f(x0, y, z0);

                glTexCoord2f(1,1);
                glNormal3f(0,1,0);
                glVertex3f(x1, y, z1);

                glTexCoord2f(0,1);
                glNormal3f(0,1,0);
                glVertex3f(x0, y, z1);
            }
        }
        glEnd();
    }

    private void CreatePlanarShadowMatrix(float light_x, float light_y, float light_z, float plane_y, 
                                          float[] out_matrix) {
        float effective_light_y = light_y;
        if (Math.abs(light_y - plane_y) < 0.01f) {
            effective_light_y = plane_y + 0.01f;
        }
        float d = effective_light_y - plane_y;

        // Column major matrix.
        out_matrix[0] = d;
        out_matrix[1] = 0;
        out_matrix[2] = 0;
        out_matrix[3] = 0;

        out_matrix[4] = -light_x;
        out_matrix[5] = -plane_y;
        out_matrix[6] = -light_z;
        out_matrix[7] = -1;

        out_matrix[8]  = 0;
        out_matrix[9]  = 0;
        out_matrix[10] = d;
        out_matrix[11] = 0;

        out_matrix[12] = light_x * plane_y;
        out_matrix[13] = plane_y * effective_light_y;
        out_matrix[14] = light_z * plane_y;
        out_matrix[15] = effective_light_y;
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

    private void UpdateGame(float dt) throws Exception {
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

        camera_target[0] = player[0];
        camera_target[1] = player[1];
        camera_target[2] = player[2];

        // Local input to world input transform.
        float world_input_x = input_vector[0] * camera_right[0] + input_vector[2] * camera_forward[0];
        float world_input_z = input_vector[0] * camera_right[2] + input_vector[2] * camera_forward[2];

        // Apply acceleration to velocity.
        player_velocity[0] += world_input_x * player_speed * dt;
        player_velocity[2] += world_input_z * player_speed * dt;

        // Apply friction to velocity.
        player_velocity[0] *= (float)Math.pow(player_friction, dt);
        player_velocity[2] *= (float)Math.pow(player_friction, dt);

        float delta_px = player_velocity[0] * dt;
        float delta_pz = player_velocity[2] * dt;

        player[0] += delta_px;
        if (CheckCollision(player[0], player[2], ball_radius, level)) {
            if (Math.abs(player_velocity[0]) > 3.0f) {
                emitter.SpawnBurst(player[0], player[1]+ball_radius, player[2], 12, 2, 1, 3, 0.18f, 1,0.8f,0.2f);
            }
            player[0] -= delta_px;
            player_velocity[0] = 0;
        }

        player[2] += delta_pz;
        if (CheckCollision(player[0], player[2], ball_radius, level)) {
            if (Math.abs(player_velocity[2]) > 3.0f) {
                emitter.SpawnBurst(player[0], player[1]+ball_radius, player[2], 12, 2, 1, 3, 0.18f, 1,0.8f,0.2f);
            }
            player[2] -= delta_pz;
            player_velocity[2] = 0;
        }

        float position_delta[] = {
            player_velocity[0] * dt,
            0,
            player_velocity[2] * dt,
        };

        float distance = Length3(position_delta);
        if (distance > 0.0001f) {
            rotation_axis[0] = position_delta[2] / distance;
            rotation_axis[1] = 0;
            rotation_axis[2] = -position_delta[0] / distance;

            float angle = distance / ball_radius;
            float delta_rotation[] = {0, 0, 0, 1};
            QuaternionFromAxisAngle(rotation_axis, angle, delta_rotation);

            float q[] = player_orientation;
            QuaternionMultiply(delta_rotation, q, player_orientation);
            QuaternionNormalizeOrIdentity(player_orientation);
        }

        if ((DistanceSquared(player, goal) < 0.5f) && !current_goal_reached) {
            current_goal_reached = true;
            goal_time_wait = 0.75f;
            emitter.SpawnBurst(goal[0], goal[1]+0.5f, goal[2], 48, 3.5f, 2.5f, 6.5f, 0.3f, 1.0f,0.35f,0.2f);
        }

        if (current_goal_reached) {
            // Go to next level or game over.
            if (goal_time_wait <= 0) {
                current_goal_reached = false;
                if (level_index < (level_files.length-1)) {
                    level_index++;
                    level_path = level_directory_name + "/" + level_files[level_index];
                    if (!level.LoadFromFile(level_path, texture_ids)) {
                        throw new Exception("Failed to load level " + level_path);
                    }

                    level_width  = level.getWidth();
                    level_height = level.getHeight();
                    level_data   = level.getMap();

                    player[0] = level.GetPlayerStartX();
                    player[2] = level.GetPlayerStartZ();
                    player_velocity[0] = 0;
                    player_velocity[1] = 0;
                    player_velocity[2] = 0;
                    player_orientation[0] = 0;
                    player_orientation[1] = 0;
                    player_orientation[2] = 0;
                    player_orientation[3] = 1;
                    goal[0]  = level.GetGoalX();
                    goal[2]  = level.GetGoalZ();
                } else {
                    System.out.println("GAME OVER!!!!!!!!");
                }
            } else {
                goal_time_wait -= dt;
                if (goal_time_wait <= 0) goal_time_wait = 0;
            }
        } else {
            emitter.EmitTrail(player[0], player[1], player[2], player_velocity[0], player_velocity[2], ball_radius, dt);
        }
    }

    private void RenderGame() {
        glEnable(GL_STENCIL_TEST);
        glStencilFunc(GL_ALWAYS, 1, 0xFFFFFFFF);
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE);
        glStencilMask(0xFF);

        light0.Update();
        default_material.Update();
        DrawFloor(1, 1, 1, 1);

        glStencilFunc(GL_EQUAL, 1, 0xFFFFFFFF);
        glStencilOp(GL_KEEP, GL_KEEP, GL_INCR);
        glStencilMask(0xFF);

        glDepthMask(false);
        glDisable(GL_LIGHTING);
        glDisable(GL_TEXTURE_2D);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

        CreatePlanarShadowMatrix(light0.GetPositionX(),
                                light0.GetPositionY(),
                                light0.GetPositionZ(),
                                0.002f,
                                shadow_matrix);

        glPushMatrix();
        glMultMatrixf(shadow_matrix);
        DrawScene(0, 0, 0, 0.45f, true);
        glPopMatrix();

        glDisable(GL_BLEND);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_LIGHTING);
        glDepthMask(true);
        glDisable(GL_STENCIL_TEST);

        light0.Update();
        default_material.Update();
        DrawScene(1, 1, 1, 1, false);

        // Draw debug light source.
        {
            glDisable(GL_LIGHTING);
            glBindTexture(GL_TEXTURE_2D, 0);
            r.DrawSphere(light0.GetPositionX(), light0.GetPositionY(), light0.GetPositionZ(), 1, 1, 1, 1);

            glPushMatrix();
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glTranslatef(light0.GetPositionX(), light0.GetPositionY(), light0.GetPositionZ());
            font.DrawText3D("Light0", 2.15f, 1,1,1,1);
            glPopMatrix();
        }
    }

    private void UpdateLiveData(List<LiveDataRow> data, float dt) {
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

            camera_target[0] = player[0];
            camera_target[1] = player[1];
            camera_target[2] = player[2];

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
        List<LiveDataRow> particle_rows = data;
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

    private void RenderLiveData(AtomicReference<List<LiveDataRow>> latest_data) {
        light0.Update();
        default_material.Update();
        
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

    public void Run() throws Exception {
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

        AtomicReference<List<LiveDataRow>> latest_data = new AtomicReference<>(List.of());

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

        // float[] background_color = {0.35f, 0.42f, 0.48f, 1};
        float[] background_color = {0.018f, 0.03f, 0.052f, 1};

        double last_pointer_x = 0, last_pointer_y = 0;
        float pointer_sensitivity = 0.1f;
        float camera_smoothness = 8.0f;

        float camera[] = {0, 0, 0};

        // Fog params.
        float fog_density = 0.085f;
        float[] fog_color = background_color;
        boolean fog_linear = false;

        // glEnable(GL_FOG);
        if (fog_linear) {
            glFogi(GL_FOG_MODE, GL_LINEAR);
            glFogf(GL_FOG_START, 1);
            glFogf(GL_FOG_END, 10);
        } else {
            glFogi(GL_FOG_MODE, GL_EXP2);
        }
        glFogfv(GL_FOG_COLOR, fog_color);
        glFogf(GL_FOG_DENSITY, fog_density);
        glHint(GL_FOG_HINT, GL_NICEST);

        double fps_timer = 0;
        int fps_frame_count = 0;
        int current_fps = 0;

        window.PointerLockAndHide(program_state == ProgramState.GAME);

        double last_frame_time = GLFW.glfwGetTime();
        // Loop.
        while (!window.ShouldClose()) {
            double current_time = GLFW.glfwGetTime();
            float dt = (float)(current_time - last_frame_time);
            last_frame_time = current_time;
            
            fps_timer += dt;
            fps_frame_count++;
            if (fps_timer >= 0.5) {
                current_fps = (int)Math.round(fps_frame_count / fps_timer);
                fps_timer = 0.0;
                fps_frame_count = 0;
            }
            if (dt > 0.15f) dt = 0.15f;

            render_target_width  = window.getWidth();
            render_target_height = window.getHeight();
            float ratio = (float)render_target_width / (float)render_target_height;

            // Input.
            double pointer_x = window.GetPointerX();
            double pointer_y = window.GetPointerY();
            float pointer_scroll = (float)window.GetPointerVerticalScroll();
            double delta_x = pointer_x - last_pointer_x;
            double delta_y = pointer_y - last_pointer_y;
            last_pointer_x = pointer_x;
            last_pointer_y = pointer_y;

            enable_camera_control = program_state == ProgramState.LIVE_DATA && window.IsButtonDown(Button.RIGHT_POINTER);

            if ((program_state == ProgramState.GAME) || enable_camera_control) {
                camera_rotation[0] += -delta_y * pointer_sensitivity;
                camera_rotation[1] += -delta_x * pointer_sensitivity;
                if (camera_radius > camera_radius_max) camera_radius = camera_radius_max;
                if (camera_radius < camera_radius_min) camera_radius = camera_radius_min;
            }
            
            camera_radius += -pointer_scroll;
            if (camera_rotation[0] < camera_angle_min) camera_rotation[0] = camera_angle_min;
            if (camera_rotation[0] > camera_angle_max) camera_rotation[0] = camera_angle_max;

            // Get camera forward and right vectors.
            float yaw  = (float)Math.toRadians(camera_rotation[1]);
            float cyaw = (float)Math.cos(yaw);
            float syaw = (float)Math.sin(yaw);

            camera_forward[0] = syaw;
            camera_forward[2] = cyaw;
            camera_right[0]   = cyaw;
            camera_right[2]   = -syaw;

            CrossProduct3(camera_forward, camera_right, camera_up);

            // Update camera.
            {
                float rotation_y = (float)Math.toRadians(camera_rotation[0]);
                float cy = (float)Math.cos(rotation_y);
                float target_camera_x = camera_target[0] + camera_radius * (float)(syaw * cy);
                float target_camera_y = camera_target[1] + camera_radius * (float)Math.sin(-rotation_y);
                float target_camera_z = camera_target[2] + camera_radius * (float)(cyaw * cy);

                camera[0] += (target_camera_x - camera[0]) * Math.min(1, camera_smoothness * dt);
                camera[1] += (target_camera_y - camera[1]) * Math.min(1, camera_smoothness * dt);
                camera[2] += (target_camera_z - camera[2]) * Math.min(1, camera_smoothness * dt);
            }

            if (program_state == ProgramState.GAME) {
                UpdateGame(dt);
            } else if (program_state == ProgramState.LIVE_DATA) {
                UpdateLiveData(latest_data.get(), dt);
            }

            // Update particles.
            emitter.Update(dt);

            // Render.
            bloom.BeginPass(render_target_width, render_target_height);
            // glViewport(0, 0, render_target_width, render_target_height);
            glClearColor(background_color[0], background_color[1], background_color[2], background_color[3]);
            glClearDepth(1.0f);
            // glClearStencil(0);
            // glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|GL_STENCIL_BUFFER_BIT);
            glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
            
            // Perspective view.
            glMatrixMode(GL_PROJECTION);
            glLoadIdentity();
            glFrustum(-0.1f*ratio, 0.1f*ratio, -0.1f, 0.1f, 0.1f, 100.0f);

            glRotatef(-camera_rotation[0], 1, 0, 0);
            glRotatef(-camera_rotation[1], 0, 1, 0);
            glTranslatef(-camera[0], -camera[1], -camera[2]);

            // Switch to modelview for rendering geometry.
            glMatrixMode(GL_MODELVIEW);
            glLoadIdentity();

            if (program_state == ProgramState.GAME) {
                RenderGame();
            } else if (program_state == ProgramState.LIVE_DATA) {
                RenderLiveData(latest_data);
            }

            // Draw Particles.
            emitter.Draw(camera_rotation, tex_particle);

            bloom.EndPass();


            // Orthographic Projection.
            glMatrixMode(GL_PROJECTION);
            glLoadIdentity();
            glOrtho(0, render_target_width, 0, render_target_height, -2000, 2000);
            glDisable(GL_LIGHTING);
            glDisable(GL_DEPTH_TEST);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);

            glMatrixMode(GL_MODELVIEW);
            glLoadIdentity();

            font.DrawTextScaled2D("Frame Time:"+(int)(dt*1000)+"ms", 0, 0, 16, 1,1,0,1);
            font.DrawTextScaled2D("FPS:" + current_fps, 0, 128, 16, 1,1,0,1);

            glEnable(GL_DEPTH_TEST);

            glFlush();

            window.SwapBuffers();
            window.UpdateEvents();
        }

        bloom.Release();
        // Cleanup.
        window.Terminate();
    }
}
