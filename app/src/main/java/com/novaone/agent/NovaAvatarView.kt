package com.novaone.agent

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight procedural 3D NOVA companion. All geometry is generated locally:
 * no remote model, account, image, or paid asset is required.
 */
class NovaAvatarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {
    private val avatarRenderer = AvatarRenderer()
    init {
        setEGLContextClientVersion(2)
        setRenderer(avatarRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun setSpeaking(speaking: Boolean) {
        avatarRenderer.speaking = speaking
    }

    fun setAttention(attention: Boolean) {
        avatarRenderer.attention = attention
    }

    private class AvatarRenderer : Renderer {
        @Volatile var speaking = false
        @Volatile var attention = false
        private var program = 0
        private lateinit var sphere: Sphere
        private val projection = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private var startTime = System.nanoTime()

        private val vertexShader = """
            uniform mat4 uMvp;
            uniform mat4 uModel;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            varying vec3 vPosition;
            void main() {
                vec4 world = uModel * vec4(aPosition, 1.0);
                vPosition = world.xyz;
                vNormal = mat3(uModel) * aNormal;
                gl_Position = uMvp * vec4(aPosition, 1.0);
            }
        """.trimIndent()

        private val fragmentShader = """
            precision mediump float;
            uniform vec4 uColor;
            varying vec3 vNormal;
            varying vec3 vPosition;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 light = normalize(vec3(-0.35, 0.8, 0.65));
                float diffuse = max(dot(n, light), 0.0);
                float rim = pow(1.0 - max(dot(n, normalize(vec3(0.0, 0.0, 1.0))), 0.0), 2.0);
                float illumination = 0.42 + diffuse * 0.62 + rim * 0.10;
                gl_FragColor = vec4(uColor.rgb * illumination, uColor.a);
            }
        """.trimIndent()

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.035f, 0.065f, 0.12f, 1f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            program = createProgram(vertexShader, fragmentShader)
            sphere = Sphere(22, 28)
            startTime = System.nanoTime()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            val ratio = width.toFloat() / height.coerceAtLeast(1)
            Matrix.perspectiveM(projection, 0, 34f, ratio, 0.1f, 30f)
            Matrix.setLookAtM(view, 0, 0f, 0.1f, 7.2f, 0f, 0.0f, 0f, 0f, 1f, 0f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            if (program == 0) return
            val t = (System.nanoTime() - startTime) / 1_000_000_000.0
            val bob = sin(t * 1.7).toFloat() * 0.045f
            val breath = 1f + sin(t * 1.7).toFloat() * 0.018f
            val look = if (attention) sin(t * 0.8).toFloat() * 8f else sin(t * 0.48).toFloat() * 4f
            val talk = if (speaking) (0.5f + 0.5f * sin(t * 13.0).toFloat()) else 0f
            GLES20.glUseProgram(program)

            // Soft floor shadow.
            draw(0f, -1.72f, -0.18f, 1.05f, 0.10f, 0.42f, 0f, 0f, 0f, floatArrayOf(0.03f,0.07f,0.12f,0.48f))

            // Long chestnut hair behind the shoulders.
            val hair = floatArrayOf(0.16f, 0.075f, 0.055f, 1f)
            val hairHighlight = floatArrayOf(0.30f, 0.13f, 0.085f, 1f)
            draw(0f, 0.83f + bob, -0.27f, 0.62f, 0.86f, 0.24f, 0f, 0f, 0f, hair)
            draw(-0.49f, 0.47f + bob, -0.04f, 0.17f, 0.66f, 0.19f, 0f, 0f, -4f, hair)
            draw(0.49f, 0.47f + bob, -0.04f, 0.17f, 0.66f, 0.19f, 0f, 0f, 4f, hair)
            draw(0.30f, 0.90f + bob, -0.42f, 0.20f, 0.50f, 0.18f, 0f, 0f, 13f, hairHighlight)

            // Fully clothed modern jacket, blouse and high-waisted skirt.
            draw(0f, -0.55f + bob, 0f, 0.66f * breath, 0.84f, 0.38f, 0f, 0f, 0f, floatArrayOf(0.22f,0.29f,0.56f,1f))
            draw(-0.43f, -0.43f + bob, 0.08f, 0.22f, 0.55f, 0.29f, 0f, 0f, -5f, floatArrayOf(0.27f,0.34f,0.66f,1f))
            draw(0.43f, -0.43f + bob, 0.08f, 0.22f, 0.55f, 0.29f, 0f, 0f, 5f, floatArrayOf(0.27f,0.34f,0.66f,1f))
            draw(0f, -0.43f + bob, 0.34f, 0.34f, 0.57f, 0.075f, 0f, 0f, 0f, floatArrayOf(0.93f,0.91f,0.88f,1f))
            draw(0f, -0.09f + bob, 0.40f, 0.19f, 0.13f, 0.06f, 0f, 0f, 0f, floatArrayOf(0.10f,0.72f,0.67f,1f))
            draw(0f, -0.91f + bob, 0.02f, 0.58f, 0.32f, 0.35f, 0f, 0f, 0f, floatArrayOf(0.12f,0.17f,0.30f,1f))
            draw(0f, -0.76f + bob, 0.06f, 0.59f, 0.10f, 0.36f, 0f, 0f, 0f, floatArrayOf(0.10f,0.72f,0.67f,1f))

            // Neck and head, with subtle attention tracking.
            draw(0f, 0.32f + bob, 0f, 0.19f, 0.30f, 0.19f, 0f, 0f, 0f, floatArrayOf(0.72f,0.43f,0.31f,1f))
            draw(0f, 0.92f + bob, 0.02f, 0.58f, 0.65f, 0.48f, 0f, look, 0f, floatArrayOf(0.79f,0.53f,0.39f,1f))

            // Side locks frame the face; the cap and fringe are drawn in front.
            draw(-0.53f, 0.82f + bob, 0.19f, 0.14f, 0.49f, 0.17f, 0f, 0f, -5f, hair)
            draw(0.53f, 0.82f + bob, 0.19f, 0.14f, 0.49f, 0.17f, 0f, 0f, 5f, hair)
            draw(0f, 1.30f + bob, -0.005f, 0.59f, 0.28f, 0.50f, 0f, look, 0f, hair)
            draw(-0.25f, 1.19f + bob, 0.425f, 0.25f, 0.16f, 0.08f, 0f, look, -13f, hair)
            draw(0.04f, 1.26f + bob, 0.43f, 0.22f, 0.13f, 0.07f, 0f, look, 8f, hairHighlight)
            draw(0.31f, 1.18f + bob, 0.42f, 0.19f, 0.16f, 0.08f, 0f, look, 18f, hair)

            // Eyes, lashes, pupils, brows and an animated speaking mouth.
            val eyeY = 0.99f + bob
            val blink = if (t % 4.7 > 4.55) 0.18f else 1f
            draw(-0.205f, eyeY, 0.438f, 0.095f, 0.12f * blink, 0.045f, 0f, 0f, 0f, floatArrayOf(0.96f,0.98f,1f,1f))
            draw(0.205f, eyeY, 0.438f, 0.095f, 0.12f * blink, 0.045f, 0f, 0f, 0f, floatArrayOf(0.96f,0.98f,1f,1f))
            draw(-0.19f + look * 0.001f, eyeY, 0.479f, 0.038f, 0.055f * blink, 0.022f, 0f, 0f, 0f, floatArrayOf(0.08f,0.16f,0.23f,1f))
            draw(0.22f + look * 0.001f, eyeY, 0.479f, 0.038f, 0.055f * blink, 0.022f, 0f, 0f, 0f, floatArrayOf(0.08f,0.16f,0.23f,1f))
            draw(-0.20f, 1.17f + bob, 0.44f, 0.12f, 0.035f, 0.035f, 0f, 0f, -5f, floatArrayOf(0.24f,0.16f,0.14f,1f))
            draw(0.20f, 1.17f + bob, 0.44f, 0.12f, 0.035f, 0.035f, 0f, 0f, 5f, floatArrayOf(0.24f,0.16f,0.14f,1f))
            draw(0f, 0.86f + bob, 0.49f, 0.045f, 0.055f, 0.035f, 0f, 0f, 0f, floatArrayOf(0.66f,0.39f,0.30f,1f))
            draw(0f, 0.73f + bob, 0.475f, 0.075f, 0.035f + talk * 0.065f, 0.025f, 0f, 0f, 0f, floatArrayOf(0.58f,0.16f,0.24f,1f))

            // Small earrings and a simple hair clip.
            draw(-0.61f, 0.83f + bob, 0.17f, 0.045f, 0.07f, 0.045f, 0f, 0f, 0f, floatArrayOf(0.88f,0.68f,0.32f,1f))
            draw(0.61f, 0.83f + bob, 0.17f, 0.045f, 0.07f, 0.045f, 0f, 0f, 0f, floatArrayOf(0.88f,0.68f,0.32f,1f))
            draw(0.42f, 1.39f + bob, 0.22f, 0.07f, 0.035f, 0.035f, 0f, 0f, -18f, floatArrayOf(0.10f,0.72f,0.67f,1f))

            // Sleeves, forearms and gentle conversational gestures.
            val swing = sin(t * if (speaking) 5.5 else 1.2).toFloat()
            draw(-0.72f, -0.40f + bob, 0f, 0.21f, 0.47f, 0.22f, 0f, 0f, -12f + swing * if (speaking) 20f else 5f, floatArrayOf(0.25f,0.32f,0.64f,1f))
            draw(0.72f, -0.40f + bob, 0f, 0.21f, 0.47f, 0.22f, 0f, 0f, 12f - swing * if (speaking) 20f else 5f, floatArrayOf(0.25f,0.32f,0.64f,1f))
            draw(-0.83f, -0.94f + bob, 0.02f, 0.15f, 0.24f, 0.15f, 0f, 0f, 0f, floatArrayOf(0.72f,0.43f,0.31f,1f))
            draw(0.83f, -0.94f + bob, 0.02f, 0.15f, 0.24f, 0.15f, 0f, 0f, 0f, floatArrayOf(0.72f,0.43f,0.31f,1f))
            // Legs and shoes.
            draw(-0.30f, -1.43f + bob, 0f, 0.25f, 0.54f, 0.27f, 0f, 0f, swing * 2f, floatArrayOf(0.12f,0.19f,0.31f,1f))
            draw(0.30f, -1.43f + bob, 0f, 0.25f, 0.54f, 0.27f, 0f, 0f, -swing * 2f, floatArrayOf(0.12f,0.19f,0.31f,1f))
            draw(-0.30f, -1.78f + bob, 0.12f, 0.28f, 0.16f, 0.38f, 0f, 0f, 0f, floatArrayOf(0.07f,0.10f,0.17f,1f))
            draw(0.30f, -1.78f + bob, 0.12f, 0.28f, 0.16f, 0.38f, 0f, 0f, 0f, floatArrayOf(0.07f,0.10f,0.17f,1f))
        }

        private fun draw(
            x: Float, y: Float, z: Float,
            sx: Float, sy: Float, sz: Float,
            rx: Float, ry: Float, rz: Float,
            color: FloatArray
        ) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, x, y, z)
            Matrix.rotateM(model, 0, ry, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, rz, 0f, 0f, 1f)
            Matrix.rotateM(model, 0, rx, 1f, 0f, 0f)
            Matrix.scaleM(model, 0, sx, sy, sz)
            Matrix.multiplyMM(mvp, 0, view, 0, model, 0)
            Matrix.multiplyMM(mvp, 0, projection, 0, mvp, 0)

            val position = GLES20.glGetAttribLocation(program, "aPosition")
            val normal = GLES20.glGetAttribLocation(program, "aNormal")
            val mvpHandle = GLES20.glGetUniformLocation(program, "uMvp")
            val modelHandle = GLES20.glGetUniformLocation(program, "uModel")
            val colorHandle = GLES20.glGetUniformLocation(program, "uColor")
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
            GLES20.glUniformMatrix4fv(modelHandle, 1, false, model, 0)
            GLES20.glUniform4fv(colorHandle, 1, color, 0)
            sphere.positions.position(0)
            GLES20.glEnableVertexAttribArray(position)
            GLES20.glVertexAttribPointer(position, 3, GLES20.GL_FLOAT, false, 0, sphere.positions)
            sphere.normals.position(0)
            GLES20.glEnableVertexAttribArray(normal)
            GLES20.glVertexAttribPointer(normal, 3, GLES20.GL_FLOAT, false, 0, sphere.normals)
            sphere.indices.position(0)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, sphere.indexCount, GLES20.GL_UNSIGNED_SHORT, sphere.indices)
            GLES20.glDisableVertexAttribArray(position)
            GLES20.glDisableVertexAttribArray(normal)
        }

