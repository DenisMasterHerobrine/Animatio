#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <animatio:skinning.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;
layout(location = 6) in uvec4 Joints;
layout(location = 7) in vec4 Weights;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec4 lightMapColor;
layout(location = 4) out vec4 overlayColor;
layout(location = 5) out vec2 texCoord0;
layout(location = 6) out vec3 modelPos;

void main() {
    mat4 skin = animatio_skin_matrix(Joints, Weights);
    vec4 skinnedPos = skin * vec4(Position, 1.0);
    vec3 skinnedNormal = normalize(mat3(skin) * Normal);

    gl_Position = ProjMat * ModelViewMat * skinnedPos;

    sphericalVertexDistance = fog_spherical_distance(skinnedPos.xyz);
    cylindricalVertexDistance = fog_cylindrical_distance(skinnedPos.xyz);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, skinnedNormal, Color);
    lightMapColor = sample_lightmap(Sampler2, UV2);
    overlayColor = texelFetch(Sampler1, UV1, 0);
    texCoord0 = UV0;
    modelPos = Position;
}
