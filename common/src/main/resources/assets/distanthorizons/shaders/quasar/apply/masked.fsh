#version 330
// needed for "layout(location = 0)" required as as of MC 26.3
#extension GL_ARB_separate_shader_objects : require
// Quasar Horizons (MC 26.4): pastes the LODs into Minecraft's image after its main pass, only where Minecraft drew
// nothing (its depth is still the far value) and DH drew something. 26.4 clears the main target inside that pass, so
// DH's usual full-screen copy before it was wiped every frame. Both depth buffers are reverse-Z (far = 0).

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

uniform sampler2D uDhColorTexture;
uniform sampler2D uDhDepthTexture;
uniform sampler2D uMcDepthTexture;

void main()
{
    if (texture(uMcDepthTexture, texCoord).r != 0.0) discard; // Minecraft drew here (terrain, entities, clouds...)
    if (texture(uDhDepthTexture, texCoord).r == 0.0) discard; // no LOD here: keep vanilla's sky
    fragColor = vec4(texture(uDhColorTexture, texCoord).rgb, 1.0);
}
