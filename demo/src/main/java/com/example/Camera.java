package com.example;

import static com.example.MathHelper.CrossProduct3;

public class Camera {
    private float position[];
    private float rotation[];
    private float forward[];
    private float right[];
    private float up[];
    private float target[];
    private float angle_min;
    private float angle_max;
    private float radius_min;
    private float radius_max;
    private float radius;
    private float pointer_sensitivity;
    private float smoothness;

    public Camera() {
        position = new float[]{0, 0, 0};
        rotation = new float[]{0, 0};
        forward  = new float[]{0, 0, 0};
        right    = new float[]{0, 0, 0};
        up       = new float[]{0, 0, 0};
        target   = new float[]{0,0,0};
        angle_min = -80;
        angle_max = 80;
        radius_min = 3;
        radius_max = 18;
        radius = 7;
        pointer_sensitivity = 0.1f;
        smoothness = 8.0f;
    }

    public void SetPosition(float x, float y, float z) {
        position[0] = x;
        position[1] = y;
        position[2] = z;
    }

    public void SetRotation(float x, float y, float z) {
        rotation[0] = x;
        rotation[1] = y;
        rotation[2] = z;
    }

    public void SetTarget(float x, float y, float z) {
        target[0] = x;
        target[1] = y;
        target[2] = z;
    }

    public void SetTarget(float[] t) {
        target[0] = t[0];
        target[1] = t[1];
        target[2] = t[2];
    }

    public void UpdateParams(float camera_angle_min, float camera_angle_max, 
                             float camera_radius_min, float camera_radius_max,
                             float camera_radius) {
        angle_min = camera_angle_min;
        angle_max = camera_angle_max;
        radius_min = camera_radius_min;
        radius_max = camera_radius_max;
        radius = camera_radius;
    }

    public void SetPointerSensitivity(float value) { pointer_sensitivity = value; }
    public void SetSmoothness(float value) { smoothness = value; }

    public float GetPointerSensitivity() { return pointer_sensitivity; }
    public float GetSmoothness() { return smoothness; }

    public float[] GetPosition() { return position; }
    public float[] GetRotation() { return rotation; }
    public float[] GetForward()  { return forward; }
    public float[] GetRight()    { return right; }
    public float[] GetUp()       { return up; }
    public float[] GetTarget()       { return target; }

    public void Update(float dt, boolean allow_camera_rotation, double delta_x, double delta_y, float pointer_scroll) {
        if (allow_camera_rotation) {
            rotation[0] += -delta_y * pointer_sensitivity;
            rotation[1] += -delta_x * pointer_sensitivity;
            if (radius > radius_max) radius = radius_max;
            if (radius < radius_min) radius = radius_min;
        }
        
        radius += -pointer_scroll;
        if (rotation[0] < angle_min) rotation[0] = angle_min;
        if (rotation[0] > angle_max) rotation[0] = angle_max;

        // Get camera forward and right vectors.
        float yaw  = (float)Math.toRadians(rotation[1]);
        float cyaw = (float)Math.cos(yaw);
        float syaw = (float)Math.sin(yaw);

        forward[0] = syaw;
        forward[2] = cyaw;
        right[0]   = cyaw;
        right[2]   = -syaw;

        CrossProduct3(forward, right, up);

        // Update camera.
        {
            float rotation_y = (float)Math.toRadians(rotation[0]);
            float cy = (float)Math.cos(rotation_y);
            float target_camera_x = target[0] + radius * (float)(syaw * cy);
            float target_camera_y = target[1] + radius * (float)Math.sin(-rotation_y);
            float target_camera_z = target[2] + radius * (float)(cyaw * cy);

            position[0] += (target_camera_x - position[0]) * Math.min(1, smoothness * dt);
            position[1] += (target_camera_y - position[1]) * Math.min(1, smoothness * dt);
            position[2] += (target_camera_z - position[2]) * Math.min(1, smoothness * dt);
        }
    }
}
