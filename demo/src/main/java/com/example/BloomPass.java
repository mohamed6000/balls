package com.example;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

public class BloomPass {
    private Renderer renderer;
    private int scene_width, scene_height;
    private int bloom_width, bloom_height;
    private int scene_fbo, scene_texture, scene_depth;
    private int bright_fbo, bright_texture;
    
    private int[] blur_fbo;
    private int[] blur_texture;

    private int bright_program;
    private int blur_program;
    private int composite_program;

    private float bloom_strength;
    private float bright_threshold;

    // Shader loc.
    private int bright_scene_texture_loc;
    private int bright_threshold_loc;
    private int blur_source_texture_loc;
    private int blur_texel_step_loc;
    private int composite_scene_texture_loc;
    private int composite_bloom_texture_loc;
    private int composite_bloom_strength_loc;

    private static final String VERTEX_SHADER = 
        "#version 120\n" +
        "void main() {\n" + 
        "   gl_Position    = gl_Vertex;\n" +
        "   gl_TexCoord[0] = gl_MultiTexCoord0;\n" +
        "}\n";

    private static final String BRIGHT_FRAGMENT = 
        "#version 120\n" +
        "uniform sampler2D scene_texture;\n" +
        "uniform float bright_threshold;\n" +
        "void main() {\n" +
        "   vec3 c = texture2D(scene_texture, gl_TexCoord[0].xy).rgb;\n" +
        "   float peak = max(c.r, max(c.g, c.b));\n" +
        "   float contribution = max(0, peak-bright_threshold) / max(0.0001, peak);\n" +
        "   gl_FragColor = vec4(c * contribution, 1.0);\n" +
        "}\n";

    private static final String BLUR_FRAGMENT =
        "#version 120\n" +
        "uniform sampler2D source_texture;\n" +
        "uniform vec2 texel_step;\n" +
        "void main() {\n" +
        "   vec2 uv = gl_TexCoord[0].xy;\n" +
        "   vec3 result = texture2D(source_texture, uv).rgb * 0.227027;\n" +
        "   result += texture2D(source_texture, uv + texel_step * 1.384615).rgb * 0.316216;\n" +
        "   result += texture2D(source_texture, uv - texel_step * 1.384615).rgb * 0.316216;\n" +
        "   result += texture2D(source_texture, uv + texel_step * 3.230769).rgb * 0.07027;\n"  +
        "   result += texture2D(source_texture, uv - texel_step * 3.230769).rgb * 0.07027;\n"  +
        "   gl_FragColor = vec4(result, 1.0);\n" +
        "}\n";

    private static final String COMPOSITE_FRAGMENT = 
        "#version 120\n" +
        "uniform sampler2D scene_texture;\n" +
        "uniform sampler2D bloom_texture;\n" +
        "uniform float bloom_strength;\n" +
        "void main() {\n" + 
        "   vec2 uv = gl_TexCoord[0].xy;\n" +
        "   vec3 scene = texture2D(scene_texture, uv).rgb;\n" +
        "   vec3 glow  = texture2D(bloom_texture, uv).rgb;\n" +
        "   gl_FragColor = vec4(scene + glow * bloom_strength, 1.0);\n" +
        "}\n";

    public BloomPass(Renderer renderer, int initial_width, int initial_height) {
        this.renderer = renderer;
        blur_fbo = new int[]{0, 0};
        blur_texture = new int[]{0, 0};
        bright_program    = CreateProgram(VERTEX_SHADER, BRIGHT_FRAGMENT);
        blur_program      = CreateProgram(VERTEX_SHADER, BLUR_FRAGMENT);
        composite_program = CreateProgram(VERTEX_SHADER, COMPOSITE_FRAGMENT);

        bright_scene_texture_loc = glGetUniformLocation(bright_program, "scene_texture");
        bright_threshold_loc = glGetUniformLocation(bright_program, "bright_threshold");
        blur_source_texture_loc = glGetUniformLocation(blur_program, "source_texture");
        blur_texel_step_loc = glGetUniformLocation(blur_program, "texel_step");
        composite_scene_texture_loc = glGetUniformLocation(composite_program, "scene_texture");
        composite_bloom_texture_loc = glGetUniformLocation(composite_program, "bloom_texture");
        composite_bloom_strength_loc = glGetUniformLocation(composite_program, "bloom_strength");

        bloom_strength = 1.25f;
        bright_threshold = 1.0f;
        Resize(initial_width, initial_height, true);
    }

