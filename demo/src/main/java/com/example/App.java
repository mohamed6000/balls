package com.example;

import static org.lwjgl.opengl.GL11.*;
import org.lwjgl.glfw.GLFW;

enum ProgramState {
    GAME,
    LIVE_DATA,
}

public class App 
{
    public static void main( String[] args )
    {
        try {
            ProgramState program_state = ProgramState.LIVE_DATA;

            Window window = new Window(1280, 800, "Live Sensor Dashboard");
            Renderer r = new Renderer();
            BloomPass bloom = new BloomPass(r, 1280, 800);
            Camera camera = new Camera();
            Font font = new Font(r, "C:/windows/fonts/arial.ttf", 128);

            int tex_container  = r.CreateTexture("assets/textures/container.jpg", true, true);
            int tex_container2 = r.CreateTexture("assets/textures/container2.png", true, true);
            int tex_earth      = r.CreateTexture("assets/textures/earth.png", true, true);
            int tex_grass      = r.CreateTexture("assets/textures/texGrass.png", true, true);
            int tex_particle   = r.CreateTexture("assets/textures/particle.png", true, true);

            int texture_ids[] = {
                tex_container,
                tex_container2,
                tex_earth,
                tex_grass,
                tex_particle,
            };

            ParticleEmitter emitter = new ParticleEmitter();

            LiveData live_data = new LiveData(window, r, font, emitter, camera);
            Game game = new Game(window, r, font, emitter, camera, texture_ids);

            float[] background_color = {0.018f, 0.03f, 0.052f, 1};
            double last_pointer_x = 0, last_pointer_y = 0;
            int render_target_width = 0, render_target_height = 0;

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

                if (window.IsButtonPressed(Button.ACTION)) {
                    if (program_state == ProgramState.LIVE_DATA) {
                        program_state = ProgramState.GAME;
                        camera.UpdateParams(-80, 80, 2, 18, 7);
                        camera.SetPosition(0, 0, 0);
                        camera.SetRotation(0, 0);
                        window.PointerLockAndHide(true);
                        background_color = new float[]{0.35f, 0.42f, 0.48f, 1};
                    } else if (program_state == ProgramState.GAME) {
                        program_state = ProgramState.LIVE_DATA;
                        live_data.ResetState();
                        camera.SetPosition(0, 0, 0);
                        camera.SetRotation(0, 0);
                        window.PointerLockAndHide(false);
                        background_color = new float[]{0.018f, 0.03f, 0.052f, 1};
                    }
                }

                boolean enable_camera_control = (program_state == ProgramState.LIVE_DATA) && window.IsButtonDown(Button.RIGHT_POINTER);
                boolean allow_camera_rotation = (program_state == ProgramState.GAME) || enable_camera_control;
                camera.Update(dt, allow_camera_rotation, delta_x, delta_y, pointer_scroll);

                if (program_state == ProgramState.GAME) {
                    game.Update(dt);
                } else if (program_state == ProgramState.LIVE_DATA) {
                    live_data.Update(dt, enable_camera_control);
                }

                // Update particles.
                emitter.Update(dt);

                // Render.
                bloom.BeginPass(render_target_width, render_target_height, (program_state == ProgramState.LIVE_DATA));
                // glViewport(0, 0, render_target_width, render_target_height);
                glClearColor(background_color[0], background_color[1], background_color[2], background_color[3]);
                glClearDepth(1.0f);
                glClearStencil(0);
                glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|GL_STENCIL_BUFFER_BIT);
                // glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
                
                // Perspective view.
                glMatrixMode(GL_PROJECTION);
                glLoadIdentity();
                glFrustum(-0.1f*ratio, 0.1f*ratio, -0.1f, 0.1f, 0.1f, 100.0f);

                float camera_rotation[] = camera.GetRotation();
                float camera_position[] = camera.GetPosition();
                glRotatef(-camera_rotation[0], 1, 0, 0);
                glRotatef(-camera_rotation[1], 0, 1, 0);
                glTranslatef(-camera_position[0], -camera_position[1], -camera_position[2]);

                // Switch to modelview for rendering geometry.
                glMatrixMode(GL_MODELVIEW);
                glLoadIdentity();

                if (program_state == ProgramState.GAME) {
                    game.Render();
                } else if (program_state == ProgramState.LIVE_DATA) {
                    live_data.Render();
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
        } catch (Exception e) {
            System.out.println(e.getMessage());
        }
    }
}
