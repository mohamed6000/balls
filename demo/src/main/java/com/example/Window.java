package com.example;

import static org.lwjgl.glfw.GLFW.*;
import org.lwjgl.system.MemoryUtil;

enum Button {
    UNKNOWN,
    MOVE_LEFT,
    MOVE_RIGHT,
    MOVE_UP,
    MOVE_DOWN,
    ACTION,
    LEFT_POINTER,
    MIDDLE_POINTER,
    RIGHT_POINTER,
    COUNT,
}

public class Window {
    private long window_pointer;
    private int width, height;
    private boolean buttons[];
    private boolean previous_buttons[];
    private double pointer_x, pointer_y, pointer_scroll;
    private boolean raw_mouse_motion_supported;

    public Window(int width, int height, String title) {
        if (!glfwInit()) {
            throw new IllegalStateException("Failed to glfwInit");
        }

        this.width  = width;
        this.height = height;

        buttons = new boolean[Button.COUNT.ordinal()];
        previous_buttons = new boolean[Button.COUNT.ordinal()];
        pointer_x = 0;
        pointer_y = 0;
        pointer_scroll = 0;
        raw_mouse_motion_supported = glfwRawMouseMotionSupported();

        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE,   GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
        glfwWindowHint(GLFW_STENCIL_BITS, 8);
        // Request GL 3.2.
        // And keep compatibility with fixed function pipeline.
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_COMPAT_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_FALSE);

        window_pointer = glfwCreateWindow(width, height, title, MemoryUtil.NULL, MemoryUtil.NULL);
        if (window_pointer == MemoryUtil.NULL) {
            throw new RuntimeException("Failed to glfwCreateWindow");
        }

        glfwSetKeyCallback(window_pointer, (window_ptr, key, scancode, action, mods) -> {
            if (key == GLFW_KEY_ESCAPE && action == GLFW_RELEASE) {
                glfwSetWindowShouldClose(window_ptr, true);
            }

            Button button_code = Button.UNKNOWN;
            if (key == GLFW_KEY_A || key == GLFW_KEY_LEFT) {
                button_code = Button.MOVE_LEFT;
            } else if (key == GLFW_KEY_D || key == GLFW_KEY_RIGHT) {
                button_code = Button.MOVE_RIGHT;
            } else if (key == GLFW_KEY_W || key == GLFW_KEY_UP) {
                button_code = Button.MOVE_UP;
            } else if (key == GLFW_KEY_S || key == GLFW_KEY_DOWN) {
                button_code = Button.MOVE_DOWN;
            } else if (key == GLFW_KEY_ENTER) {
                button_code = Button.ACTION;
            }

            int button_index = button_code.ordinal();

            if (action == GLFW_PRESS) {
                buttons[button_index] = true;
            } else if (action == GLFW_RELEASE) {
                buttons[button_index] = false;
            }
        });

        glfwSetCursorPosCallback(window_pointer, (window_ptr, x, y) -> {
            pointer_x = x;
            pointer_y = y;
        });

        glfwSetMouseButtonCallback(window_pointer, (window_ptr, key, action, mods) -> {
            Button button_code = Button.UNKNOWN;
            if (key == GLFW_MOUSE_BUTTON_LEFT) {
                button_code = Button.LEFT_POINTER;
            } else if (key == GLFW_MOUSE_BUTTON_MIDDLE) {
                button_code = Button.MIDDLE_POINTER;
            } else if (key == GLFW_MOUSE_BUTTON_RIGHT) {
                button_code = Button.RIGHT_POINTER;
            }

            int button_index = button_code.ordinal();
            if (action == GLFW_PRESS) {
                buttons[button_index] = true;
            } else if (action == GLFW_RELEASE) {
                buttons[button_index] = false;
            }
        });

        glfwSetScrollCallback(window_pointer, (window_ptr, x, y) -> {
            // We only care about vertical wheel.
            pointer_scroll = y;
        });

        glfwSetWindowSizeCallback(window_pointer, (window_ptr, x, y) -> {
            this.width  = x;
            this.height = y;
        });

        // Set GL context.
        glfwMakeContextCurrent(window_pointer);
        // VSync ON.
        glfwSwapInterval(1);
        glfwShowWindow(window_pointer);
    }

    public void Terminate() {
        glfwDestroyWindow(window_pointer);
        glfwTerminate();
    }

    public boolean ShouldClose() {
        return glfwWindowShouldClose(window_pointer);
    }

    public void UpdateEvents() {
        System.arraycopy(buttons, 0, previous_buttons, 0, buttons.length);
        pointer_scroll = 0;
        glfwPollEvents();
    }

    public void SwapBuffers() {
        glfwSwapBuffers(window_pointer);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public boolean IsButtonDown(Button button) {
        int keycode = button.ordinal();
        assert(keycode < buttons.length);
        return buttons[keycode];
    }

    public boolean IsButtonPressed(Button button) {
        int keycode = button.ordinal();
        assert(keycode < buttons.length);
        boolean was_down = previous_buttons[keycode];
        boolean is_down = buttons[keycode];
        return is_down && !was_down;
    }

    public double GetPointerX() {
        return pointer_x;
    }

    public double GetPointerY() {
        return pointer_y;
    }

    public void GetPointerCoordinates(double out[]) {
        out[0] = pointer_x;
        out[1] = pointer_y;
    }

    public void PointerLockAndHide(boolean lock) {
        if (lock) {
            glfwSetInputMode(window_pointer, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
            if (raw_mouse_motion_supported) {
                glfwSetInputMode(window_pointer, GLFW_RAW_MOUSE_MOTION, GLFW_TRUE);
            }
        } else {
            glfwSetInputMode(window_pointer, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
    }

    public double GetPointerVerticalScroll() {
        return pointer_scroll;
    }
}
