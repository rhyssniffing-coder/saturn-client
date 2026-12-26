#version 330
#extension GL_ARB_separate_shader_objects : require
uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
layout(std140) uniform SaturnWetFloorInverse { mat4 InverseViewProjection; };
layout(std140) uniform SaturnWetFloorConfig { vec4 Config; vec4 Camera; };
layout(std140) uniform SaturnWetFloorTint { vec4 Tint; };
layout(location=0) in vec2 texCoord;
layout(location=0) out vec4 fragColor;

float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1,311.7))) * 43758.5453123); }
float noise(vec2 p){
  vec2 i=floor(p), f=fract(p);
  float a=hash(i), b=hash(i+vec2(1,0)), c=hash(i+vec2(0,1)), d=hash(i+vec2(1,1));
  vec2 u=f*f*(3.0-2.0*f);
  return mix(mix(a,b,u.x)+(c-a)*u.y*(1.0-u.x)+(d-b)*u.x*u.y, 0.5, 0.0);
}
// Camera-relative position; Tint.w says whether clip depth runs from 0 to 1 or from -1 to 1.
vec3 unproject(vec2 uv, float depth){
  float z = Tint.w > 0.5 ? depth : depth * 2.0 - 1.0;
  vec4 w = InverseViewProjection * vec4(uv*2.0-1.0, z, 1.0);
  return abs(w.w) > 0.000001 ? w.xyz / w.w : vec3(0.0);
}
void main(){
  vec4 src = texture(InSampler, texCoord);
  float depth = texture(DepthSampler, texCoord).r;
  // The depth buffer is reversed: 0 is the empty sky.
  if(depth <= 0.0 || depth >= 1.0){ fragColor = src; return; }

  vec3 rel = unproject(texCoord, depth);
  vec3 world = rel + Camera.xyz;
  float dist = length(rel.xz);

  // V2: true floor mask from the surface normal (world-space derivatives),
  // instead of the old view-direction heuristic. Floors face up; walls do not.
  vec3 n = cross(dFdx(rel), dFdy(rel));
  n /= max(length(n), 1.0e-12);
  // Surfaces above eye level that face up or down are ceilings, not floors.
  float floorMask = smoothstep(0.35, 0.85, abs(n.y)) * (1.0 - step(0.0, rel.y));

  float nearMask = 1.0 - smoothstep(6.0, 40.0, dist);
  float wet = Config.y;
  float refl = Config.x;
  float rippleAmt = Config.z;
  float t = Config.w;
  float rain = clamp(Camera.w, 0.0, 1.0);

  // Ripple distortion: two frequencies drifting with time, scaled by rain.
  float n1 = noise(world.xz*0.35 + vec2(t*0.08, -t*0.05));
  float n2 = noise(world.xz*1.2 - vec2(t*0.12, t*0.07));
  float ripple = (n1-0.5)*0.004*rippleAmt + (n2-0.5)*0.002*rippleAmt*(0.5+rain);

  // Puddles: low-frequency noise thresholds into puddle patches that deepen with rain.
  float puddle = smoothstep(0.55 - 0.2*rain, 0.8 - 0.1*rain, noise(world.xz*0.13 + vec2(3.7)));

  // Reflection: two offset taps for a soft sheen, fresnel-weighted by grazing angle.
  vec2 ruv = clamp(texCoord + vec2(ripple, -abs(ripple)*1.8 - 0.002), vec2(0.001), vec2(0.999));
  vec3 reflA = texture(InSampler, vec2(ruv.x, clamp(1.0-ruv.y*0.98, 0.001, 0.999))).rgb;
  vec3 reflB = texture(InSampler, vec2(ruv.x + ripple*0.5, clamp(1.0-(ruv.y+0.004)*0.98, 0.001, 0.999))).rgb;
  vec3 reflected = mix(reflA, reflB, 0.5);
  reflected = mix(reflected, reflected * Tint.rgb, 0.15);

  float fres = clamp(1.0 - abs(normalize(rel).y), 0.0, 1.0);
  float mask = clamp(floorMask * nearMask * (wet + puddle * rain * 0.6), 0.0, 1.0);

  vec3 darkened = mix(src.rgb, src.rgb * vec3(0.72,0.76,0.82), mask * 0.55);
  vec3 outCol = mix(darkened, reflected, mask * refl * (0.3 + 0.35 * fres));
  outCol += vec3(0.06,0.07,0.09) * mask * refl * 0.08 * (0.5 + 0.5 * rain);
  fragColor = vec4(outCol, src.a);
}