    public void Release() {
        if (scene_fbo != 0) glDeleteFramebuffers(scene_fbo);
        if (bright_fbo != 0) glDeleteFramebuffers(bright_fbo);
        if (blur_fbo[0] != 0) glDeleteFramebuffers(blur_fbo[0]);
        if (blur_fbo[1] != 0) glDeleteFramebuffers(blur_fbo[1]);

        if (scene_texture != 0)   glDeleteTextures(scene_texture);
        if (bright_texture != 0)  glDeleteTextures(bright_texture);
        if (blur_texture[0] != 0) glDeleteTextures(blur_texture[0]);
        if (blur_texture[1] != 0) glDeleteTextures(blur_texture[1]);
        if (scene_depth != 0)     glDeleteRenderbuffers(scene_depth);

        if (bright_program != 0) glDeleteProgram(bright_program);
        if (blur_program != 0) glDeleteProgram(blur_program);
        if (composite_program != 0) glDeleteProgram(composite_program);
    }

    public void SetBloomStrength(float value) {
        bloom_strength = Math.max(0, value);
    }

    public void SetBrightThreshold(float value) {
        bright_threshold = Math.max(0, value);
    }

    private void CheckFramebuffer(String name) {
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Bloom " + name + " framebuffer is incomplete: 0x" + Integer.toHexString(status));
        }
    }

    private int CreateRenderTarget(int texture, String name) {
        int fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
        CheckFramebuffer(name);
        return fbo;
    }
    
    private int CreateTextureHDR(int w, int h) {
        int texture = glGenTextures();
        renderer.BindTexture2D(0, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        // glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_FLOAT, 0);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, w, h, 0, GL_RGBA, GL_HALF_FLOAT, 0);
        return texture;
    }

    private int CreateTextureBloom(int w, int h) {
        int texture = glGenTextures();
        renderer.BindTexture2D(0, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R11F_G11F_B10F, w, h, 0, GL_RGB, GL_UNSIGNED_INT_10F_11F_11F_REV, 0);
        return texture;
    }
    
    private void Resize(int new_width, int new_height, boolean use_half_size) {
        scene_width  = new_width;
        scene_height = new_height;
        if (use_half_size) {
            bloom_width  = Math.max(1, scene_width/2);
            bloom_height = Math.max(1, scene_height/2);
        } else {
            bloom_width  = Math.max(1, scene_width/4);
            bloom_height = Math.max(1, scene_height/4);
        }

        if (scene_fbo   != 0) glDeleteFramebuffers(scene_fbo);
        if (bright_fbo  != 0) glDeleteFramebuffers(bright_fbo);
        if (blur_fbo[0] != 0) glDeleteFramebuffers(blur_fbo[0]);
        if (blur_fbo[1] != 0) glDeleteFramebuffers(blur_fbo[1]);

        if (scene_texture   != 0) glDeleteTextures(scene_texture);
        if (bright_texture  != 0) glDeleteTextures(bright_texture);
        if (blur_texture[0] != 0) glDeleteTextures(blur_texture[0]);
        if (blur_texture[1] != 0) glDeleteTextures(blur_texture[1]);
        if (scene_depth     != 0) glDeleteRenderbuffers(scene_depth);

        // Full-resolution scene color target.
        scene_texture = CreateTextureHDR(scene_width, scene_height);
        scene_fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, scene_fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, scene_texture, 0);

        scene_depth = glGenRenderbuffers();
        glBindRenderbuffer(GL_RENDERBUFFER, scene_depth);
        // glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, scene_width, scene_height);
        // glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, scene_depth);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, scene_width, scene_height);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, scene_depth);
        CheckFramebuffer("scene");

        // Half-resolution bright and blur targets.
        bright_texture = CreateTextureBloom(bloom_width, bloom_height);
        bright_fbo = CreateRenderTarget(bright_texture, "Bright Extraction");

        blur_texture[0] = CreateTextureBloom(bloom_width, bloom_height);
        blur_fbo[0] = CreateRenderTarget(blur_texture[0], "Horizontal Blur");

        blur_texture[1] = CreateTextureBloom(bloom_width, bloom_height);
        blur_fbo[1] = CreateRenderTarget(blur_texture[1], "Vertical Blur");

        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glBindRenderbuffer(GL_FRAMEBUFFER, 0);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, 0);
    }

    private int CreateProgram(String vertex_source, String fragment_source) {
        int vertex   = CompileShader(GL_VERTEX_SHADER, vertex_source);
        int fragment = CompileShader(GL_FRAGMENT_SHADER, fragment_source);
        int program  = glCreateProgram();
        glAttachShader(program, vertex);
        glAttachShader(program, fragment);
        glLinkProgram(program);

        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
            String log = glGetProgramInfoLog(program);
            glDeleteProgram(program);
            glDeleteShader(vertex);
            glDeleteShader(fragment);
            throw new IllegalStateException("Failed to link bloom shader: " + log);
        }

        glDeleteShader(vertex);
        glDeleteShader(fragment);
        return program;
    }

    private int CompileShader(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);

        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException("Failed to compile bloom shader: " + log);
        }
        return shader;
    }

    public void BeginPass(int w, int h, boolean use_half_size) {
        if (w <= 0 || h <= 0) return;
        if (w != scene_width || h != scene_height) {
            Resize(w, h, use_half_size);
        }
        glBindFramebuffer(GL_FRAMEBUFFER, scene_fbo);
        glViewport(0,0,scene_width,scene_height);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        // Disable color clamping for legacy gl.
        glClampColor(GL_CLAMP_VERTEX_COLOR, GL_FALSE);
        glClampColor(GL_CLAMP_FRAGMENT_COLOR, GL_FALSE);
    }

    private void DrawFullscreenQuad() {
        glBegin(GL_TRIANGLES);
        glTexCoord2f(0,0);
        glVertex2f(-1,-1);
        glTexCoord2f(1,0);
        glVertex2f(1,-1);
        glTexCoord2f(1,1);
        glVertex2f(1,1);

        glTexCoord2f(0,0);
        glVertex2f(-1,-1);
        glTexCoord2f(1,1);
        glVertex2f(1,1);
        glTexCoord2f(0,1);
        glVertex2f(-1,1);
        glEnd();
    }

    public void EndPass() {
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_LIGHTING);
        glDisable(GL_BLEND);
        glDisable(GL_TEXTURE_2D);
        glColor4f(1,1,1,1);

        // Bright extraction into a half-resolution target.
        glBindFramebuffer(GL_FRAMEBUFFER, bright_fbo);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        glViewport(0,0,bloom_width,bloom_height);
        glUseProgram(bright_program);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, scene_texture);
        glUniform1i(bright_scene_texture_loc, 0);
        glUniform1f(bright_threshold_loc, bright_threshold);
        DrawFullscreenQuad();

        // Horizontal blur.
        glBindFramebuffer(GL_FRAMEBUFFER, blur_fbo[0]);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        glViewport(0,0,bloom_width,bloom_height);
        glUseProgram(blur_program);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, bright_texture);
        glUniform1i(blur_source_texture_loc, 0);
        glUniform2f(blur_texel_step_loc, 1.0f / bloom_width, 0);
        DrawFullscreenQuad();
        
        // Vertical blur.
        glBindFramebuffer(GL_FRAMEBUFFER, blur_fbo[1]);
        glDrawBuffer(GL_COLOR_ATTACHMENT0);
        glViewport(0,0,bloom_width,bloom_height);
        glUseProgram(blur_program);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, blur_texture[0]);
        glUniform1i(blur_source_texture_loc, 0);
        glUniform2f(blur_texel_step_loc, 0, 1.0f / bloom_height);
        DrawFullscreenQuad();

        // Composite scene + blurred bright areas to the actual window.
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0,0,scene_width,scene_height);
        glUseProgram(composite_program);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, scene_texture);
        glActiveTexture(GL_TEXTURE1);
        renderer.BindTexture2D(1, blur_texture[1]);
        glUniform1i(composite_scene_texture_loc, 0);
        glUniform1i(composite_bloom_texture_loc, 1);
        glUniform1f(composite_bloom_strength_loc, bloom_strength);
        DrawFullscreenQuad();

        glUseProgram(0);
        glActiveTexture(GL_TEXTURE1);
        renderer.BindTexture2D(1, 0);
        glActiveTexture(GL_TEXTURE0);
        renderer.BindTexture2D(0, 0);

        // Restore state.
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_LIGHTING);
        glDisable(GL_BLEND);
        glMatrixMode(GL_MODELVIEW);
    }
}
