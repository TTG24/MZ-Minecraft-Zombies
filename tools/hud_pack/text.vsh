#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft @MC@'s core/text.vsh, plus the MinecraftZombies game HUD for players without the mod (nomod-hud pack, made
// by make_hud_pack.py; the server's HudPack.java writes the HUD as the first boss bar's title).
//
// The HUD is drawn by its glyphs' shadows: their colour has the alpha @MARK_ALPHA@, which no other text has (letters and the
// shadows Minecraft gives them are solid), so players' names are never touched, whatever their colours. GUI text with
// that alpha and the HUD's mark (red ending in the bits 10, green in 01), drawn where the first boss bar's title is, is
// moved to its place on the screen; the glyphs themselves, in the one colour HudPack.HIDDEN, are left out. The rest of
// the shadow colour's low bits say where and how (HudPack.mark):
//   anchor   = blue & 3, plus (red >> 2 & 1) * 4: bottom-right 0, bottom-left 1, bottom-middle 2, top-left 3, middle 4,
//              top-middle 5, the whole screen 7
//   pulse    = red >> 3 & 1: the glyph pulses (RELOAD, a low clip)
//   shake    = green >> 2 & 3: the hit shake, 0..3
//   static   = blue >> 2 & 3: the low-health interference, 0..3
// A whole-screen glyph (the blood at the screen's edges, the red wash of a hit) is stretched over the screen instead, and
// its colour is not a colour: alpha = red >> 4 (of 15), heartbeat = green >> 4 & 3 (0 none, 1..3 ever faster),
// green >> 6 & 1: it shows only on the beat, and green >> 7 & 1: it flickers like fire (the flames of burning).
// Everything else is drawn exactly as vanilla draws it. (Glyph textures must fit a 256 x 256 font atlas page.)

#if @LIT@
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:globals.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if @LIT@
layout(location = 3) in ivec2 UV2;
#endif

#if @LIT@
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

#if @GUI@
const vec2 ANCHOR_FRAC[8] = vec2[8](@ANCHOR_FRAC@);
const vec2 ANCHOR_OFFSET[8] = vec2[8](@ANCHOR_OFFSET@);

float hash(float n) {
    return fract(sin(n * 12.9898) * 43758.5453);
}

// PlayerHud.heartbeat: two quick throbs ("lub-dub") then a rest, faster the more urgent
float heartbeat(float t, float urgency) {
    float bps = 1.0 + 1.2 * urgency;
    float phase = fract(t * bps);
    float lub = exp(-pow((phase - 0.08) / 0.05, 2.0));
    float dub = 0.7 * exp(-pow((phase - 0.30) / 0.06, 2.0));
    return clamp((lub + dub) * (0.5 + 0.5 * urgency), 0.0, 1.0);
}
#endif

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    vertexColor = Color;

#if @GUI@
    ivec3 c = ivec3(round(Color.rgb * 255.0));
    int a = int(round(Color.a * 255.0));
    float hy = viewPos.y - @HUD_TOP@;
    if (@FLAT@a == 255 && c == ivec3(@HIDDEN@) && hy >= @HUD_MIN@ && hy <= @HUD_MAX@) {
        viewPos.xy = vec2(-10000.0);
    }
    hy -= 1.0;   // (a shadow is drawn a pixel right of and below its glyph)
    if (@FLAT@a == @MARK_ALPHA@ && (c.r & 3) == 2 && (c.g & 3) == 1 && hy >= @HUD_MIN@ && hy <= @HUD_MAX@) {
        vertexColor.a = 1.0;
        float gw = 2.0 / abs(ProjMat[0][0]);
        float gh = 2.0 / abs(ProjMat[1][1]);
        // where the title starts, as the boss bar works it out: (whole GUI width / 2) - (title width / 2), in whole
        // pixels; the GUI width there is rounded up (853.33 at scale 3 on 2560 is 854), the projection's is not
        float hx = viewPos.x - 1.0 - (floor(ceil(gw - 0.01) * 0.5) - floor(@HUD_W@ * 0.5));
        int anchor = (c.b & 3) | (((c.r >> 2) & 1) << 2);
        float t = GameTime * 1200.0;   // seconds (GameTime is the day's ticks / 24000)

        if (anchor == 7) {
            // stretched over the whole screen
            viewPos.x = (hx - @FS_X@) / @FS_SIZE@ * gw;
            viewPos.y = (hy - @FS_Y@) / @FS_SIZE@ * gh;
            float alpha = float((c.r >> 4) & 15) / 15.0;
            int beatLevel = (c.g >> 4) & 3;
            float beat = beatLevel > 0 ? heartbeat(t, float(beatLevel) / 3.0) : 0.0;
            if (((c.g >> 6) & 1) == 1) {
                alpha *= beat;
            } else if (beatLevel > 0) {
                alpha *= 0.85 + 0.15 * beat;
            }
            if (((c.g >> 7) & 1) == 1) {
                // PlayerHud.renderFire's flicker
                alpha *= 0.88 + 0.12 * sin(t * 13.0) * sin(t * 7.3 + 1.0);
            }
            vertexColor = vec4(1.0, 1.0, 1.0, alpha);
        } else {
            vec2 p = ANCHOR_FRAC[anchor] * vec2(gw, gh) + ANCHOR_OFFSET[anchor] + vec2(hx, hy);
            // a screen too narrow for a bottom corner beside the hotbar: that corner goes up above the hotbar and hearts
            if ((anchor == 0 && gw < @BR_NARROW@) || (anchor == 1 && gw < @BL_NARROW@)) {
                p.y -= @LIFT@;
            }
            if (((c.r >> 3) & 1) == 1) {
                vertexColor.a *= 0.55 + 0.45 * sin(t * 9.0);
            }
            // the hit shake: a quick shudder, harder for a bigger hit (HudSway)
            float shake = float((c.g >> 2) & 3) / 3.0;
            if (shake > 0.0) {
                p += shake * vec2(5.0 * sin(t * 52.0), 3.5 * cos(t * 43.0));
            }
            // low on health: the HUD breaks into bands that waver sideways, with static and now and then a tear
            float noise = float((c.b >> 2) & 3) / 3.0;
            if (noise > 0.0) {
                // (all four corners of a glyph move together where they can, or the glyph leans: the static is per
                // glyph, and the wave rolls slowly down the screen)
                float quad = float(gl_VertexIndex / 4);
                float wave = sin(hy * 0.12 - t * 7.0) * sin(t * 1.3 + hy * 0.03);
                float fizz = hash(quad * 0.37 + floor(t * 20.0) * 17.0) - 0.5;
                float tearAt = floor(t * 3.0);
                float tear = hash(tearAt) > 0.78 && abs(floor(hy / 8.0) - floor(hash(tearAt + 3.1) * 22.0)) < 1.5 ? 5.0 : 0.0;
                p.x += noise * (1.8 * wave + 2.0 * fizz + tear * sign(hash(tearAt + 7.7) - 0.5));
            }
            viewPos.xy = p;
        }
    }
#endif

    gl_Position = ProjMat * viewPos;

#if @LIT@
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#endif
    texCoord0 = UV0;
}
