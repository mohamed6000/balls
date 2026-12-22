package com.example;

import static org.lwjgl.opengl.GL11.*;
import java.io.File;

import static com.example.MathHelper.*;

public class Game {
    private Window window;
    private Renderer r;
    private Font font;
    private ParticleEmitter emitter;
    private Camera camera;

    private int level_width;
    private int level_height;
    private int[] level_data;

    private int texture_ids[];
    private int tex_earth;
    private int tex_grass;

    private float goal[];
    private float shadow_matrix[];
    private LightSource light0;
    private Material default_material;
    private Material goal_material;
    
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

    public Game(Window window, Renderer r, Font font, ParticleEmitter emitter, Camera camera, int texture_ids[]) throws Exception {
        this.window = window;
        this.r = r;
        this.font = font;
        this.emitter = emitter;
        this.camera = camera;
        this.texture_ids = texture_ids;
        this.tex_earth = texture_ids[2];
        this.tex_grass = texture_ids[3];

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

        shadow_matrix = new float[16];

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

    public void Update(float dt) throws Exception {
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

        // Local input to world input transform.
        float camera_right[]   = camera.GetRight();
        float camera_forward[] = camera.GetForward();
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

    public void Render() {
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
}
