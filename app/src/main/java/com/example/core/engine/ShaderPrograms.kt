package com.example.core.engine

import android.opengl.GLES30
import android.util.Log

object ShaderPrograms {
    private const val TAG = "NexusShaders"

    const val MESH_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;

uniform mat4 uMvp;
uniform mat4 uModel;

out vec3 vNormal;
out vec2 vTexCoord;
out vec3 vWorldPos;

void main() {
    vec4 world = uModel * vec4(aPosition, 1.0);
    vWorldPos = world.xyz;
    vNormal = normalize(mat3(uModel) * aNormal);
    vTexCoord = aTexCoord;
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

    const val MESH_FRAG = """#version 300 es
precision mediump float;
in vec3 vNormal;
in vec2 vTexCoord;
in vec3 vWorldPos;

uniform vec3 uSunDir;
uniform vec3 uBaseColor;
uniform vec3 uCameraPos;
uniform vec3 uFogColor;
uniform float uFogEnd;
uniform float uHasTexture;
uniform sampler2D uAlbedoTex;
uniform float uQualityLevel;

out vec4 fragColor;

void main() {
    vec3 albedo = uHasTexture > 0.5 ? texture(uAlbedoTex, vTexCoord).rgb * uBaseColor : uBaseColor;
    vec3 n = normalize(vNormal);
    if (!gl_FrontFacing) n = -n;
    vec3 l = normalize(uSunDir);
    float ndl = max(dot(n, l), 0.0);

    // Bright daylight hemisphere ambient lighting matching reference render V6
    float hemi = n.y * 0.5 + 0.5;
    vec3 ambient = mix(vec3(0.32, 0.36, 0.42), vec3(0.62, 0.72, 0.84), hemi);
    vec3 color = albedo * (ambient + ndl * vec3(0.75, 0.72, 0.66));

    if (uQualityLevel >= 2.0) {
        vec3 v = normalize(uCameraPos - vWorldPos);
        vec3 h = normalize(l + v);
        float spec = pow(max(dot(n, h), 0.0), 28.0) * 0.14;
        color += vec3(spec);
    }

    float dist = length(uCameraPos - vWorldPos);
    float fogFactor = clamp((dist - uFogEnd * 0.42) / max(uFogEnd * 0.58, 1.0), 0.0, 1.0);
    color = mix(color, uFogColor, fogFactor);
    fragColor = vec4(color, 1.0);
}
"""

    const val RING_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec3 aPosition;
uniform mat4 uMvp;
void main() {
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

    const val RING_FRAG = """#version 300 es
precision mediump float;
uniform vec4 uColor;
out vec4 fragColor;
void main() {
    fragColor = uColor;
}
"""

    const val SKY_VERT = """#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
out vec2 vNdc;
void main() {
    vNdc = aPos;
    gl_Position = vec4(aPos, 0.9999, 1.0);
}
"""

    const val SKY_FRAG = """#version 300 es
precision mediump float;
in vec2 vNdc;
uniform vec3 uCamForward;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uSunDir;
uniform float uTanHalfFov;
uniform float uAspect;
out vec4 fragColor;
void main() {
    vec3 dir = normalize(
        uCamForward +
        uCamRight * (vNdc.x * uAspect * uTanHalfFov) +
        uCamUp * (vNdc.y * uTanHalfFov)
    );
    float h = clamp(dir.y, -0.2, 1.0);
    vec3 horizon = vec3(0.76, 0.91, 0.97);
    vec3 zenith = vec3(0.24, 0.58, 0.88);
    vec3 groundHaze = vec3(0.64, 0.82, 0.91);
    vec3 sky = h >= 0.0
        ? mix(horizon, zenith, pow(clamp(h, 0.0, 1.0), 0.58))
        : mix(horizon, groundHaze, clamp(-h * 3.0, 0.0, 1.0));

    // Warm sun disc & soft halo matching daylight V6 atmosphere
    float sunDot = max(dot(dir, normalize(uSunDir)), 0.0);
    sky += vec3(1.0, 0.94, 0.80) * pow(sunDot, 10.0) * 0.18;
    sky += vec3(1.0, 0.98, 0.92) * smoothstep(0.996, 0.9992, sunDot) * 0.95;

    // Subtle high altitude cloud wisps
    float band = sin(dir.x * 9.0 + dir.z * 5.0) * sin(dir.z * 11.0 - dir.x * 4.0);
    float cloudMask = smoothstep(0.08, 0.42, h) * (1.0 - smoothstep(0.65, 0.95, h));
    sky = mix(sky, vec3(0.97, 0.99, 1.0), smoothstep(0.35, 0.85, band) * cloudMask * 0.20);

    fragColor = vec4(sky, 1.0);
}
"""

    fun compileProgram(vertSrc: String, fragSrc: String): Int {
        val vert = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val frag = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        if (vert == 0 || frag == 0) return 0
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vert)
        GLES30.glAttachShader(program, frag)
        GLES30.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        GLES30.glDeleteShader(vert)
        GLES30.glDeleteShader(frag)
        if (linkStatus[0] == 0) {
            Log.e(TAG, "Program link failed: ${GLES30.glGetProgramInfoLog(program)}")
            GLES30.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile failed ($type): ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
