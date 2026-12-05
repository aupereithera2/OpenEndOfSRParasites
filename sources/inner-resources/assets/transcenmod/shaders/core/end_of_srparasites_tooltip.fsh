#version 150

uniform sampler2D Sampler0;
uniform float Time;
uniform float Mode;
uniform vec2 ScreenSize;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

#define MAX_STEPS 56

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float hash31(vec3 p3) {
    p3 = fract(p3 * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + vec2(1.0, 0.0)), f.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), f.x),
        f.y
    );
}

float interferenceStreaks(vec2 fragPx, float t) {
    float band = floor(fragPx.y * 0.5);
    float slot = floor(t * 22.0 + hash31(vec3(band, 1.0, 0.0)) * 5.0);
    float start = floor(fragPx.x / 160.0);
    float seed = hash31(vec3(band, start, slot));
    if (seed > 0.0018) return 0.0;
    float along = fract(fragPx.x / 160.0);
    float len = 0.20 + hash31(vec3(band, start, slot + 3.0)) * 0.65;
    if (along > len) return 0.0;
    return smoothstep(0.0, 0.08, along) * smoothstep(len, len - 0.08, along);
}

vec3 renderTvNoSignal(vec2 uv, vec2 fragPx) {
    vec2 d = uv - 0.5;
    vec2 cuv = 0.5 + d * (1.0 + 0.14 * dot(d, d)) / (1.0 + 0.14 * 0.5);

    float tearBand = smoothstep(0.06, 0.0, abs(fract(cuv.y + Time * 0.72) - 0.5));
    float tearShift = (hash11(floor(cuv.y * 96.0) + floor(Time * 40.0)) - 0.5) * 0.08 * tearBand;
    vec2 sp = floor((cuv + vec2(tearShift, 0.0)) * ScreenSize * 0.5);

    float tFrame = floor(Time * 36.0);
    float snow = hash31(vec3(sp, tFrame));
    float coarse = hash31(vec3(floor(sp / 4.0), tFrame + 13.0));
    float lum = mix(snow, step(0.5, coarse), 0.26);

    vec3 col = vec3(lum * 0.94, lum * 0.96, lum);
    float redSpike = step(0.955, hash11(floor(cuv.y * 42.0) + tFrame * 1.7));
    col = mix(col, vec3(0.92, 0.12, 0.10), redSpike * 0.40);

    float humBar = 0.78 + 0.22 * sin(cuv.y * 6.2832 * 2.0 - Time * 12.0);
    float scan = 0.5 + 0.5 * cos(fragPx.y * 6.2832 / 3.0);
    col *= humBar * (1.0 - 0.18 * (1.0 - scan));
    col *= 1.0 - 0.45 * pow(length(d) * 1.41, 2.4);
    return clamp(col, 0.0, 1.0);
}

int posMod48(int v) {
    int m = v % 48;
    return m < 0 ? m + 48 : m;
}

int fetchTiledSave(ivec3 p) {
    if (p.y < 0 || p.y >= 32) return 0;
    int segZ = int(floor(float(p.z) / 48.0));
    int lz = posMod48(p.z);
    if ((segZ & 1) != 0) lz = 47 - lz;
    int lx = posMod48(abs(p.x) + 30 + (segZ & 3) * 11);
    int col = p.y & 7;
    int row = p.y >> 3;
    vec4 tex = texelFetch(Sampler0, ivec2(col * 48 + lx, row * 48 + lz), 0);
    return int(tex.r * 255.0 + 0.5);
}

