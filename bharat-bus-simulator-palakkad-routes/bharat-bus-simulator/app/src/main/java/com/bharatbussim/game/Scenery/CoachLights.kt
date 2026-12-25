package com.bharatbussim.game.scenery

import android.opengl.GLES30
import com.bharatbussim.game.model.GhatSurface
import com.bharatbussim.game.model.HeadlightBeamMode
import com.bharatbussim.game.model.Vec3
import kotlin.math.cos
import kotlin.math.sin

/** One pair of lamps shared by the material passes, independent of the active camera. */
internal class CoachLights {
    // Two vec4 uniforms. The first holds the midpoint of the lenses and the
    // beam setting, the second the horizontal forward vector and climb rate.
    private val data = FloatArray(8)
    val setting get() = data[3]

    fun update(pos: Vec3, yaw: Float, mode: HeadlightBeamMode) {
        data[3] = when (mode) {
            HeadlightBeamMode.Off -> 0f
            HeadlightBeamMode.Low -> 1f
            HeadlightBeamMode.High -> 2f
        }
        if (mode == HeadlightBeamMode.Off) return
        val x = sin(yaw)
        val z = cos(yaw)
        val front = GhatSurface.height(pos.x + 4f*x, pos.z + 4f*z, pos.y)
        val rear = GhatSurface.height(pos.x - 4f*x, pos.z - 4f*z, pos.y)
        val grade = if (front != null && rear != null) ((front-rear)/8f).coerceIn(-.12f,.12f) else 0f
        data[0] = pos.x + 5.85f*x
        data[1] = pos.y + .91f + 5.85f*grade
        data[2] = pos.z + 5.85f*z
        data[4] = x
        data[5] = z
        data[6] = grade
    }

    fun bind(location: Int) {
        if (location >= 0) GLES30.glUniform4fv(location, 2, data, 0)
    }

    companion object {
        fun density(eye: Vec3, seconds: Float): Float {
            if (eye.z > -6000f || eye.x <= 11800f) return 0f
            val foothills = ((eye.x - 11800f)/1200f).coerceIn(0f,1f)
            val altitude = ((eye.y - 12f)/275f).coerceIn(0f,1f)
            val bank = sin(eye.x*.008f + eye.z*.005f + seconds*.041f)
            return foothills * (.38f + .52f*altitude + .10f*bank)
        }

        const val MIST = """
uniform float uHillMist;
float cloudOpacity(float metres) {
    float depth = min(6.0, max(metres - 7.0, 0.0) * uHillMist * .026);
    return 1.0 - exp(-depth * (.55 + depth * .45));
}
"""

        const val BEAM = """
uniform highp vec4 uBeam[2];
float headlamp(highp vec3 world) {
    if (uBeam[0].w < .5) return 0.0;
    highp vec3 delta = world - uBeam[0].xyz;
    highp vec2 axis = uBeam[1].xy;
    float ahead = dot(delta.xz,axis);
    if (ahead < .05 || ahead > 88.0) return 0.0;
    float high = step(1.5,uBeam[0].w);
    float up = delta.y - ahead*uBeam[1].z;
    float side = dot(delta.xz,vec2(axis.y,-axis.x));
    // Dipped lamps illuminate more of the left verge and keep a low cut-off
    // across the opposing lane. Each reflector has a core and softer spill.
    float cutoff = ahead*mix(-.018,.037,high) + (1.0-high)*clamp(-side*.12,0.0,.44);
    float vertical = (1.0-smoothstep(cutoff-.14,cutoff+.22+.012*ahead,up))
                   * smoothstep(-.9-ahead*.34,-.58-ahead*.09,up);
    float width = .58 + ahead*mix(.23,.135,high);
    vec2 d = (side-vec2(-.94-.055*ahead,.94+.016*ahead))/width;
    vec2 power = exp2(-d*d*1.65);
    float spill = 1.0-smoothstep(.3,1.8,abs(side)/width);
    float beam = dot(power,vec2(.62)) + .18*spill;
    float reach = mix(46.0,84.0,high);
    float falloff = 1.0-smoothstep(reach*.46,reach,ahead);
    return beam*vertical*falloff*smoothstep(.15,2.8,ahead)
         / (1.0 + ahead*(.009+.012*uHillMist));
}
vec3 lightSurface(highp vec3 world, vec3 normal, vec3 base, float gain) {
    float beam = headlamp(world);
    if (beam <= .0) return vec3(0.0);
    float facing = clamp(.42+.58*normal.y-.54*dot(normal.xz,uBeam[1].xy),.05,1.0);
    vec3 tungsten = vec3(1.0,.916,.761);
    float strength = mix(.58,1.56,uHillMist)*gain;
    return tungsten * (base + vec3(.022)) * (beam*facing*strength);
}
"""
    }
}
