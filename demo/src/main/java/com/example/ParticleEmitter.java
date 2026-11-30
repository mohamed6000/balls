package com.example;

import java.util.Random;
import static org.lwjgl.opengl.GL11.*;

class Particle {
    public float start_position[];
    public float position[];
    public float velocity[];
    public float color[];
    public float angle;
    public float angular_velocity;
    public float scale;
    public float life;
    public float max_life;
    public boolean active;

    public Particle(float x, float y, float z, float mx, float my, float mz) {
        start_position = new float[]{x, y, z};
        position = new float[]{x, y, z};
        velocity = new float[]{mx, my, mz};
        color    = new float[]{1,1,1,1};
        scale    = 0.25f;
        life     = 0;
        max_life = 1.5f;
        active = false;
    }

    public Particle() {
        this(0,0,0, 0,0,0);
    }

    public void SetColor(float r, float g, float b, float a) {
        color[0] = r;
        color[1] = g;
        color[2] = b;
        color[3] = a;
    }
}

public class ParticleEmitter {
    private int particle_count;
    private Particle particles[];
    private Random rand;
    private int next_particle_index;
    private float trail_accumulator;

    public ParticleEmitter(int count, Random rand) {
        particle_count = count;
        particles = new Particle[particle_count];
        for (int index = 0; index < particle_count; index++) {
            particles[index] = new Particle();
        }
        if (rand != null) {
            this.rand = rand;
        } else {
            this.rand = new Random();
        }
    }

    public ParticleEmitter(int count) {
        this(count, null);
    }

    public ParticleEmitter() {
        this(128, null);
    }

    public void SpawnBurst(float x, float y, float z, int spawn_count,
                           float speed, float min_velocity, float max_velocity, 
                           float scale, 
                           float r, float g, float b) {
        for (int index = 0; index < spawn_count; index++) {
            Particle p = particles[next_particle_index];
            next_particle_index = (next_particle_index + 1) % particle_count;

            p.start_position[0] = x;
            p.start_position[1] = y;
            p.start_position[2] = z;

            p.position[0] = x;
            p.position[1] = y;
            p.position[2] = z;

            p.velocity[0] = (rand.nextFloat() * 2 - 1) * speed;
            p.velocity[1] = min_velocity + rand.nextFloat() * (max_velocity - min_velocity);
            p.velocity[2] = (rand.nextFloat() * 2 - 1) * speed;

            p.angle = rand.nextFloat() * 360;
            p.angular_velocity = (rand.nextFloat() * 2 - 1) * 180;
            p.scale = scale;
            p.life  = 0;
            p.max_life = 0.5f + rand.nextFloat() * 0.75f;
            p.active = true;
            p.SetColor(r, g, b, 1);
        }
    }

    public void EmitTrail(float x, float y, float z, float vx, float vz, float radius, float dt, 
                          float min_speed, float spawn_interval) {
        float speed_squared = vx*vx + vz*vz;
        if (speed_squared < (min_speed*min_speed)) {
            trail_accumulator = 0;
            return;
        }

        float speed = (float)Math.sqrt(speed_squared);
        float rate_scale = Math.min(speed / 6.0f, 3.0f);
        trail_accumulator += rate_scale * dt;
        
        float one_over_speed = 1.0f / speed;
        float direction_x = vx * one_over_speed;
        float direction_z = vz * one_over_speed;

        int max_spawns_per_frame = 8;
        int spawned_count = 0;

        while ((trail_accumulator >= spawn_interval) && (spawned_count < max_spawns_per_frame)) {
            trail_accumulator -= spawn_interval;
            spawned_count++;

            Particle p = particles[next_particle_index];
            next_particle_index = (next_particle_index + 1) % particle_count;

            float sx = x - direction_x * radius + (rand.nextFloat() * 2 - 1) * 0.08f;
            float sy = y + 0.08f;
            float sz = z - direction_z * radius + (rand.nextFloat() * 2 - 1) * 0.08f;

            p.start_position[0] = p.position[0] = sx;
            p.start_position[1] = p.position[1] = sy;
            p.start_position[2] = p.position[2] = sz;

            p.velocity[0] = -vx * 0.2f + (rand.nextFloat() * 2 - 1) * 4;
            p.velocity[1] = 0.35f + rand.nextFloat() * 0.6f;
            p.velocity[2] = -vz * 0.2f + (rand.nextFloat() * 2 - 1) * 4;

            p.angle = rand.nextFloat() * 360;
            p.angular_velocity = (rand.nextFloat() * 2 - 1) * 90;
            p.scale = 0.16f;
            p.life = 0;
            p.max_life = 0.35f + rand.nextFloat() * 0.2f;
            p.SetColor(0.85f, 0.9f, 1, 1);
            p.active = true;
        }

        if (trail_accumulator > (spawn_interval * 2)) {
            trail_accumulator = spawn_interval * 2;
        }
    }

    public void EmitTrail(float x, float y, float z, float vx, float vz, float radius, float dt) {
        EmitTrail(x, y, z, vx, vz, radius, dt, 2.5f, 0.025f);
    }

    public void Update(float dt) {
        float GRAVITY = -9.8f;
        for (int index = 0; index < particle_count; index++) {
            Particle p = particles[index];
            // Skip inactive particles.
            if (p.active == false) continue;

            // Update position.
            p.velocity[1] += GRAVITY * dt;
            p.position[0] += p.velocity[0] * dt;
            p.position[1] += p.velocity[1] * dt;
            p.position[2] += p.velocity[2] * dt;

            p.angle += p.angular_velocity * dt;

            p.life += dt;
            if (p.life >= p.max_life) {
                p.active = false;
            }
        }
    }

    public void Draw(float camera_rotation[], int tex_particle) {
        // glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glEnable(GL_BLEND);
        glBlendFunc(GL_ONE, GL_ONE);
        glBindTexture(GL_TEXTURE_2D, tex_particle);
        for (int index = 0; index < particle_count; index++) {
            Particle p = particles[index];
            if (!p.active) continue;

            float fade = 1 - Math.min(1, p.life / p.max_life);
            float half = p.scale * 0.5f;
            
            glPushMatrix();
            {
                glTranslatef(p.position[0], p.position[1], p.position[2]);
                glRotatef(camera_rotation[1], 0,1,0);
                glRotatef(camera_rotation[0], 1,0,0);
                glRotatef(p.angle, 0,0,1);

                glColor4f(p.color[0]*fade,p.color[1]*fade,p.color[2]*fade,p.color[3]*fade);
                glBegin(GL_TRIANGLES);
                glTexCoord2f(0,0);  glVertex3f(-half,-half,0);
                glTexCoord2f(1,0);  glVertex3f( half,-half,0);
                glTexCoord2f(1,1);  glVertex3f( half, half,0);
                
                glTexCoord2f(0,0);  glVertex3f(-half,-half,0);
                glTexCoord2f(1,1);  glVertex3f( half,half,0);
                glTexCoord2f(0,1);  glVertex3f(-half,half,0);
                glEnd();
            }
            glPopMatrix();
        }
        glDisable(GL_BLEND);
        glDepthMask(true);
    }
}