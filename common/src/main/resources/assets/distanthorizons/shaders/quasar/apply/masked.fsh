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
    mat4 uMcInvMvmProj;
    float uFadeStart;
    float uFadeEnd;
};

void main()
{
    float mcDepth = texture(uMcDepthTexture, texCoord).r;
    vec4 dh = texture(uDhColorTexture, texCoord);
    float dhDepth = texture(uDhDepthTexture, texCoord).r;
    // No LOD here: keep vanilla's sky (sun, moon, stars). Test depth, not alpha: DH's post passes (far fade, AA)
    // leave the colour target opaque over the sky, which painted the plain sky colour over the sun (sun-fix-1).
    if (dhDepth == 0.0) discard;
    
    float fade = 1.0;
    float dhDist = 1.0e30;
    if (dhDepth != 0.0)
    {
        vec4 p = uDhInvMvmProj * vec4(texCoord * 2.0 - 1.0, dhDepth, 1.0);
        dhDist = length(p.xyz / p.w);
        fade = 1.0 - smoothstep(uFadeStart, uFadeEnd, dhDist);
    }
    if (mcDepth != 0.0)
    {
        // Minecraft drew something here. Real terrain always wins (the LODs under it are its own stand-in), but a
        // cloud far behind a LOD hill must go behind it: the LOD wins only when clearly nearer (32 blocks), which
        // keeps the vanilla/LOD seam from flickering.
        if (dhDepth == 0.0) discard;
        vec4 m = uMcInvMvmProj * vec4(texCoord * 2.0 - 1.0, mcDepth, 1.0);
        float mcDist = length(m.xyz / m.w);
        if (dhDist + 32.0 >= mcDist) discard;
    }
    float a = clamp(dh.a, 0.0, 1.0) * fade;
    if (a <= 0.0) discard;
    fragColor = vec4(clamp(dh.rgb, 0.0, 1.0), a);
}