int mapVoxel(ivec3 p) {
    if (p.y < 0) return 1;
    if (p.y > 32) return 0;

    if (p.y == 0) {
        int sm0 = fetchTiledSave(p);
        if (sm0 >= 1 && sm0 <= 6) return sm0;
        float r = hash21(vec2(p.xz));
        if (r > 0.76) return 5;
        if (r > 0.50) return 2;
        return 1;
    }

    int ax = abs(p.x);
    if (ax <= 2) {

        if (p.y == 1 && hash21(vec2(p.xz) * 1.19 + 2.7) > (ax == 0 ? 0.38 : 0.16)) return 9;
        return 0;
    }

    int sm = fetchTiledSave(p);
    if (sm > 0) return sm;

    if (p.y == 1 && hash21(vec2(p.xz) * 1.37 + 4.3) > 0.14) return 9;

    int cellX = int(floor(float(p.x) / 8.0));
    int cellZ = int(floor(float(p.z) / 8.0));
    vec2 cell = vec2(float(cellX), float(cellZ));
    float seed = hash21(cell + vec2(17.1, 31.7));
    if (seed > 0.56) {
        int tx = cellX * 8 + 2 + int(floor(hash21(cell + 2.3) * 4.0));
        int tz = cellZ * 8 + 2 + int(floor(hash21(cell + 6.9) * 4.0));
        if (abs(tx) >= 3) {
            int dx = p.x - tx;
            int dz = p.z - tz;
            int topY = 8 + int(floor(hash21(cell + 5.1) * 11.0));
            if (dx == 0 && dz == 0 && p.y <= topY) return (p.y >= topY - 2) ? 4 : 3;
            if (p.y >= 4 && p.y <= topY + 1 && (p.y == topY - 1 || p.y == topY - 4)) {
                if ((abs(dx) <= 2 && dz == 0) || (abs(dz) <= 2 && dx == 0)) return 4;
            }
            if (seed > 0.89 && p.y == 3 && dx == (p.x > 0 ? -1 : 1) && dz == 0) {
                return (seed > 0.945) ? 7 : 8;
            }
        }
    }

    return 0;
}

void getMaterial(int mat, vec3 pos, vec3 nor, out vec3 albedo, out vec3 emissive) {
    vec2 uv = (abs(nor.y) > 0.5) ? pos.xz : ((abs(nor.x) > 0.5) ? pos.zy : pos.xy);
    vec2 px = floor(fract(uv) * 16.0);
    float h = hash21(px + vec2(float(mat) * 41.0, floor(pos.x * 3.0 + pos.z * 11.0)));
    float grain = 0.70 + 0.45 * h;
    emissive = vec3(0.0);

    if (mat == 1) {
        albedo = vec3(0.11, 0.055, 0.055) * grain;
        if (h > 0.84) albedo = vec3(0.38, 0.04, 0.05);
    } else if (mat == 2) {
        albedo = mix(vec3(0.12, 0.07, 0.07), vec3(0.30, 0.04, 0.05), step(0.45, h)) * grain;
    } else if (mat == 3) {
        float bark = 0.60 + 0.40 * sin(px.x * 1.7 + hash21(vec2(px.x, 3.0)) * 3.0);
        albedo = mix(vec3(0.14, 0.045, 0.045), vec3(0.36, 0.075, 0.06), step(0.54, h)) * bark;
    } else if (mat == 4) {
        albedo = vec3(0.22, 0.06, 0.06) * grain;
    } else if (mat == 5) {
        albedo = vec3(0.12, 0.08, 0.075) * grain;
        if (h > 0.82) albedo = vec3(0.42, 0.30, 0.22);
    } else if (mat == 6) {
        albedo = vec3(0.30, 0.10, 0.09) * grain;
        emissive = vec3(0.14, 0.015, 0.02);
    } else if (mat == 7) {
        float pulse = 0.82 + 0.22 * sin(Time * 2.6 + pos.z * 0.4);
        albedo = vec3(0.92, 0.72, 0.70);
        emissive = vec3(0.95, 0.22, 0.20) * pulse;
    } else if (mat == 8) {
        float pulse = 0.82 + 0.22 * sin(Time * 3.0 + pos.z * 0.5);
        albedo = vec3(0.886, 0.886, 0.376);
        emissive = vec3(0.90, 0.88, 0.22) * pulse;
    } else if (mat == 9) {

        float tip = clamp(fract(pos.y), 0.0, 1.0);
        float streak = 0.55 + 0.45 * sin(px.x * 1.6 + Time * 1.4 + pos.z);
        albedo = mix(vec3(0.12, 0.012, 0.015), vec3(0.68, 0.085, 0.07), tip * streak);
        emissive = vec3(0.06, 0.006, 0.006) * tip;
    } else {
        albedo = vec3(0.10, 0.06, 0.06) * grain;
    }
}

