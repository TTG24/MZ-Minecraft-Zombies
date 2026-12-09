#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.3's core/text.vsh, plus the MinecraftZombies player panel (nomod-hud pack, made by make_hud_pack.py):
// GUI text in the panel's colours (red, green and blue each ending in the bits 10, 01, 10: no named colour does) that
// sits where the first boss bar's title is drawn, is moved from the top middle of the screen to the bottom right corner.
// Everything else is drawn exactly as vanilla draws it.

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;

#if defined(IS_GUI)
    ivec3 c = ivec3(round(Color.rgb * 255.0));
    if ((c.r & 3) == 2 && (c.g & 3) == 1 && (c.b & 3) == 2 && viewPos.y >= @HUD_BAND_TOP@ && viewPos.y <= @HUD_BAND_BOTTOM@) {
        // the title's middle to the screen's right edge, its top to the screen's bottom (in clip space the GUI is -1..1)
        gl_Position.x += gl_Position.w;
        gl_Position.y += (ProjMat[1][1] < 0.0 ? -2.0 : 2.0) * gl_Position.w;
        // then back in by the panel's half width and height (GUI pixels)
        gl_Position += ProjMat * vec4(@HUD_SHIFT_X@, @HUD_SHIFT_Y@, 0.0, 0.0);
        // a screen too narrow for it beside the hotbar: up above the hotbar and the hunger row
        if (2.0 / abs(ProjMat[0][0]) < @HUD_NARROW@) {
            gl_Position += ProjMat * vec4(0.0, -@HUD_LIFT@, 0.0, 0.0);
        }
    }
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
    texCoord0 = UV0;
}
