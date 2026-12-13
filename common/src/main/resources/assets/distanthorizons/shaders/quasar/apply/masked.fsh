#version 330
// needed for "layout(location = 0)" required as as of MC 26.3
#extension GL_ARB_separate_shader_objects : require
// Quasar Horizons (MC 26.4): pastes the LODs into Minecraft's image after its main pass, only where Minecraft drew
// nothing (its depth is still the far value). 26.4 clears the main target inside that pass, so DH's usual copy before
// it was wiped every frame, and DH's far fade (which blends with Minecraft's image) read last frame's leftovers there
// (cyan/magenta speckles on LOD clouds and the far edge). Here the LODs are alpha-blended over the real sky, with the
// far fade folded into the alpha. Both depth buffers are reverse-Z (far = 0), depth range 0..1.

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

uniform sampler2D uDhColorTexture;
uniform sampler2D uDhDepthTexture;
uniform sampler2D uMcDepthTexture;

layout (std140) uniform maskedApplyUniformBlock
{
    mat4 uDhInvMvmProj;
    float uFadeStart;
    float uFadeEnd;
};

void main()
{
    if (texture(uMcDepthTexture, texCoord).r != 0.0) discard; // Minecraft drew here (terrain, entities, clouds...)
    vec4 dh = texture(uDhColorTexture, texCoord);
    float dhDepth = texture(uDhDepthTexture, texCoord).r;
    if (dh.a <= 0.0 && dhDepth == 0.0) discard; // no LOD here: keep vanilla's sky
    
    float fade = 1.0;
    if (dhDepth != 0.0)
    {
        vec4 p = uDhInvMvmProj * vec4(texCoord * 2.0 - 1.0, dhDepth, 1.0);
        float dist = length(p.xyz / p.w);
        fade = 1.0 - smoothstep(uFadeStart, uFadeEnd, dist);
    }
    float a = clamp(dh.a, 0.0, 1.0) * fade;
    if (a <= 0.0) discard;
    fragColor = vec4(clamp(dh.rgb, 0.0, 1.0), a);
}