bool castVoxelRay(vec3 ro, vec3 rd, out float outT, out vec3 outNor, out int outMat, out ivec3 outVoxel) {
    ivec3 pos = ivec3(floor(ro));
    vec3 safeRd = vec3(
        abs(rd.x) < 1e-5 ? 1e-5 : rd.x,
        abs(rd.y) < 1e-5 ? 1e-5 : rd.y,
        abs(rd.z) < 1e-5 ? 1e-5 : rd.z
    );
    vec3 invRd = 1.0 / safeRd;
    vec3 stepSign = sign(safeRd);
    ivec3 stepI = ivec3(stepSign);
    vec3 sideDist = (vec3(pos) - ro + 0.5 + stepSign * 0.5) * invRd;
    vec3 deltaDist = abs(invRd);
    vec3 mask = vec3(0.0);

    for (int i = 0; i < MAX_STEPS; i++) {
        int m = mapVoxel(pos);
        if (m > 0) {
            vec3 mini = (vec3(pos) - ro + 0.5 - 0.5 * stepSign) * invRd;
            float th = max(0.0, max(mini.x, max(mini.y, mini.z)));
            if (th > 26.0) break;
            if (m == 9) {
                vec3 hp = ro + rd * th;

                float sway = sin(Time * 1.45 + float(pos.x) * 0.55 + float(pos.z) * 0.42) * 0.16 * fract(hp.y);
                vec2 f = fract(hp.xz + vec2(sway, -sway * 0.6)) - 0.5;
                if (min(abs(f.x), abs(f.y)) < 0.25) {
                    outT = th;
                    outNor = -mask * stepSign;
                    if (dot(outNor, outNor) < 0.5) outNor = vec3(0.0, 1.0, 0.0);
                    outMat = m;
                    outVoxel = pos;
                    return true;
                }
            } else {
                outT = th;
                outNor = -mask * stepSign;
                if (dot(outNor, outNor) < 0.5) outNor = vec3(0.0, 1.0, 0.0);
                outMat = m;
                outVoxel = pos;
                return true;
            }
        }
        mask = step(sideDist.xyz, sideDist.yzx) * step(sideDist.xyz, sideDist.zxy);
        sideDist += mask * deltaDist;
        pos += ivec3(mask) * stepI;
        if (pos.y < -1 && rd.y < 0.0) break;
        if (pos.y > 26 && rd.y > 0.0) break;
    }
    outT = -1.0;
    outNor = vec3(0.0, 1.0, 0.0);
    outMat = 0;
    outVoxel = ivec3(0);
    return false;
}

