#ifndef INSTANCING
  $input v_fogColor, v_worldPos, v_underwaterRainTimeDay
#endif

#include <bgfx_shader.sh>

#ifndef INSTANCING
  #include <newb/main.sh>
  uniform vec4 FogAndDistanceControl;
#endif

// === STAR FUNCTIONS ===
float GetStarNoise(vec2 pos) {
    return fract(sin(dot(pos, vec2(12.9898, 78.233))) * 43758.5453123);
}

vec3 RenderStars(vec3 viewPos, float VdotU) {
    vec3 wpos = normalize(viewPos * 500.0);
    vec2 starCoord = 0.85 * wpos.xz / (abs(wpos.y) + length(wpos.xz)) * 3.5;
    if (VdotU < 0.0) starCoord += 100.0;
    float starFactor = 256.0;
    starCoord = floor(starCoord * starFactor) / starFactor;

    float star = GetStarNoise(starCoord);
    star *= GetStarNoise(starCoord + 0.1);
    star *= GetStarNoise(starCoord + 0.23);
    star = max(star - 0.65, 0.0);
    star *= star;

    vec3 stars = star * vec3(0.9, 0.9, 1.0) * 1800.0;

    float VdotUM = abs(VdotU);
    float VdotUM2 = pow(1.0 - VdotUM, 2.0);
    stars *= VdotUM * VdotUM * (VdotUM2 + 0.005) + 0.005;

    return stars;
}

// === AURORA (ночная, мягко “дышит”) ===
SAMPLER2D_AUTOREG(s_NoiseVoxel);

vec3 GetAurora(vec3 vDir, float dither, int sampleCount, float dayFactor, float time) {
    // Сколько видно ночью
    float nightVisibility = smoothstep(0.45, 0.0, dayFactor);
    float VdotU = clamp(vDir.y, 0.0, 1.0);
    float visibility = sqrt(clamp(VdotU * 4.5 - 0.225, 0.0, 1.0));
    visibility *= 4.0 - VdotU * 0.9;
    if (visibility <= 0.0 || nightVisibility <= 0.0) return vec3(0.0);

    // Эффект дыхания (медленное колебание яркости)
    float breath = 0.65 + 0.35 * sin(time * 0.3);
    float hueShift = 0.5 + 0.5 * sin(time * 0.15 + 2.0); // лёгкое колебание оттенка

    vec3 aurora = vec3(0.0);
    vec3 wpos = vDir;
    wpos.xz /= max(wpos.y, 0.1);

    vec2 cameraPosM = vec2(0.0); // статично
    int sampleCountP = sampleCount + 10;

    for (int i = 0; i < sampleCount; i++) {
        float current = pow((float(i) + dither + 10.0) / float(sampleCountP), 2.0);
        vec2 planePos = wpos.xz * (0.8 + current) * 25.0 + cameraPosM;
        planePos *= 0.00045;

        float noise = texture2D(s_NoiseVoxel, planePos).r;
        noise = pow(noise, 6.0);
        noise *= texture2D(s_NoiseVoxel, planePos * 6.0).b;
        noise *= texture2D(s_NoiseVoxel, planePos * 1.0).g;

        float currentM = 1.0 - current;
        vec3 auroraColor = mix(
            vec3(0.3 + 0.2 * hueShift, 0.1, 0.6),
            vec3(0.5, 0.9 * hueShift, 1.2),
            currentM * currentM
        );

        aurora += noise * currentM * auroraColor;
    }

    aurora *= 5.2 * nightVisibility * breath;
    return aurora * visibility / float(sampleCount);
}

// === MAIN ===
void main() {
  #ifndef INSTANCING
    vec3 viewDir = normalize(v_worldPos);

    nl_environment env;
    env.end = false;
    env.nether = false;
    env.underwater = v_underwaterRainTimeDay.x > 0.5;
    env.rainFactor = v_underwaterRainTimeDay.y;
    env.dayFactor = v_underwaterRainTimeDay.w;

    nl_skycolor skycol;
    if (env.underwater) {
      skycol = nlUnderwaterSkyColors(env.rainFactor, v_fogColor.rgb);
    } else {
      skycol = nlOverworldSkyColors(env.rainFactor, v_fogColor.rgb);
    }

    vec3 skyColor = nlRenderSky(skycol, env, -viewDir, v_fogColor, v_underwaterRainTimeDay.z);

    // === Stars ===
    float starMask = (1.0 - env.rainFactor) * max(1.0 - 3.0 * max(v_fogColor.b, v_fogColor.g), 0.0);
    skyColor += starMask * RenderStars(viewDir, dot(viewDir, vec3(0.0, 1.0, 0.0)));

    // === Aurora (ночная, “дышит”) ===
    float dither = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
    const int sampleCount = 12;
    skyColor += GetAurora(viewDir, dither, sampleCount, env.dayFactor, v_underwaterRainTimeDay.z);

    // === Shooting Stars ===
    #ifdef NL_SHOOTING_STAR
        float shootingTime = fract(v_underwaterRainTimeDay.z * 0.1 + 0.05);
        skyColor += NL_SHOOTING_STAR * nlRenderShootingStar(viewDir, v_fogColor, shootingTime);
    #endif

    // === Galaxy ===
    #ifdef NL_GALAXY_STARS
        skyColor += NL_GALAXY_STARS * nlRenderGalaxy(viewDir, v_fogColor, env, v_underwaterRainTimeDay.z);
    #endif

    skyColor = colorCorrection(skyColor);
    gl_FragColor = vec4(skyColor, 1.0);

  #else
    gl_FragColor = vec4(0.0, 0.0, 0.0, 0.0);
  #endif
}