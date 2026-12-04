// Nebula sky shader for title screen
// Creates animated deep teal/purple clouds with twinkling stars

/*~version 330*/
/*~profile default*/
/*~target final */

uniform float time;
uniform vec2 resolution;

out vec4 fragColor;

// Hash function for noise
float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

// Noise function
float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float a = hash(i);
    float b = hash(i + vec2(1.0, 0.0));
    float c = hash(i + vec2(0.0, 1.0));
    float d = hash(i + vec2(1.0, 1.0));
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x;
}

// Fractal noise
float fbm(vec2 p) {
    float value = 0.0;
    float amplitude = 0.5;
    for (int i = 0; i < 6; i++) {
        value += amplitude * noise(p);
        p *= 2.0;
        amplitude *= 0.5;
    }
    return value;
}

void main() {
    vec2 uv = gl_FragCoord.xy / resolution.xy;
    uv *= 2.0 - uv.yx;
    uv = (uv - 0.5) * 2.0;
    
    float time = iTime * 0.1;
    
    // Base color - deep space
    vec3 color = vec3(0.02, 0.04, 0.1);
    
    // Nebula clouds - animated
    vec2 nebulaUV = uv * 0.8 + vec2(time * 0.02, time * 0.01);
    float n = fbm(nebulaUV * 1.5);
    n = smoothstep(0.3, 0.7, n);
    color += vec3(0.1, 0.15, 0.3) * n;
    color += vec3(0.2, 0.1, 0.4) * n * 0.5;
    color += vec3(0.3, 0.15, 0.25) * n * 0.3;
    
    // Stars
    vec2 starUV = uv * 300.0;
    float star = 0.0;
    for (int i = -2; i <= 2; i++) {
        for (int j = -2; j <= 2; j++) {
            vec2星星 = vec2(i, j);
            float d = length(starUV - star星星 - fract(sin(dot(star星星, vec2(12.9898, 78.233))) * 43758.5453));
            star += exp(-d * d * 50.0);
        }
    }
    
    // Twinkle stars
    float twinkle = sin(iTime * 2.0 + uv.x * 100.0 + uv.y * 150.0) * 0.5 + 0.5;
    float twinkleMask = smoothstep(0.8, 0.9, fbm(uv * 50.0 + time * 0.5));
    star *= mix(0.3, 1.0, twinkle * twinkleMask);
    
    color += vec3(star * 0.8);
    
    // Vignette
    float vign = 1.0 - smoothstep(0.7, 0.0, length(uv));
    color *= vign;
    
    // Parallax with mouse (would be passed as uniform)
    // For now, use subtle time-based parallax
    color += vec3(0.02) * sin(time * 0.5 + uv.x * 3.0) * 0.1;
    
    fragColor = vec4(color, 1.0);
}