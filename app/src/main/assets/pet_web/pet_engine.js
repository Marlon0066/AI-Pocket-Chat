(function (root) {
  'use strict';

  var DEFAULT_YAW = 0.16, DEFAULT_PITCH = 0.15, DEFAULT_DIST = 4.25;
  var PITCH_MIN = -0.18, PITCH_MAX = 0.68, DIST_MIN = 3.20, DIST_MAX = 5.60;
  var AUTO_RETURN_DELAY_MS = 3000;
  var PERSONALITY_CAMERA_WEIGHT = { clingy: 0.82, lively: 0.65, timid: 0.52, lazy: 0.50, independent: 0.45 };

  var STUDIO_PALETTES = {
    warm: {
      morning:   { top: '#FFF7EB', mid: '#F5E6D3', bot: '#E3C9B0', key: 0xfff2da, keyI: 0.90, hemiTop: 0xfff8ec, hemiBot: 0xcfa98a, hemi: 0.58, rim: 0xffe2b5, rimI: 0.54, fillI: 0.22, rug: 0xcba98a, cushion: 0xe6d2bc },
      afternoon: { top: '#FAF4EB', mid: '#EFE1CE', bot: '#DCC2AA', key: 0xfff4e2, keyI: 0.88, hemiTop: 0xfff6ea, hemiBot: 0xc9a386, hemi: 0.56, rim: 0xffe4c4, rimI: 0.50, fillI: 0.22, rug: 0xc8a688, cushion: 0xe4cfb8 },
      sunset:    { top: '#F7DEC9', mid: '#E8BC9F', bot: '#CC957B', key: 0xffb888, keyI: 0.98, hemiTop: 0xffd6b8, hemiBot: 0x9c6656, hemi: 0.52, rim: 0xff9a6b, rimI: 0.74, fillI: 0.20, rug: 0xc09276, cushion: 0xe3c2ae },
      night:     { top: '#201B1C', mid: '#191516', bot: '#120F10', key: 0x8ca6d8, keyI: 0.36, hemiTop: 0x424f72, hemiBot: 0x261b17, hemi: 0.38, rim: 0xffc682, rimI: 0.56, fillI: 0.14, rug: 0x3b2d26, cushion: 0x4a3931 }
    },
    liuli: {
      morning:   { top: '#ECF4FF', mid: '#E2ECFA', bot: '#CCDCF4', key: 0xf5f9ff, keyI: 0.90, hemiTop: 0xf8fbff, hemiBot: 0xaec6ea, hemi: 0.58, rim: 0xd6eaff, rimI: 0.54, fillI: 0.24, rug: 0xb4cbe8, cushion: 0xdbe8f8 },
      afternoon: { top: '#F0F5FC', mid: '#E1EBF8', bot: '#C7DAF2', key: 0xfffcf7, keyI: 0.88, hemiTop: 0xf4f9ff, hemiBot: 0xaac2e8, hemi: 0.56, rim: 0xd8ecff, rimI: 0.52, fillI: 0.22, rug: 0xb0c8e6, cushion: 0xd9e6f6 },
      sunset:    { top: '#F2E2F8', mid: '#E4CAE8', bot: '#C7ACDA', key: 0xffcce0, keyI: 0.94, hemiTop: 0xffe4f2, hemiBot: 0x947ab2, hemi: 0.54, rim: 0xffb4d2, rimI: 0.70, fillI: 0.22, rug: 0xbfa3d1, cushion: 0xe8d6f0 },
      night:     { top: '#141B30', mid: '#101628', bot: '#0A0F1D', key: 0x86b2ff, keyI: 0.38, hemiTop: 0x3a4f86, hemiBot: 0x182036, hemi: 0.38, rim: 0x9ec4ff, rimI: 0.62, fillI: 0.16, rug: 0x212d48, cushion: 0x2c3b5e }
    }
  };

  function clamp(v, lo, hi) { return v < lo ? lo : (v > hi ? hi : v); }
  function makeSpring(val, k, d) { return { x: val, v: 0, t: val, k: k, d: d }; }
  function stepSpring(s, dt) { s.v += ((s.t - s.x) * s.k - s.v * s.d) * dt; s.x += s.v * dt; return s.x; }
  function parsePayload(raw) { if (!raw) return {}; if (typeof raw === 'string') { try { return JSON.parse(raw); } catch (_) { return {}; } } return raw; }
  function bridgeCall(fn) {
    try { var b = root.AndroidBridge; if (b && typeof b[fn] === 'function') b[fn].apply(b, Array.prototype.slice.call(arguments, 1)); } catch (_) {}
  }

  function initEngine() {
    var THREE = root.THREE, PetTextures = root.PetTextures, PetSpecies = root.PetSpecies, PetAccessories = root.PetAccessories;
    var canvas = document.getElementById('gl');
    if (!THREE || !PetTextures || !PetSpecies || !PetAccessories || !canvas) { bridgeCall('onError', 'missing_modules'); return; }

    var renderer;
    try {
      renderer = new THREE.WebGLRenderer({ canvas: canvas, antialias: true, alpha: true, preserveDrawingBuffer: false, powerPreference: 'high-performance' });
    } catch (_) { bridgeCall('onError', 'webgl_init_failed'); return; }
    renderer.outputEncoding = THREE.sRGBEncoding;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 1.00;
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    canvas.addEventListener('webglcontextlost', function (ev) {
      if (ev && ev.preventDefault) ev.preventDefault();
      bridgeCall('onError', 'webgl_context_lost');
    });

    var scene = new THREE.Scene(), camera = new THREE.PerspectiveCamera(34, 1, 0.1, 40), camTarget = new THREE.Vector3(0, 0.94, 0);
    var bumpBank = { fur: PetTextures.createFurBumpTexture(THREE), ceramic: PetTextures.createCeramicBumpTexture(THREE), knit: PetTextures.createKnitBumpTexture(THREE) };

    // Procedural 5-panel PMREM studio softbox (cached per skin+time key, with non-black studio background to prevent dark vinyl silhouette seams)
    var pmremGen = new THREE.PMREMGenerator(renderer), envRT = null, lastEnvKey = null;
    function rebuildStudioEnv(skinKey, timeKey) {
      var isNight = timeKey === 'night', isLiuli = skinKey === 'liuli';
      var envKey = skinKey + ':' + (isNight ? 'night' : (timeKey === 'sunset' ? 'sunset' : 'day'));
      if (envRT && lastEnvKey === envKey) return;
      lastEnvKey = envKey;
      var envScene = new THREE.Scene(), planeGeo = new THREE.PlaneGeometry(1, 1), mats = [];
      envScene.background = new THREE.Color(
        isNight ? (isLiuli ? 0x1c2742 : 0x28201e)
          : (timeKey === 'sunset' ? (isLiuli ? 0x3d2e4d : 0x4a3128) : (isLiuli ? 0x96b0d2 : 0xa6907e))
      );
      var panels = [
        [[0, 5, 0], [8, 8, 1], [Math.PI / 2, 0, 0], isNight ? 0x566894 : 0xfff9ef],
        [[-4.2, 3.2, 3.8], [4.4, 3.4, 1], [0.4, 0.72, 0], isNight ? 0xffc882 : (timeKey === 'sunset' ? 0xffb88c : 0xfff5e4)],
        [[4.8, 2.0, 2.2], [4.0, 3.2, 1], [0.2, -1.05, 0], isLiuli ? 0xc2dfff : (isNight ? 0x5c7eb8 : 0xe4edff)],
        [[0, 3.0, -5.2], [6.8, 3.2, 1], [0.35, 0, 0], timeKey === 'sunset' ? 0xffc49c : (isLiuli ? 0xe6f2ff : 0xfff0dc)],
        [[0, -3.5, 0], [9, 9, 1], [-Math.PI / 2, 0, 0], isNight ? 0x382a24 : (isLiuli ? 0xd2e2f8 : 0xebd3bc)]
      ];
      for (var i = 0; i < panels.length; i++) {
        var p = panels[i], m = new THREE.MeshBasicMaterial({ color: p[3], side: THREE.DoubleSide }); mats.push(m);
        var mesh = new THREE.Mesh(planeGeo, m);
        mesh.position.set(p[0][0], p[0][1], p[0][2]); mesh.scale.set(p[1][0], p[1][1], p[1][2]); mesh.rotation.set(p[2][0], p[2][1], p[2][2]);
        envScene.add(mesh);
      }
      var nextRT = pmremGen.fromScene(envScene, 0.045);
      if (envRT) envRT.dispose();
      envRT = nextRT; scene.environment = envRT.texture;
      planeGeo.dispose(); mats.forEach(function (m) { m.dispose(); });
    }

    // 4-point lights + lamp PointLight
    var hemiLight = new THREE.HemisphereLight(0xfff6ea, 0xc9a386, 0.62);
    var keyLight = new THREE.DirectionalLight(0xfff4e2, 0.94);
    keyLight.position.set(-2.6, 4.4, 3.2); keyLight.castShadow = true; keyLight.shadow.mapSize.set(1024, 1024);
    keyLight.shadow.camera.left = -2.6; keyLight.shadow.camera.right = 2.6; keyLight.shadow.camera.top = 2.6; keyLight.shadow.camera.bottom = -2.6;
    keyLight.shadow.camera.near = 1; keyLight.shadow.camera.far = 12; keyLight.shadow.bias = -0.0006; keyLight.shadow.radius = 4;
    var rimLight = new THREE.DirectionalLight(0xffe4c4, 0.52); rimLight.position.set(2.4, 2.8, -3.4);
    var fillLight = new THREE.DirectionalLight(0xdcebff, 0.25); fillLight.position.set(3.2, 1.6, 2.0);
    var lampPointLight = new THREE.PointLight(0xffc980, 0.45, 5.5, 1.6); lampPointLight.position.set(-1.02, 0.54, -0.18);
    scene.add(hemiLight, keyLight, rimLight, fillLight, lampPointLight);

    // toneMapped: false preserves exact sRGB studio backdrop colors in both daytime pastel and warm dark/night modes
    var bgMat = new THREE.MeshBasicMaterial({ side: THREE.BackSide, depthWrite: false, toneMapped: false });
    var bgMesh = new THREE.Mesh(new THREE.SphereGeometry(22, 24, 18), bgMat); scene.add(bgMesh);

    function sculptCushionGeo() {
      var g = new THREE.SphereGeometry(1, 48, 28), pos = g.attributes.position;
      for (var i = 0; i < pos.count; i++) {
        var vx = pos.getX(i), vy = pos.getY(i), vz = pos.getZ(i);
        var rH = Math.hypot(vx, vz), x = vx * 0.98, z = vz * 0.98, y = vy * 0.20;
        if (vy > 0) y -= Math.exp(-Math.pow(rH / 0.58, 2)) * 0.075;
        var pleat = Math.sin(Math.atan2(vz, vx) * 12) * 0.012 * rH;
        pos.setXYZ(i, x + vx * pleat, y, z + vz * pleat);
      }
      g.computeVertexNormals();
      return g;
    }

    var stageGroup = new THREE.Group(); scene.add(stageGroup);
    var rugMat = new THREE.MeshPhysicalMaterial({ color: 0xd9bc9e, roughness: 0.90, clearcoat: 0.0, envMapIntensity: 0.35, bumpMap: bumpBank.knit, bumpScale: 0.008 });
    var rugMesh = new THREE.Mesh(new THREE.CylinderGeometry(1.75, 1.82, 0.07, 48), rugMat); rugMesh.position.y = -0.045; rugMesh.receiveShadow = true;
    var rugRingMat = new THREE.MeshStandardMaterial({ color: 0xc29f82, roughness: 0.72 });
    var rugRingMesh = new THREE.Mesh(new THREE.TorusGeometry(1.48, 0.014, 10, 56), rugRingMat); rugRingMesh.rotation.x = Math.PI / 2; rugRingMesh.position.y = -0.008;
    var cushionMat = new THREE.MeshPhysicalMaterial({ color: 0xf0e0ce, roughness: 0.86, sheen: 0.72, sheenRoughness: 0.52, envMapIntensity: 0.28, bumpMap: bumpBank.knit, bumpScale: 0.006 });
    var cushionMesh = new THREE.Mesh(sculptCushionGeo(), cushionMat); cushionMesh.position.y = 0.05; cushionMesh.receiveShadow = cushionMesh.castShadow = true;
    stageGroup.add(rugMesh, rugRingMesh, cushionMesh);

    var bokehGroup = new THREE.Group(), bokehDots = [];
    var bokehMat = new THREE.MeshBasicMaterial({ color: 0xfff8e8, transparent: true, opacity: 0.34 }), bokehGeo = new THREE.SphereGeometry(0.032, 8, 8);
    for (var b = 0; b < 14; b++) {
      var dot = new THREE.Mesh(bokehGeo, bokehMat), ba = (b / 14) * Math.PI * 2, br = 1.45 + (b % 3) * 0.48, by = 0.45 + (b % 5) * 0.42;
      dot.position.set(Math.cos(ba) * br, by, Math.sin(ba) * br); bokehGroup.add(dot);
      bokehDots.push({ mesh: dot, baseY: by, ang: ba, spd: 0.22 + (b % 4) * 0.08 });
    }
    scene.add(bokehGroup);

    var petContainer = new THREE.Group(), fxGroup = new THREE.Group(); scene.add(petContainer, fxGroup);
    var fxSystem = PetAccessories.createFxSystem(THREE, fxGroup, bumpBank);
    var napBlanket = PetAccessories.createNapBlanket(THREE, bumpBank); petContainer.add(napBlanket);

    var state = {
      species: 'cat', stage: 'adult', coatId: 'ginger', finish: 'flocked', personality: 'lively',
      head: 'none', neck: 'none', back: 'none', prop: 'lamp', aura: false,
      skin: 'warm', time: 'afternoon', dark: false, mood: 'content', napping: false, walking: false, reduceMotion: false, lowPower: false
    };
    var petRig = null, accHandles = { head: null, neck: null, back: null, prop: null };
    var camYaw = makeSpring(DEFAULT_YAW, 55, 14), camPitch = makeSpring(DEFAULT_PITCH, 55, 14), camDist = makeSpring(DEFAULT_DIST, 55, 14);
    var eyeYaw = makeSpring(0, 140, 15), eyePitch = makeSpring(0, 140, 15);
    var squishX = makeSpring(1, 180, 13), squishY = makeSpring(1, 180, 13), bounceY = makeSpring(0, 140, 12);
    var headNod = makeSpring(0, 130, 13), headTilt = makeSpring(0, 110, 12), tiltGx = makeSpring(0, 48, 12), tiltGy = makeSpring(0, 48, 12), blanketSpring = makeSpring(0, 68, 13);

    var cameraLocked = false, autoReturnTimer = null, happyOverrideUntil = 0, wagBoostUntil = 0, feedLeanUntil = 0, cleanShakeUntil = 0;
    var nextGazeAt = 0, gazeTargetYaw = 0, gazeTargetPitch = 0, nextBlinkAt = 2.8, blinkAge = -1;
    var firstFrameSent = false, rafId = null, pagePaused = false, lastTimeMs = 0, elapsedSec = 0;

    var BASE_FOV = 34, BASE_TAN_HALF_FOV = Math.tan((BASE_FOV * Math.PI) / 360);
    function onResize() {
      var w = Math.max(1, (root.innerWidth || 360) - 8), h = Math.max(1, (root.innerHeight || 640) - 8);
      var aspect = w / h;
      camera.aspect = aspect;
      var effAspect = Math.max(0.42, aspect);
      camera.fov = effAspect < 0.85
        ? Math.min(58, (2 * Math.atan(BASE_TAN_HALF_FOV * (0.85 / effAspect))) * 180 / Math.PI)
        : BASE_FOV;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h, false);
    }
    root.addEventListener('resize', onResize);

    function applyQualityFlags() {
      renderer.setPixelRatio(Math.min(root.devicePixelRatio || 1, state.lowPower ? 1.5 : 2));
      var shSize = state.lowPower ? 512 : 1024;
      if (keyLight.shadow.mapSize.x !== shSize) {
        keyLight.shadow.mapSize.set(shSize, shSize);
        if (keyLight.shadow.map) { keyLight.shadow.map.dispose(); keyLight.shadow.map = null; }
      }
      bokehGroup.visible = !state.reduceMotion;
      onResize();
    }

    function applyEnvironment() {
      var skinKey = state.skin === 'liuli' ? 'liuli' : 'warm';
      var timeKey = (state.dark && state.time !== 'night') ? 'night' : (STUDIO_PALETTES[skinKey][state.time] ? state.time : 'afternoon');
      var pal = STUDIO_PALETTES[skinKey][timeKey], isNightLike = timeKey === 'night' || state.dark;
      if (bgMat.map) bgMat.map.dispose();
      bgMat.map = PetTextures.createBackdropTexture(THREE, pal.top, pal.mid, pal.bot); bgMat.needsUpdate = true;
      if (document.body) document.body.style.background = pal.mid;
      if (document.documentElement) document.documentElement.style.background = pal.mid;
      keyLight.color.setHex(pal.key); keyLight.intensity = pal.keyI;
      hemiLight.color.setHex(pal.hemiTop); hemiLight.groundColor.setHex(pal.hemiBot); hemiLight.intensity = pal.hemi;
      rimLight.color.setHex(pal.rim); rimLight.intensity = pal.rimI;
      fillLight.intensity = pal.fillI;
      rugMat.color.setHex(pal.rug); rugMat.roughness = skinKey === 'liuli' ? 0.28 : 0.90;
      rugMat.clearcoat = skinKey === 'liuli' ? 0.72 : 0.0; rugMat.bumpScale = skinKey === 'liuli' ? 0.0 : 0.008; rugMat.needsUpdate = true;
      rugRingMat.color.setHex(isNightLike ? (skinKey === 'liuli' ? 0x354970 : 0x5a4338) : (skinKey === 'liuli' ? 0xadc6e8 : 0xc29f82));
      cushionMat.color.setHex(pal.cushion);
      napBlanket.material.color.setHex(skinKey === 'liuli' ? (isNightLike ? 0x4b5e8a : 0xcadcf7) : (isNightLike ? 0x8f6655 : 0xefc9ae));
      lampPointLight.intensity = state.prop === 'lamp' ? (isNightLike ? 1.85 : 0.45) : (isNightLike ? 0.75 : 0.0);
      if (accHandles.prop) {
        accHandles.prop.traverse(function (n) {
          if (n.userData && n.userData.isLampShade && n.material) n.material.emissiveIntensity = isNightLike ? 1.35 : 0.35;
        });
      }
      rebuildStudioEnv(skinKey, timeKey);
    }

    function clearAccessories() {
      if (accHandles.head) { accHandles.head.parent && accHandles.head.parent.remove(accHandles.head); PetAccessories.disposeTree(accHandles.head); accHandles.head = null; }
      if (accHandles.neck) { accHandles.neck.group.parent && accHandles.neck.group.parent.remove(accHandles.neck.group); PetAccessories.disposeTree(accHandles.neck.group); accHandles.neck = null; }
      if (accHandles.back) { accHandles.back.group.parent && accHandles.back.group.parent.remove(accHandles.back.group); PetAccessories.disposeTree(accHandles.back.group); accHandles.back = null; }
      if (accHandles.prop) { stageGroup.remove(accHandles.prop); PetAccessories.disposeTree(accHandles.prop); accHandles.prop = null; }
    }

    function rebuildPet() {
      clearAccessories();
      if (petRig) { petContainer.remove(petRig.root); petRig.dispose(); petRig = null; }
      petRig = PetSpecies.createPetModel(THREE, PetTextures, state, bumpBank); petContainer.add(petRig.root);
      accHandles.head = PetAccessories.buildHeadAccessory(THREE, state.head, petRig);
      accHandles.neck = PetAccessories.buildNeckAccessory(THREE, state.neck, petRig, bumpBank);
      accHandles.back = PetAccessories.buildBackAccessory(THREE, state.back, !!state.aura, petRig);
      accHandles.prop = PetAccessories.buildStageProp(THREE, state.prop, stageGroup, bumpBank);
      blanketSpring.t = state.napping ? 1 : 0;
      applyEnvironment();
    }

    function cancelAutoReturn() { if (autoReturnTimer !== null) { clearTimeout(autoReturnTimer); autoReturnTimer = null; } }
    function scheduleAutoReturn() {
      cancelAutoReturn();
      if (cameraLocked) return;
      autoReturnTimer = setTimeout(function () {
        autoReturnTimer = null;
        if (!cameraLocked) { camYaw.t = DEFAULT_YAW; camPitch.t = DEFAULT_PITCH; camDist.t = DEFAULT_DIST; }
      }, AUTO_RETURN_DELAY_MS);
    }

    // Touch / drag / pinch gesture controller
    var raycaster = new THREE.Raycaster(), ndc = new THREE.Vector2(), pointers = new Map();
    var g = { mode: 'none', startX: 0, startY: 0, lastX: 0, lastY: 0, startMs: 0, totalDist: 0, hitZone: null, lastRubMs: 0, lastHeartMs: 0, rubDone: false, prevSpan: 0 };

    function raycastPet(cx, cy) {
      if (!petRig) return null;
      var r = canvas.getBoundingClientRect();
      ndc.x = ((cx - r.left) / Math.max(1, r.width)) * 2 - 1;
      ndc.y = -((cy - r.top) / Math.max(1, r.height)) * 2 + 1;
      raycaster.setFromCamera(ndc, camera);
      var hits = raycaster.intersectObjects(petRig.hitMeshes, false);
      if (!hits.length) return null;
      var zone = hits[0].object.userData.zone || 'head';
      if (zone === 'head') {
        var loc = petRig.headBone.worldToLocal(hits[0].point.clone());
        if (loc.y < -0.02 && Math.abs(loc.x) > 0.22) zone = 'cheek';
      }
      return zone;
    }

    function twoSpan() {
      var a = Array.from(pointers.values());
      return a.length < 2 ? 0 : Math.hypot(a[0].x - a[1].x, a[0].y - a[1].y);
    }

    canvas.addEventListener('pointerdown', function (e) {
      try { canvas.setPointerCapture(e.pointerId); } catch (_) {}
      pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
      cancelAutoReturn();
      if (pointers.size === 2) { g.mode = 'pinch'; g.prevSpan = twoSpan(); return; }
      if (pointers.size === 1) {
        var zone = raycastPet(e.clientX, e.clientY);
        g.startX = g.lastX = e.clientX; g.startY = g.lastY = e.clientY; g.startMs = Date.now();
        g.totalDist = 0; g.rubDone = false; g.lastRubMs = g.lastHeartMs = 0;
        if (zone) { g.mode = 'pet'; g.hitZone = zone; squishX.v += 1.1; squishY.v -= 1.0; }
        else { g.mode = 'orbit'; g.hitZone = null; }
      }
    });

    canvas.addEventListener('pointermove', function (e) {
      if (!pointers.has(e.pointerId)) return;
      pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
      if (pointers.size >= 2 && g.mode === 'pinch') {
        var span = twoSpan();
        if (g.prevSpan > 8 && span > 8) camDist.t = clamp(camDist.t * (g.prevSpan / span), DIST_MIN, DIST_MAX);
        g.prevSpan = span;
        return;
      }
      if (pointers.size === 1) {
        var dx = e.clientX - g.lastX, dy = e.clientY - g.lastY;
        g.lastX = e.clientX; g.lastY = e.clientY; g.totalDist += Math.hypot(dx, dy);
        if (g.mode === 'orbit') {
          camYaw.t -= dx * 0.010;
          camPitch.t = clamp(camPitch.t + dy * 0.007, PITCH_MIN, PITCH_MAX);
        } else if (g.mode === 'pet' && g.totalDist > 14) {
          var now = Date.now();
          happyOverrideUntil = Math.max(happyOverrideUntil, elapsedSec + 0.55);
          headTilt.t = clamp((e.clientX - g.startX) * 0.004, -0.26, 0.26); headNod.t = 0.14;
          if (now - g.lastHeartMs >= 440) { g.lastHeartMs = now; fxSystem.spawnHeart(new THREE.Vector3(0, 1.32, 0.3)); fxSystem.spawnHeart(new THREE.Vector3(0, 1.32, 0.3)); }
          if (now - g.lastRubMs >= 360) { g.lastRubMs = now; bridgeCall('onRubPulse'); }
          if (!g.rubDone && g.totalDist > 75) { g.rubDone = true; bridgeCall('onRubComplete'); }
        }
      }
    });

    function onPointerEnd(e) {
      pointers.delete(e.pointerId);
      if (pointers.size > 0) {
        if (pointers.size === 1) { var r = Array.from(pointers.values())[0]; g.lastX = r.x; g.lastY = r.y; g.mode = 'orbit'; }
        return;
      }
      var dur = Date.now() - g.startMs;
      if (g.mode === 'pet') {
        headTilt.t = headNod.t = 0;
        if (dur < 320 && g.totalDist <= 14 && g.hitZone) {
          var z = g.hitZone; bridgeCall('onTapZone', z);
          happyOverrideUntil = Math.max(happyOverrideUntil, elapsedSec + 0.85);
          if (z === 'head') headNod.v += 3.2;
          else if (z === 'cheek') headTilt.v += 3.4;
          else if (z === 'belly') { bounceY.v += 2.2; squishX.v += 1.4; squishY.v -= 1.2; }
          else if (z === 'tail') wagBoostUntil = elapsedSec + 1.2;
        }
      } else if (g.mode === 'orbit' || g.mode === 'pinch') { scheduleAutoReturn(); }
      g.mode = 'none';
    }
    canvas.addEventListener('pointerup', onPointerEnd);
    canvas.addEventListener('pointercancel', onPointerEnd);

    // Offscreen dual-size transparent snapshot capture (portrait 256 + full 512)
    function captureSnapshots(requestId) {
      if (!petRig) return;
      var sBg = bgMesh.visible, sSt = stageGroup.visible, sBk = bokehGroup.visible, sFx = fxGroup.visible, sBl = napBlanket.visible;
      var sOp = petRig.eyesOpenGroup.visible, sHp = petRig.eyesHappyGroup.visible, sSl = petRig.eyesSleepGroup.visible;
      var sCol = new THREE.Color(), sAl = renderer.getClearAlpha(), sAsp = camera.aspect, sFov = camera.fov, sPos = camera.position.clone(), sSz = new THREE.Vector2(), sDpr = renderer.getPixelRatio();
      renderer.getClearColor(sCol); renderer.getSize(sSz);
      var pUrl = '', fUrl = '';
      try {
        bgMesh.visible = stageGroup.visible = bokehGroup.visible = fxGroup.visible = napBlanket.visible = false;
        petRig.eyesOpenGroup.visible = true; petRig.eyesHappyGroup.visible = petRig.eyesSleepGroup.visible = false;
        petRig.eyelids.forEach(function (l) { l.rotation.x = -1.65; });
        renderer.setClearColor(0x000000, 0); renderer.setPixelRatio(1); camera.fov = BASE_FOV;

        function snap(dim, yaw, pitch, dist, ty) {
          renderer.setSize(dim, dim, false); camera.aspect = 1; camera.updateProjectionMatrix();
          var t = new THREE.Vector3(0, ty, 0);
          camera.position.set(t.x + dist * Math.sin(yaw) * Math.cos(pitch), t.y + dist * Math.sin(pitch), t.z + dist * Math.cos(yaw) * Math.cos(pitch));
          camera.lookAt(t); renderer.render(scene, camera);
          var c2 = document.createElement('canvas'); c2.width = c2.height = dim;
          var ctx = c2.getContext('2d'); ctx.clearRect(0, 0, dim, dim); ctx.drawImage(canvas, 0, 0, dim, dim);
          return c2.toDataURL('image/png');
        }
        pUrl = snap(256, 0.14, 0.11, 3.10, 1.18);
        fUrl = snap(512, 0.14, 0.11, 3.80, 0.90);
      } finally {
        bgMesh.visible = sBg; stageGroup.visible = sSt; bokehGroup.visible = sBk; fxGroup.visible = sFx; napBlanket.visible = sBl;
        petRig.eyesOpenGroup.visible = sOp; petRig.eyesHappyGroup.visible = sHp; petRig.eyesSleepGroup.visible = sSl;
        renderer.setClearColor(sCol, sAl); renderer.setPixelRatio(sDpr); renderer.setSize(sSz.x, sSz.y, false);
        camera.fov = sFov; camera.aspect = sAsp; camera.updateProjectionMatrix(); camera.position.copy(sPos); camera.lookAt(camTarget);
        renderer.render(scene, camera);
      }
      if (pUrl && fUrl) bridgeCall('onSnapshotsCaptured', String(requestId || ''), pUrl, fUrl);
    }

    function tick(nowMs) {
      if (pagePaused) { rafId = null; return; }
      rafId = requestAnimationFrame(tick);
      var dt = lastTimeMs ? Math.min(0.05, Math.max(0.001, (nowMs - lastTimeMs) / 1000)) : 0.016;
      lastTimeMs = nowMs; elapsedSec += dt;

      var red = !!state.reduceMotion;
      var yaw = stepSpring(camYaw, dt), pitch = stepSpring(camPitch, dt), dist = stepSpring(camDist, dt);
      var gx = red ? 0 : stepSpring(tiltGx, dt), gy = red ? 0 : stepSpring(tiltGy, dt);
      var ey = yaw + gx * 0.14, ep = clamp(pitch + gy * 0.08, PITCH_MIN, PITCH_MAX);
      camera.position.set(camTarget.x + dist * Math.sin(ey) * Math.cos(ep), camTarget.y + dist * Math.sin(ep), camTarget.z + dist * Math.cos(ey) * Math.cos(ep));
      camera.lookAt(camTarget);
      fxSystem.update(dt);

      if (petRig) {
        var sqX = stepSpring(squishX, dt), sqY = stepSpring(squishY, dt), bY = Math.max(0, stepSpring(bounceY, dt));
        var breath = red ? 0 : Math.sin(elapsedSec * 2.15) * 0.018;
        petRig.squashBone.scale.set(sqX * (1 - breath * 0.45), sqY * (1 + breath), sqX * (1 - breath * 0.45));
        petRig.squashBone.position.y = bY + ((!red && state.walking) ? Math.abs(Math.sin(elapsedSec * 5.2)) * 0.08 : 0) + ((!red && petRig.species === 'spirit') ? Math.sin(elapsedSec * 1.8) * 0.05 : 0);

        var shake = (!red && elapsedSec < cleanShakeUntil) ? Math.sin(elapsedSec * 28) * 0.14 : 0;
        var fLean = (!red && elapsedSec < feedLeanUntil) ? (0.24 + Math.sin(elapsedSec * 12) * 0.06) : 0;
        petRig.headBone.rotation.set(stepSpring(headNod, dt) + fLean, red ? 0 : Math.sin(elapsedSec * 0.8) * 0.04, stepSpring(headTilt, dt) + shake);

        var ballPos = fxSystem.getActiveBallPos();
        if (ballPos) { gazeTargetYaw = clamp(ballPos.x * 0.35, -0.32, 0.32); gazeTargetPitch = clamp((ballPos.y - 1.1) * 0.25, -0.20, 0.20); }
        else if (!red && elapsedSec >= nextGazeAt) {
          nextGazeAt = elapsedSec + 2.2 + Math.random() * 2.6;
          var w = PERSONALITY_CAMERA_WEIGHT[state.personality] || 0.60;
          gazeTargetYaw = Math.random() < w ? 0 : (Math.random() - 0.5) * 0.54;
          gazeTargetPitch = Math.random() < w ? 0 : (Math.random() - 0.5) * 0.28;
        }
        eyeYaw.t = clamp(gazeTargetYaw + gx * 0.16, -0.32, 0.32); eyePitch.t = clamp(gazeTargetPitch + gy * 0.12, -0.20, 0.20);
        var eY = red ? 0 : stepSpring(eyeYaw, dt), eP = red ? 0 : stepSpring(eyePitch, dt);
        petRig.eyeLeft.rotation.set(-eP, eY, 0); petRig.eyeRight.rotation.set(-eP, eY, 0);

        var sleep = !!state.napping, happy = !sleep && (elapsedSec < happyOverrideUntil || state.mood === 'happy');
        petRig.eyesOpenGroup.visible = !sleep && !happy; petRig.eyesHappyGroup.visible = happy; petRig.eyesSleepGroup.visible = sleep;
        petRig.tongueMesh.visible = !sleep && (elapsedSec < feedLeanUntil || elapsedSec < happyOverrideUntil);

        if (!red && !sleep && !happy) {
          if (blinkAge < 0 && elapsedSec >= nextBlinkAt) { blinkAge = 0; nextBlinkAt = elapsedSec + 2.4 + Math.random() * 2.8; }
          if (blinkAge >= 0) {
            blinkAge += dt; var bp = blinkAge / 0.18;
            var lr = bp >= 1 ? -1.65 : (-1.65 + Math.sin(bp * Math.PI) * 1.85);
            petRig.eyelids.forEach(function (l) { l.rotation.x = lr; });
            if (bp >= 1) blinkAge = -1;
          }
        }

        for (var ei = 0; ei < petRig.ears.length; ei++) {
          var er = petRig.ears[ei];
          if (er.floating) er.pivot.position.y = er.baseY + (red ? 0 : Math.sin(elapsedSec * 2.15 - 0.6 + er.side) * 0.045);
          else if (er.lop) er.pivot.rotation.z = red ? 0 : (gx * 0.18 + Math.sin(elapsedSec * 1.9 + er.side) * 0.04);
          else er.pivot.rotation.z = er.baseRotZ + (red ? 0 : Math.sin(elapsedSec * 2.2 + er.side) * 0.03 + shake * 0.5);
        }
        if (accHandles.neck && accHandles.neck.swayTail) accHandles.neck.swayTail.rotation.z = red ? 0 : (gx * 0.18 + Math.sin(elapsedSec * 2.4) * 0.05);
        petRig.tailBone.rotation.y = red ? 0 : Math.sin(elapsedSec * (elapsedSec < wagBoostUntil ? 12.5 : (state.mood === 'happy' ? 4.8 : 2.2))) * (elapsedSec < wagBoostUntil ? 0.34 : 0.14);

        for (var oi = 0; oi < petRig.spiritOrbs.length; oi++) {
          var so = petRig.spiritOrbs[oi], oa = so.phase + (red ? 0 : elapsedSec * 1.15);
          so.mesh.position.set(Math.cos(oa) * so.radius, so.baseY + Math.sin(oa * 1.5) * 0.05, -0.28 + Math.sin(oa) * 0.12);
        }
        if (accHandles.back && accHandles.back.auraGroup && !red) accHandles.back.auraGroup.rotation.y += dt * 0.55;
        if (accHandles.back && accHandles.back.wings && !red) accHandles.back.wings.forEach(function (w) { w.pivot.rotation.y = w.side * (0.18 + Math.sin(elapsedSec * 4.2) * 0.14); });

        var bl = stepSpring(blanketSpring, dt);
        napBlanket.visible = bl > 0.02;
        if (napBlanket.visible) { napBlanket.scale.setScalar(0.7 + 0.3 * clamp(bl, 0, 1)); napBlanket.position.y = -0.3 + 0.54 * clamp(bl, 0, 1); }
      }

      if (!red && bokehGroup.visible) {
        for (var bi = 0; bi < bokehDots.length; bi++) bokehDots[bi].mesh.position.y = bokehDots[bi].baseY + Math.sin(elapsedSec * bokehDots[bi].spd + bokehDots[bi].ang) * 0.14;
      }

      renderer.render(scene, camera);
      if (!firstFrameSent) { firstFrameSent = true; bridgeCall('onFirstFrame'); }
    }

    document.addEventListener('visibilitychange', function () {
      pagePaused = document.hidden;
      if (!pagePaused && rafId === null) { lastTimeMs = 0; rafId = requestAnimationFrame(tick); }
    });

    root.petWeb = {
      init: function (jsonStr) {
        var d = parsePayload(jsonStr);
        for (var k in d) if (Object.prototype.hasOwnProperty.call(state, k)) state[k] = d[k];
        applyQualityFlags(); rebuildPet();
        if (rafId === null && !pagePaused) rafId = requestAnimationFrame(tick);
      },
      updatePet: function (jsonStr) {
        var d = parsePayload(jsonStr), rebuild = false;
        ['species', 'stage', 'coatId', 'finish', 'head', 'neck', 'back', 'prop', 'aura'].forEach(function (k) { if (d[k] !== undefined && d[k] !== state[k]) rebuild = true; });
        for (var p in d) if (Object.prototype.hasOwnProperty.call(state, p)) state[p] = d[p];
        blanketSpring.t = state.napping ? 1 : 0;
        if (rebuild || !petRig) rebuildPet();
      },
      setEnvironment: function (jsonStr) {
        var d = parsePayload(jsonStr);
        if (d.skin !== undefined) state.skin = d.skin;
        if (d.time !== undefined) state.time = d.time;
        if (d.dark !== undefined) state.dark = !!d.dark;
        applyEnvironment();
      },
      setFlags: function (jsonStr) {
        var d = parsePayload(jsonStr);
        if (d.reduceMotion !== undefined) state.reduceMotion = !!d.reduceMotion;
        if (d.lowPower !== undefined) state.lowPower = !!d.lowPower;
        applyQualityFlags();
      },
      setTilt: function (gx, gy) { tiltGx.t = clamp(Number(gx) || 0, -1, 1); tiltGy.t = clamp(Number(gy) || 0, -1, 1); },
      triggerAction: function (name) {
        if (name === 'feed') { state.napping = false; blanketSpring.t = 0; feedLeanUntil = happyOverrideUntil = elapsedSec + 2.4; fxSystem.spawnFeed(state.species); }
        else if (name === 'clean') { state.napping = false; blanketSpring.t = 0; cleanShakeUntil = elapsedSec + 2.4; fxSystem.spawnClean(); }
        else if (name === 'play') { state.napping = false; blanketSpring.t = 0; happyOverrideUntil = elapsedSec + 2.6; fxSystem.spawnPlay(); }
        else if (name === 'evolve' || name === 'treat') { state.napping = false; blanketSpring.t = 0; bounceY.v += 3.2; happyOverrideUntil = elapsedSec + 2.8; fxSystem.spawnCelebrate(); }
        else if (name === 'nap') { state.napping = true; blanketSpring.t = 1; }
        else if (name === 'wake') { state.napping = false; blanketSpring.t = 0; bounceY.v += 1.4; }
      },
      setCameraLock: function (locked) {
        cameraLocked = !!locked;
        if (cameraLocked) cancelAutoReturn();
        else if (Math.abs(camYaw.t - DEFAULT_YAW) > 0.01 || Math.abs(camPitch.t - DEFAULT_PITCH) > 0.01 || Math.abs(camDist.t - DEFAULT_DIST) > 0.02) scheduleAutoReturn();
      },
      resetCamera: function () { cancelAutoReturn(); camYaw.t = DEFAULT_YAW; camPitch.t = DEFAULT_PITCH; camDist.t = DEFAULT_DIST; },
      captureSnapshots: captureSnapshots
    };

    onResize();
    bridgeCall('onReady');
  }

  if (typeof document !== 'undefined') {
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', initEngine);
    else initEngine();
  }
})(typeof window !== 'undefined' ? window : globalThis);