vec3 renderLevel7ParasiteHorror(vec2 cuv, float aspect) {
    vec2 p = vec2((cuv.x * 2.0 - 1.0) * aspect, (1.0 - cuv.y) * 2.0 - 1.0);

    float walkZ = Time * 1.45;
    float bobY = 0.055 * sin(walkZ * 1.15);
    vec3 ro = vec3(0.0, 2.05 + bobY, walkZ);
    vec3 ta = ro + vec3(0.18 * sin(Time * 0.17), -0.14, 12.0);

    float roll = 0.015 * sin(walkZ * 0.57);
    vec3 ww = normalize(ta - ro);
    vec3 uu = normalize(cross(vec3(sin(roll), cos(roll), 0.0), ww));
    vec3 vv = normalize(cross(ww, uu));
    vec3 rd = normalize(p.x * uu + p.y * vv + 1.45 * ww);

    vec3 fogVoid = vec3(0.085, 0.010, 0.012);
    float up = clamp(rd.y, 0.0, 1.0);
    float darkCloud = noise2(rd.xz / (max(rd.y, 0.08) + 0.25) * 1.8 + vec2(Time * 0.015, 0.0));
    vec3 skyCol = mix(fogVoid, vec3(0.032, 0.004, 0.005), smoothstep(0.0, 0.55, up));
    skyCol += vec3(0.045, 0.005, 0.006) * darkCloud * smoothstep(0.02, 0.35, up);

    float t; vec3 nor; int mat; ivec3 vox;
    bool hit = castVoxelRay(ro, rd, t, nor, mat, vox);

    vec3 col = skyCol;
    if (hit) {
        vec3 hitPos = ro + rd * t;
        vec3 albedo, emissive;
        getMaterial(mat, hitPos, nor, albedo, emissive);

        ivec3 upN = vox + ivec3(floor(nor + 0.5));
        ivec3 t1 = (abs(nor.y) > 0.5) ? ivec3(1, 0, 0) : ivec3(0, 1, 0);
        ivec3 t2 = (abs(nor.z) > 0.5) ? ivec3(1, 0, 0) : ivec3(0, 0, 1);
        float occ = 0.0;
        if (mapVoxel(upN + t1) > 0) occ += 1.0;
        if (mapVoxel(upN - t1) > 0) occ += 1.0;
        if (mapVoxel(upN + t2) > 0) occ += 1.0;
        if (mapVoxel(upN - t2) > 0) occ += 1.0;
        float ao = 1.0 - occ * 0.18;

        float nearAura = exp(-t * 0.135);
        float faceShade = 0.55 + 0.45 * max(dot(nor, normalize(vec3(-0.2, 0.85, -0.5))), 0.0);
        vec3 dimLight = (vec3(0.28, 0.07, 0.07) + vec3(0.75, 0.22, 0.18) * nearAura) * faceShade * ao;

        col = albedo * dimLight + emissive * (0.35 + 0.65 * exp(-t * 0.08));

        float chokeFog = smoothstep(4.0, 22.5, t);
        chokeFog = chokeFog * chokeFog * (3.0 - 2.0 * chokeFog);
        col = mix(col, fogVoid, clamp(chokeFog, 0.0, 1.0));
    }

    return clamp(col, 0.0, 1.0);
}

void main() {
    if (Mode < 0.5) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    vec2 fragPx = texCoord0 * ScreenSize;

    if (Mode < 1.5) {
        fragColor = vec4(renderTvNoSignal(texCoord0, fragPx), 1.0);
        return;
    }

    float aspect = ScreenSize.x / max(ScreenSize.y, 1.0);
    vec2 d = texCoord0 - 0.5;
    float r2 = dot(d, d);
    vec2 cuv = 0.5 + d * (1.0 + 0.14 * r2) / (1.0 + 0.14 * 0.5);

    vec3 col = renderLevel7ParasiteHorror(cuv, aspect);

    float luma = dot(col, vec3(0.299, 0.587, 0.114));
    col = mix(col, luma * vec3(1.18, 0.62, 0.60), 0.18);

    float edgeBoost = smoothstep(0.18, 0.65, length(d));
    col.r = clamp(col.r * (1.0 + 0.12 * edgeBoost), 0.0, 1.0);
    col.b = clamp(col.b * (1.0 - 0.10 * edgeBoost), 0.0, 1.0);

    col += (hash31(vec3(fragPx, floor(Time * 24.0))) - 0.5) * 0.075 * (0.35 + 0.65 * clamp(luma * 4.0, 0.0, 1.0));

    float scan = 0.5 + 0.5 * cos(fragPx.y * 6.2832 / 3.0);
    col *= 1.0 - 0.14 * (1.0 - scan);
    int stripe = int(mod(fragPx.x, 3.0));
    vec3 phosphor = (stripe == 0) ? vec3(1.0, 0.88, 0.88) : ((stripe == 1) ? vec3(0.88, 1.0, 0.88) : vec3(0.88, 0.88, 1.0));
    col *= phosphor * 1.08;

    col = mix(col, vec3(0.95, 0.86, 0.86), interferenceStreaks(fragPx, Time) * 0.42);

    col *= 1.0 - 0.52 * pow(length(d) * 1.41, 2.3);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
