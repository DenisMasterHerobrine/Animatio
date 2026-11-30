#ifndef ANIMATIO_SKINNING_GLSL
#define ANIMATIO_SKINNING_GLSL

// 3 vec4 texels per affine 3x4 bone matrix (row 0, row 1, row 2).
uniform samplerBuffer AnimatioBones;
uniform samplerBuffer AnimatioMorphs;
uniform samplerBuffer AnimatioMorphWeights;

mat4 animatio_bone(int index) {
    int b = index * 3;
    return transpose(mat4(
        texelFetch(AnimatioBones, b),
        texelFetch(AnimatioBones, b + 1),
        texelFetch(AnimatioBones, b + 2),
        vec4(0.0, 0.0, 0.0, 1.0)
    ));
}

mat4 animatio_skin_matrix(uvec4 joints, vec4 weights) {
    mat4 skin = animatio_bone(int(joints.x)) * weights.x;
    if (weights.y > 0.0) skin += animatio_bone(int(joints.y)) * weights.y;
    if (weights.z > 0.0) skin += animatio_bone(int(joints.z)) * weights.z;
    if (weights.w > 0.0) skin += animatio_bone(int(joints.w)) * weights.w;
    return skin;
}

void animatio_apply_morph(int morphBase, int morphTargets, int morphVertices, int localVertex, int weightOffset,
                          inout vec3 pos, inout vec3 normal) {
    if (morphBase < 0) return;
    for (int t = 0; t < morphTargets; t++) {
        int slot = weightOffset + t;
        vec4 packed = texelFetch(AnimatioMorphWeights, slot >> 2);
        int comp = slot & 3;
        float w = comp == 0 ? packed.x : comp == 1 ? packed.y : comp == 2 ? packed.z : packed.w;
        if (w != 0.0) {
            int texel = morphBase + (t * morphVertices + localVertex) * 2;
            pos += texelFetch(AnimatioMorphs, texel).xyz * w;
            normal += texelFetch(AnimatioMorphs, texel + 1).xyz * w;
        }
    }
}

#endif