        private fun createProgram(vertex: String, fragment: String): Int {
            fun compile(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source)
                GLES20.glCompileShader(shader)
                val status = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
                check(status[0] == GLES20.GL_TRUE) { GLES20.glGetShaderInfoLog(shader) }
                return shader
            }
            val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
            val linked = GLES20.glCreateProgram()
            GLES20.glAttachShader(linked, vs)
            GLES20.glAttachShader(linked, fs)
            GLES20.glLinkProgram(linked)
            val status = IntArray(1)
            GLES20.glGetProgramiv(linked, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] == GLES20.GL_TRUE) { GLES20.glGetProgramInfoLog(linked) }
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return linked
        }
    }

    private class Sphere(rows: Int, columns: Int) {
        val positions: FloatBuffer
        val normals: FloatBuffer
        val indices: ShortBuffer
        val indexCount: Int

        init {
            val vertices = ArrayList<Float>()
            val faces = ArrayList<Short>()
            for (row in 0..rows) {
                val v = row.toFloat() / rows
                val phi = (Math.PI * v).toFloat()
                for (column in 0..columns) {
                    val u = column.toFloat() / columns
                    val theta = (2.0 * Math.PI * u).toFloat()
                    val x = (-cos(theta) * sin(phi)).toFloat()
                    val y = cos(phi).toFloat()
                    val z = (sin(theta) * sin(phi)).toFloat()
                    vertices.add(x); vertices.add(y); vertices.add(z)
                }
            }
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val first = (row * (columns + 1) + column).toShort()
                    val second = (first.toInt() + columns + 1).toShort()
                    faces.add(first); faces.add(second); faces.add((first.toInt() + 1).toShort())
                    faces.add(second); faces.add((second.toInt() + 1).toShort()); faces.add((first.toInt() + 1).toShort())
                }
            }
            val vertexArray = FloatArray(vertices.size) { vertices[it] }
            positions = ByteBuffer.allocateDirect(vertexArray.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertexArray); position(0) }
            normals = ByteBuffer.allocateDirect(vertexArray.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertexArray); position(0) }
            val indexArray = ShortArray(faces.size) { faces[it] }
            indices = ByteBuffer.allocateDirect(indexArray.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(indexArray); position(0) }
            indexCount = indexArray.size
        }
    }
}
