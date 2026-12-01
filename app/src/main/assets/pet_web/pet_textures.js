(function (root) {
  'use strict';

  function makeRng(seed) {
    var s = (seed % 2147483647 + 2147483647) % 2147483647 || 1;
    return function () { s = (s * 16807) % 2147483647; return (s - 1) / 2147483646; };
  }
  function clamp01(v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }
  function smoothstep(e0, e1, x) { var t = clamp01((x - e0) / (e1 - e0)); return t * t * (3 - 2 * t); }

  function hexToRgb(hex) {
    if (typeof hex === 'number') return [(hex >> 16) & 255, (hex >> 8) & 255, hex & 255];
    var s = String(hex || '#FFFFFF').replace('#', '');
    if (s.length === 3) s = s[0] + s[0] + s[1] + s[1] + s[2] + s[2];
    var n = parseInt(s, 16) || 0;
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }

  function blendRgb(dst, idx, r, g, b, alpha) {
    var a = clamp01(alpha);
    if (a <= 0) return;
    var inv = 1 - a;
    dst[idx] = Math.round(dst[idx] * inv + r * a);
    dst[idx + 1] = Math.round(dst[idx + 1] * inv + g * a);
    dst[idx + 2] = Math.round(dst[idx + 2] * inv + b * a);
  }

  function lerpRgb(c1, c2, t) {
    var k = clamp01(t);
    return [c1[0] + (c2[0] - c1[0]) * k, c1[1] + (c2[1] - c1[1]) * k, c1[2] + (c2[2] - c1[2]) * k];
  }

  function pixelsToTexture(THREE, pixels, w, h, opts) {
    var options = opts || {};
    var tex;
    if (typeof document !== 'undefined' && document.createElement) {
      var canvas = document.createElement('canvas');
      canvas.width = w; canvas.height = h;
      var ctx = canvas.getContext('2d');
      var imgData = ctx.createImageData(w, h);
      imgData.data.set(pixels);
      ctx.putImageData(imgData, 0, 0);
      tex = new THREE.CanvasTexture(canvas);
    } else {
      tex = new THREE.DataTexture(pixels, w, h, THREE.RGBAFormat);
      tex.flipY = true;
    }
    if (options.srgb && THREE.sRGBEncoding !== undefined) tex.encoding = THREE.sRGBEncoding;
    if (options.repeat) {
      tex.wrapS = tex.wrapT = THREE.RepeatWrapping;
      tex.repeat.set(options.repeat[0], options.repeat[1]);
    } else {
      tex.wrapS = tex.wrapT = THREE.ClampToEdgeWrapping;
    }
    tex.anisotropy = 4;
    tex.needsUpdate = true;
    return tex;
  }

  // 256x256 silky micro-velvet flocking bump map (8000 fine combed fibers)
  function createFurBumpTexture(THREE) {
    var w = 256, h = 256, pixels = new Uint8ClampedArray(w * h * 4), rng = makeRng(104729);
    for (var i = 0; i < w * h; i++) {
      var base = 125 + Math.floor(rng() * 7), p = i * 4;
      pixels[p] = pixels[p + 1] = pixels[p + 2] = base; pixels[p + 3] = 255;
    }
    for (var n = 0; n < 8000; n++) {
      var sx = Math.floor(rng() * w), sy = Math.floor(rng() * h), len = 4 + Math.floor(rng() * 6);
      var drift = (rng() - 0.5) * 0.30;
      var val = rng() > 0.5 ? (142 + Math.floor(rng() * 28)) : (98 + Math.floor(rng() * 20));
      for (var k = 0; k < len; k++) {
        var px = ((Math.round(sx + k * drift) % w) + w) % w, py = (sy + k) % h, idx = (py * w + px) * 4;
        var wgt = 0.40 * (1 - Math.abs((k / len) - 0.5) * 1.4);
        var nv = Math.round(pixels[idx] * (1 - wgt) + val * wgt);
        pixels[idx] = pixels[idx + 1] = pixels[idx + 2] = nv;
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { repeat: [6, 5], srgb: false });
  }

  // 128x128 fine matte porcelain/clay micro-grain (120..137)
  function createCeramicBumpTexture(THREE) {
    var w = 128, h = 128, pixels = new Uint8ClampedArray(w * h * 4), rng = makeRng(33199);
    for (var i = 0; i < w * h; i++) {
      var v = 120 + Math.floor(rng() * 18), p = i * 4;
      pixels[p] = pixels[p + 1] = pixels[p + 2] = v; pixels[p + 3] = 255;
    }
    return pixelsToTexture(THREE, pixels, w, h, { repeat: [8, 8], srgb: false });
  }

  // 128x128 knitted V-stitch bump texture
  function createKnitBumpTexture(THREE) {
    var w = 128, h = 128, pixels = new Uint8ClampedArray(w * h * 4);
    for (var y = 0; y < h; y++) {
      var fy = (y / h) * 16; fy -= Math.floor(fy);
      for (var x = 0; x < w; x++) {
        var fx = (x / w) * 16; fx -= Math.floor(fx);
        var half = Math.abs(fx - 0.5) * 2.0;
        var val = Math.round(128 + Math.sin((fy + half * 0.52) * Math.PI * 2) * 54 + Math.sin(fx * Math.PI * 2) * 12.6);
        val = val < 24 ? 24 : (val > 235 ? 235 : val);
        var idx = (y * w + x) * 4;
        pixels[idx] = pixels[idx + 1] = pixels[idx + 2] = val; pixels[idx + 3] = 255;
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { repeat: [7, 3], srgb: false });
  }

  // Pure-math 3-stop vertical studio backdrop
  function createBackdropTexture(THREE, topHex, midHex, botHex) {
    var w = 16, h = 256, pixels = new Uint8ClampedArray(w * h * 4);
    var cTop = hexToRgb(topHex), cMid = hexToRgb(midHex), cBot = hexToRgb(botHex);
    for (var y = 0; y < h; y++) {
      var v = y / (h - 1);
      var col = v < 0.5 ? lerpRgb(cTop, cMid, smoothstep(0, 0.5, v)) : lerpRgb(cMid, cBot, smoothstep(0.5, 1, v));
      var r = Math.round(col[0]), g = Math.round(col[1]), b = Math.round(col[2]);
      for (var x = 0; x < w; x++) {
        var idx = (y * w + x) * 4;
        pixels[idx] = r; pixels[idx + 1] = g; pixels[idx + 2] = b; pixels[idx + 3] = 255;
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { srgb: true });
  }

  // 512x256 head UV texture (+Z face center strictly at u=0.5, v=0.5)
  function createHeadCoatTexture(THREE, species, coat) {
    var w = 512, h = 256, pixels = new Uint8ClampedArray(w * h * 4);
    var cBase = hexToRgb(coat.base), cMid = hexToRgb(coat.mid), cShadow = hexToRgb(coat.shadow);
    var cBelly = hexToRgb(coat.belly), cBlush = hexToRgb(coat.blush || '#F49EA4');
    var cAccent = hexToRgb(coat.accent || coat.shadow);
    var cPatch1 = hexToRgb(coat.patch1 || coat.accent || coat.shadow), cPatch2 = hexToRgb(coat.patch2 || '#4A3E3A');
    var rng = makeRng(7717 + species.length * 97 + (coat.id ? coat.id.charCodeAt(0) * 31 : 0));

    for (var y = 0; y < h; y++) {
      var v = y / (h - 1);
      var vertCol = v < 0.55 ? lerpRgb(cBase, cMid, smoothstep(0.08, 0.55, v)) : lerpRgb(cMid, cShadow, smoothstep(0.55, 0.96, v));
      for (var x = 0; x < w; x++) {
        var u = x / (w - 1), du = u - 0.5, absDu = Math.abs(du), idx = (y * w + x) * 4;
        var grain = (rng() - 0.5) * 4.0;
        pixels[idx] = Math.max(0, Math.min(255, Math.round(vertCol[0] + grain)));
        pixels[idx + 1] = Math.max(0, Math.min(255, Math.round(vertCol[1] + grain)));
        pixels[idx + 2] = Math.max(0, Math.min(255, Math.round(vertCol[2] + grain)));
        pixels[idx + 3] = 255;

        if (species === 'cat') {
          if (coat.id === 'ginger') {
            var muz = Math.exp(-(du * du) / 0.009 - Math.pow((v - 0.66) / 0.12, 2));
            blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], muz * 0.62);
            if (v > 0.22 && v < 0.43 && absDu < 0.085) {
              var ms = Math.pow(Math.max(0, Math.cos(du * 72)), 6) * smoothstep(0.22, 0.28, v) * (1 - smoothstep(0.36, 0.43, v));
              blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], ms * 0.55);
            }
            if (absDu > 0.13 && absDu < 0.23 && v > 0.51 && v < 0.65) {
              var cs = Math.pow(Math.max(0, Math.sin((v - 0.51) * 58)), 6) * smoothstep(0.13, 0.16, absDu) * (1 - smoothstep(0.20, 0.23, absDu));
              blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], cs * 0.42);
            }
          } else if (coat.id === 'silver') {
            var bm = smoothstep(0.14, 0.34, absDu) * (1 - smoothstep(0.45, 0.85, v));
            var cm = (1 - smoothstep(0.12, 0.38, v)) * 0.55;
            blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.max(bm * 0.62, cm * 0.48));
          } else if (coat.id === 'calico') {
            var p1 = Math.exp(-Math.pow((u - 0.36) / 0.12, 2) - Math.pow((v - 0.29) / 0.16, 2));
            var p2 = Math.exp(-Math.pow((u - 0.66) / 0.11, 2) - Math.pow((v - 0.34) / 0.15, 2));
            blendRgb(pixels, idx, cPatch1[0], cPatch1[1], cPatch1[2], smoothstep(0.26, 0.68, p1) * 0.88);
            blendRgb(pixels, idx, cPatch2[0], cPatch2[1], cPatch2[2], smoothstep(0.30, 0.72, p2) * 0.80);
          }
        } else if (species === 'dog') {
          if (coat.id === 'shiba' || coat.id === 'corgi') {
            var maskY = 0.56 + 0.08 * Math.exp(-Math.pow(absDu / 0.055, 2));
            var urajiro = smoothstep(maskY - 0.05, maskY + 0.06, v) * (1 - smoothstep(0.17, 0.27, absDu));
            blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], urajiro * 0.90);
            var brow = Math.exp(-Math.pow((absDu - 0.055) / 0.017, 2) - Math.pow((v - 0.42) / 0.024, 2));
            blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], brow * 0.85);
            if (coat.id === 'corgi') {
              var blz = Math.exp(-Math.pow(du / 0.022, 2)) * smoothstep(0.24, 0.34, v) * (1 - smoothstep(0.54, 0.62, v));
              blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], blz * 0.84);
            }
          } else if (coat.id === 'golden') {
            blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], Math.exp(-(du * du) / 0.011 - Math.pow((v - 0.63) / 0.13, 2)) * 0.48);
          }
        } else if (species === 'rabbit') {
          if (coat.id === 'almond') {
            blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.exp(-Math.pow(du / 0.055, 2) - Math.pow((v - 0.56) / 0.10, 2)) * 0.46);
          } else if (coat.id === 'mist') {
            blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], Math.exp(-(du * du) / 0.016 - Math.pow((v - 0.62) / 0.15, 2)) * 0.52);
          }
        } else if (species === 'hamster') {
          var pouch = Math.exp(-Math.pow((absDu - 0.095) / 0.075, 2) - Math.pow((v - 0.64) / 0.13, 2));
          var chin = Math.exp(-(du * du) / 0.015 - Math.pow((v - 0.72) / 0.13, 2));
          blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], Math.max(pouch * 0.78, chin * 0.85));
          var dorsal = Math.exp(-Math.pow(Math.min(u, 1 - u) / 0.032, 2)) * smoothstep(0.10, 0.25, v);
          var crown = Math.exp(-Math.pow(du / 0.025, 2) - Math.pow((v - 0.14) / 0.14, 2));
          blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.max(dorsal * 0.72, crown * 0.48));
        } else if (species === 'dragon') {
          blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], Math.exp(-(du * du) / 0.011 - Math.pow((v - 0.64) / 0.11, 2)) * 0.58);
          if (coat.id === 'starlight') {
            var sp1 = Math.exp(-Math.pow((absDu - 0.12) / 0.008, 2) - Math.pow((v - 0.56) / 0.011, 2));
            var sp2 = Math.exp(-Math.pow((absDu - 0.145) / 0.006, 2) - Math.pow((v - 0.59) / 0.009, 2));
            blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.max(sp1, sp2) * 0.78);
          }
        } else if (species === 'unicorn') {
          blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.exp(-Math.pow(du / 0.10, 2) - Math.pow((v - 0.28) / 0.11, 2)) * 0.34);
        } else if (species === 'spirit') {
          blendRgb(pixels, idx, 255, 255, 255, Math.exp(-Math.pow((v - 0.18) / 0.22, 2)) * 0.36);
        }

        // Universal symmetric Gaussian cheek blush (u = 0.5 +/- 0.105, v = 0.605, rx=0.055, ry=0.070, peak 0.56)
        var dBL = Math.pow((u - 0.395) / 0.055, 2) + Math.pow((v - 0.605) / 0.070, 2);
        var dBR = Math.pow((u - 0.605) / 0.055, 2) + Math.pow((v - 0.605) / 0.070, 2);
        var blush = Math.max(Math.exp(-dBL), Math.exp(-dBR)) * 0.56;
        if (blush > 0.01) blendRgb(pixels, idx, cBlush[0], cBlush[1], cBlush[2], blush);
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { srgb: true });
  }

  // 256x256 body UV texture (front chest cream belly oval at u=0.5, v=0.52, dragon excluded)
  function createBodyCoatTexture(THREE, species, coat) {
    var w = 256, h = 256, pixels = new Uint8ClampedArray(w * h * 4);
    var cBase = hexToRgb(coat.base), cMid = hexToRgb(coat.mid), cShadow = hexToRgb(coat.shadow);
    var cBelly = hexToRgb(coat.belly), cAccent = hexToRgb(coat.accent || coat.shadow);
    var cPatch1 = hexToRgb(coat.patch1 || coat.accent || coat.shadow), cPatch2 = hexToRgb(coat.patch2 || '#4A3E3A');
    var rng = makeRng(9181 + species.length * 53);

    for (var y = 0; y < h; y++) {
      var v = y / (h - 1);
      var vertCol = v < 0.5 ? lerpRgb(cBase, cMid, smoothstep(0.05, 0.5, v)) : lerpRgb(cMid, cShadow, smoothstep(0.5, 0.95, v));
      for (var x = 0; x < w; x++) {
        var u = x / (w - 1), du = u - 0.5, idx = (y * w + x) * 4, grain = (rng() - 0.5) * 3.5;
        pixels[idx] = Math.max(0, Math.min(255, Math.round(vertCol[0] + grain)));
        pixels[idx + 1] = Math.max(0, Math.min(255, Math.round(vertCol[1] + grain)));
        pixels[idx + 2] = Math.max(0, Math.min(255, Math.round(vertCol[2] + grain)));
        pixels[idx + 3] = 255;

        if (species !== 'dragon') {
          var belly = Math.exp(-Math.pow(du / 0.135, 2) - Math.pow((v - 0.52) / 0.25, 2));
          blendRgb(pixels, idx, cBelly[0], cBelly[1], cBelly[2], smoothstep(0.18, 0.72, belly) * 0.88);
        }
        if (species === 'cat' && coat.id === 'calico') {
          var bp1 = Math.exp(-Math.pow((u - 0.22) / 0.13, 2) - Math.pow((v - 0.44) / 0.19, 2));
          var bp2 = Math.exp(-Math.pow((u - 0.78) / 0.12, 2) - Math.pow((v - 0.52) / 0.18, 2));
          blendRgb(pixels, idx, cPatch1[0], cPatch1[1], cPatch1[2], smoothstep(0.28, 0.7, bp1) * 0.85);
          blendRgb(pixels, idx, cPatch2[0], cPatch2[1], cPatch2[2], smoothstep(0.32, 0.74, bp2) * 0.78);
        } else if (species === 'cat' && coat.id === 'ginger') {
          var sd = Math.abs(Math.abs(du) - 0.26);
          if (sd < 0.14) blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.pow(Math.max(0, Math.cos(v * 30)), 6) * (1 - sd / 0.14) * 0.42);
        } else if (species === 'hamster') {
          blendRgb(pixels, idx, cAccent[0], cAccent[1], cAccent[2], Math.exp(-Math.pow(Math.min(u, 1 - u) / 0.042, 2)) * 0.72);
        }
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { srgb: true });
  }

  // 256x256 Pixar layered jewel iris texture (warm sclera #FFFDF9, large kawaii 92px iris, 42 radial fibers, luminous lower crescent glow, 45px velvety pupil)
  function createPixarIrisTexture(THREE, outerHex, innerHex) {
    var w = 256, h = 256, pixels = new Uint8ClampedArray(w * h * 4);
    var sclera = hexToRgb('#FFFDF9'), limbus = hexToRgb('#1A100D');
    var outer = hexToRgb(outerHex || '#5C3A21'), inner = hexToRgb(innerHex || '#C8894B');
    for (var y = 0; y < h; y++) {
      var dy = y - 128;
      for (var x = 0; x < w; x++) {
        // Equirectangular SphereGeometry spans 2*PI in u vs PI in v; scale dx by 2 so iris & pupil render true 1:1 circular
        var dx = (x - 128) * 2.0, dist = Math.sqrt(dx * dx + dy * dy), idx = (y * w + x) * 4;
        var r = sclera[0], g = sclera[1], b = sclera[2];
        if (dist <= 95) {
          var theta = Math.atan2(dy, dx), tRad = clamp01(dist / 92);
          var ic = lerpRgb(inner, outer, smoothstep(0.46, 0.88, tRad));
          var fb = (0.5 * Math.cos(theta * 42 + Math.sin(tRad * 9) * 0.4)) * 38 * smoothstep(0.46, 0.68, tRad) * (1 - smoothstep(0.84, 0.98, tRad));
          r = ic[0] + fb; g = ic[1] + fb * 0.92; b = ic[2] + fb * 0.85;
          // Luminous lower iris crescent glow (classic Pixar glassy jewel eye depth)
          var low = smoothstep(-6, 56, dy) * smoothstep(42, 62, dist) * (1 - smoothstep(74, 91, dist));
          r += (255 - r) * low * 0.56; g += (248 - g) * low * 0.54; b += (234 - b) * low * 0.48;
          // Deep limbal outer ring
          var rim = smoothstep(77, 91, dist) * 0.86;
          r = r * (1 - rim) + limbus[0] * rim; g = g * (1 - rim) + limbus[1] * rim; b = b * (1 - rim) + limbus[2] * rim;
          // Soft upper eyelid cast shadow across top of iris
          var shade = 1 - smoothstep(14, -74, dy) * 0.44;
          r *= shade; g *= shade; b *= shade;
          // Deep velvety pupil
          var pup = 1 - smoothstep(43.5, 46.8, dist);
          r = r * (1 - pup) + 16 * pup; g = g * (1 - pup) + 10 * pup; b = b * (1 - pup) + 12 * pup;
          // Soft antialias edge into warm ivory sclera
          var edge = smoothstep(89.5, 93.8, dist);
          r = r * (1 - edge) + sclera[0] * edge; g = g * (1 - edge) + sclera[1] * edge; b = b * (1 - edge) + sclera[2] * edge;
        }
        pixels[idx] = Math.max(0, Math.min(255, Math.round(r)));
        pixels[idx + 1] = Math.max(0, Math.min(255, Math.round(g)));
        pixels[idx + 2] = Math.max(0, Math.min(255, Math.round(b)));
        pixels[idx + 3] = 255;
      }
    }
    return pixelsToTexture(THREE, pixels, w, h, { srgb: true });
  }

  var api = {
    makeRng: makeRng, hexToRgb: hexToRgb,
    createFurBumpTexture: createFurBumpTexture,
    createCeramicBumpTexture: createCeramicBumpTexture,
    createKnitBumpTexture: createKnitBumpTexture,
    createBackdropTexture: createBackdropTexture,
    createHeadCoatTexture: createHeadCoatTexture,
    createBodyCoatTexture: createBodyCoatTexture,
    createPixarIrisTexture: createPixarIrisTexture
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.PetTextures = api;
})(typeof window !== 'undefined' ? window : globalThis);
