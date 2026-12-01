(function (root) {
  'use strict';

  var SPECIES_COATS = {
    cat: [
      { id: 'ginger', base: '#F2BC82', mid: '#E59B5E', shadow: '#C4733B', belly: '#FFF6E8', innerEar: '#F4A6AC', blush: '#F28690', nose: '#E27E88', irisOuter: '#543218', irisInner: '#DF9B46', accent: '#BD6B32' },
      { id: 'silver', base: '#F0EFF0', mid: '#D6DAE2', shadow: '#A4AEBC', belly: '#FFFFFF', innerEar: '#F2B8C2', blush: '#F098A6', nose: '#D58492', irisOuter: '#2B5952', irisInner: '#72C5AE', accent: '#838E9E' },
      { id: 'calico', base: '#FFF7EC', mid: '#F2E4D4', shadow: '#D3BEA8', belly: '#FFFDF9', innerEar: '#F5B0BA', blush: '#F28F9B', nose: '#E28490', irisOuter: '#5A3A1E', irisInner: '#DF9E4E', patch1: '#E28D52', patch2: '#4A3C36' },
      { id: 'snow', base: '#FFFFFF', mid: '#F3F5FA', shadow: '#D5DCE8', belly: '#FFFFFF', innerEar: '#F7B8C4', blush: '#F69EAC', nose: '#EC93A2', irisOuter: '#2772BE', irisInner: '#78C4FF', irisOuterR: '#99601D', irisInnerR: '#F0BA58', accent: '#E2E7F2' }
    ],
    dog: [
      { id: 'shiba', base: '#EAA86B', mid: '#DF9454', shadow: '#BC7137', belly: '#FFF6E8', innerEar: '#F4B8BE', blush: '#F2969E', nose: '#33241E', irisOuter: '#42281A', irisInner: '#9D6840', accent: '#C4773B' },
      { id: 'bichon', base: '#FFFDF9', mid: '#F5EFE7', shadow: '#DDD2C5', belly: '#FFFFFF', innerEar: '#F5C4C8', blush: '#F5A6AE', nose: '#382B27', irisOuter: '#3A2820', irisInner: '#855D47', accent: '#E4D8CA' },
      { id: 'corgi', base: '#F0AF74', mid: '#E59A5E', shadow: '#C37842', belly: '#FFF8F0', innerEar: '#F6BDC2', blush: '#F399A0', nose: '#342520', irisOuter: '#492E1E', irisInner: '#A87044', accent: '#CC8048' },
      { id: 'golden', base: '#F6D191', mid: '#EAB96E', shadow: '#C99047', belly: '#FFF8E9', innerEar: '#F2BAAC', blush: '#F29A9A', nose: '#3D2B22', irisOuter: '#4B301E', irisInner: '#B47B46', accent: '#D0974E' }
    ],
    rabbit: [
      { id: 'snowlop', base: '#FFFFFF', mid: '#F8F6F8', shadow: '#E2DCE5', belly: '#FFFFFF', innerEar: '#F9C6CE', blush: '#F7A6B4', nose: '#ED98A6', irisOuter: '#6D3E52', irisInner: '#D48AA2', accent: '#F2D8DF' },
      { id: 'almond', base: '#F7E9D7', mid: '#EAD4BC', shadow: '#C7A17D', belly: '#FFFBF4', innerEar: '#F4BFC4', blush: '#F09EA6', nose: '#D28B8C', irisOuter: '#573927', irisInner: '#B8845B', accent: '#C4966E' },
      { id: 'mist', base: '#D9DBE2', mid: '#C5C9D4', shadow: '#9DA4B4', belly: '#F6F7FA', innerEar: '#EBC2CD', blush: '#ECA6B8', nose: '#C996A6', irisOuter: '#494E6E', irisInner: '#949EC6', accent: '#939BAD' }
    ],
    hamster: [
      { id: 'pudding', base: '#F8D49C', mid: '#ECC07D', shadow: '#CC914E', belly: '#FFF9EE', innerEar: '#F5B8BC', blush: '#F4989F', nose: '#E48D96', irisOuter: '#352218', irisInner: '#8B5C3E', accent: '#B97837' },
      { id: 'triline', base: '#DDD5CD', mid: '#C8BEB5', shadow: '#968B82', belly: '#FAF8F5', innerEar: '#EDC0C5', blush: '#F0A2AC', nose: '#D49199', irisOuter: '#2F2320', irisInner: '#7B6056', accent: '#756A62' },
      { id: 'silverfox', base: '#FBFBF9', mid: '#ECEEF2', shadow: '#C5CCD8', belly: '#FFFFFF', innerEar: '#F4C4CD', blush: '#F5A6B5', nose: '#E69AA8', irisOuter: '#333648', irisInner: '#7F8AA8', accent: '#B4BCC9' }
    ],
    dragon: [
      { id: 'matcha', base: '#B2DBBA', mid: '#92C7A0', shadow: '#65A37D', belly: '#FFF6DC', innerEar: '#E7F5D8', blush: '#F4A6A8', nose: '#5C8F70', irisOuter: '#31624B', irisInner: '#8ED39D', accent: '#F3D27A', flameOuter: '#FFAA55', flameInner: '#FFF4B8' },
      { id: 'peach', base: '#FCCEC0', mid: '#F4B1A3', shadow: '#DA8680', belly: '#FFF8EA', innerEar: '#FFE2D8', blush: '#F58F99', nose: '#CA7978', irisOuter: '#7B3C4B', irisInner: '#F29F9B', accent: '#F8D88A', flameOuter: '#FF8A80', flameInner: '#FFF2CC' },
      { id: 'starlight', base: '#A6C6EE', mid: '#87AEE2', shadow: '#5D84BF', belly: '#FBF7E8', innerEar: '#DCEBFF', blush: '#EFA3BE', nose: '#5478B2', irisOuter: '#2B407A', irisInner: '#8ABBF8', accent: '#F5D47D', flameOuter: '#7CC6FF', flameInner: '#FFF6C8' }
    ],
    unicorn: [
      { id: 'pearl', base: '#FFFDFB', mid: '#F6F2FA', shadow: '#DCD3EC', belly: '#FFFFFF', innerEar: '#F7C6DA', blush: '#F7A6C2', nose: '#E8A5BC', irisOuter: '#5D448E', irisInner: '#C0A6F5', accent: '#D5C0F7', mane1: '#F7B7D2', mane2: '#C8B8F6', mane3: '#AEE4F8' },
      { id: 'lavender', base: '#ECE4FC', mid: '#DACCF7', shadow: '#B59EE8', belly: '#FAF8FF', innerEar: '#F5C4DF', blush: '#F2A0C4', nose: '#D498C2', irisOuter: '#4D3882', irisInner: '#B49BF2', accent: '#C8B2F5', mane1: '#F4B6D9', mane2: '#B59DF0', mane3: '#C4E4FC' },
      { id: 'dawnrose', base: '#FDE8EF', mid: '#F8D0DF', shadow: '#E4A3BC', belly: '#FFF9FB', innerEar: '#FAD0DF', blush: '#F295B4', nose: '#DE8EA8', irisOuter: '#7D3B5E', irisInner: '#F2A6C4', accent: '#F4B2C8', mane1: '#FCD2B8', mane2: '#F5A9C4', mane3: '#D5BDF7' }
    ],
    spirit: [
      { id: 'dewdrop', base: '#D4EEFF', mid: '#B2DCFD', shadow: '#84BEF7', belly: '#F4FAFF', innerEar: '#EBF7FF', blush: '#F6ACC6', nose: '#7EB4EB', irisOuter: '#2D609E', irisInner: '#98DAFF', accent: '#A8E2FF' },
      { id: 'amber', base: '#FBE0C4', mid: '#F3C79E', shadow: '#DC9668', belly: '#FFF8EF', innerEar: '#FFEBD6', blush: '#F59F9B', nose: '#D68D64', irisOuter: '#7C4525', irisInner: '#F6BE78', accent: '#FFE0A8' },
      { id: 'moonlilac', base: '#E9E0FC', mid: '#D4C4F8', shadow: '#AE97EC', belly: '#FAF7FF', innerEar: '#F4EEFF', blush: '#F3A5C9', nose: '#A88EE4', irisOuter: '#4B3A8A', irisInner: '#C4B0FF', accent: '#D8C8FF' }
    ]
  };

  var STAGE_SCALES = {
    baby:    { headS: 1.06, bodyS: 0.76, earS: 0.86, tailS: 0.76, stageAura: false },
    young:   { headS: 1.03, bodyS: 0.85, earS: 0.92, tailS: 0.84, stageAura: false },
    teen:    { headS: 1.01, bodyS: 0.93, earS: 0.96, tailS: 0.92, stageAura: false },
    adult:   { headS: 1.00, bodyS: 1.00, earS: 1.00, tailS: 1.00, stageAura: false },
    special: { headS: 1.01, bodyS: 1.03, earS: 1.03, tailS: 1.08, stageAura: true }
  };

  var SPECIES_PROFILES = {
    cat:     { rx: 0.68, ry: 0.56, rz: 0.59, cheekAmp: 0.115, muzzleAmp: 0.095, bodyW: 0.52 },
    dog:     { rx: 0.67, ry: 0.56, rz: 0.61, cheekAmp: 0.110, muzzleAmp: 0.145, bodyW: 0.53 },
    rabbit:  { rx: 0.65, ry: 0.57, rz: 0.59, cheekAmp: 0.115, muzzleAmp: 0.095, bodyW: 0.52 },
    hamster: { rx: 0.70, ry: 0.55, rz: 0.60, cheekAmp: 0.175, muzzleAmp: 0.088, bodyW: 0.60 },
    dragon:  { rx: 0.64, ry: 0.56, rz: 0.61, cheekAmp: 0.115, muzzleAmp: 0.125, bodyW: 0.53 },
    unicorn: { rx: 0.65, ry: 0.57, rz: 0.62, cheekAmp: 0.105, muzzleAmp: 0.135, bodyW: 0.52 },
    spirit:  { rx: 0.64, ry: 0.57, rz: 0.60, cheekAmp: 0.108, muzzleAmp: 0.075, bodyW: 0.46 }
  };

  var FINISH_PARAMS = {
    flocked:   { roughness: 0.86, metalness: 0.00, sheen: 1.00, sheenRoughness: 0.44, clearcoat: 0.00, clearcoatRoughness: 0.00, ior: 1.50, bumpScale: 0.014, bumpKind: 'fur' },
    porcelain: { roughness: 0.36, metalness: 0.02, sheen: 0.28, sheenRoughness: 0.60, clearcoat: 0.28, clearcoatRoughness: 0.24, ior: 1.50, bumpScale: 0.004, bumpKind: 'ceramic' },
    vinyl:     { roughness: 0.14, metalness: 0.04, sheen: 0.00, sheenRoughness: 1.00, clearcoat: 1.00, clearcoatRoughness: 0.045, ior: 1.52, bumpScale: 0.000, bumpKind: 'none' }
  };

  function getCoat(species, coatId) {
    var list = SPECIES_COATS[species] || SPECIES_COATS.cat;
    for (var i = 0; i < list.length; i++) if (list[i].id === coatId) return list[i];
    return list[0];
  }

  function makeCoatMaterial(THREE, finish, mapOrColor, bumpBank, extra, sheenHex) {
    var f = FINISH_PARAMS[finish] || FINISH_PARAMS.flocked;
    var bumpMap = f.bumpKind === 'fur' ? (bumpBank && bumpBank.fur) : (f.bumpKind === 'ceramic' ? (bumpBank && bumpBank.ceramic) : null);
    var sheenCol = new THREE.Color(sheenHex || (typeof mapOrColor === 'string' ? mapOrColor : '#F7DFC4')).lerp(new THREE.Color(0xfff4e6), 0.28);
    var cfg = {
      roughness: f.roughness, metalness: f.metalness, sheen: f.sheen, sheenRoughness: f.sheenRoughness,
      sheenColor: sheenCol, clearcoat: f.clearcoat, clearcoatRoughness: f.clearcoatRoughness,
      ior: f.ior, envMapIntensity: finish === 'vinyl' ? 0.82 : (finish === 'porcelain' ? 0.48 : 0.24),
      bumpMap: bumpMap || null, bumpScale: bumpMap ? f.bumpScale : 0
    };
    if (mapOrColor && mapOrColor.isTexture) { cfg.map = mapOrColor; cfg.color = new THREE.Color(0xffffff); }
    else { cfg.color = new THREE.Color(mapOrColor || '#F6C794'); }
    if (extra) for (var k in extra) if (Object.prototype.hasOwnProperty.call(extra, k)) cfg[k] = extra[k];
    return new THREE.MeshPhysicalMaterial(cfg);
  }

  function vecList(THREE, arr) { return arr.map(function (p) { return new THREE.Vector3(p[0], p[1], p[2]); }); }

  function createTaperedTube(THREE, curve, tubularSegs, radiusFn, radialSegs) {
    var rSegs = radialSegs || 12, frames = curve.computeFrenetFrames(tubularSegs, false);
    var positions = [], uvs = [], indices = [], p = new THREE.Vector3();
    for (var i = 0; i <= tubularSegs; i++) {
      var t = i / tubularSegs, r = Math.max(0.0025, radiusFn(t)), N = frames.normals[i], B = frames.binormals[i];
      curve.getPointAt(t, p);
      for (var j = 0; j <= rSegs; j++) {
        var ang = (j / rSegs) * Math.PI * 2, ca = Math.cos(ang), sa = Math.sin(ang);
        positions.push(p.x + r * (ca * N.x + sa * B.x), p.y + r * (ca * N.y + sa * B.y), p.z + r * (ca * N.z + sa * B.z));
        uvs.push(j / rSegs, t);
      }
    }
    var stride = rSegs + 1;
    for (var i2 = 0; i2 < tubularSegs; i2++) {
      for (var j2 = 0; j2 < rSegs; j2++) {
        var a = i2 * stride + j2, b = (i2 + 1) * stride + j2, c = (i2 + 1) * stride + (j2 + 1), d = i2 * stride + (j2 + 1);
        indices.push(a, b, d, b, c, d);
      }
    }
    var geo = new THREE.BufferGeometry();
    geo.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
    geo.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2));
    geo.setIndex(indices);
    geo.computeVertexNormals();
    return geo;
  }

  function sculptHeadGeometry(THREE, profile) {
    var geo = new THREE.SphereGeometry(1, 56, 42, -Math.PI / 2), pos = geo.attributes.position;
    for (var i = 0; i < pos.count; i++) {
      var x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i), ax = Math.abs(x);
      var cheekW = Math.exp(-Math.pow((y + 0.24) / 0.34, 2)) * Math.exp(-Math.pow((ax - 0.62) / 0.36, 2));
      x += Math.sign(x) * profile.cheekAmp * cheekW;
      z += profile.cheekAmp * 0.32 * cheekW * Math.max(0, z);
      if (y > 0.2) { var cr = Math.pow((y - 0.2) / 0.8, 1.5); x *= (1 - 0.085 * cr); z *= (1 - 0.055 * cr); }
      if (z > 0.1) {
        var muz = Math.exp(-Math.pow(x / 0.42, 2) - Math.pow((y + 0.16) / 0.32, 2)) * Math.max(0, z);
        z += profile.muzzleAmp * muz; y -= 0.015 * muz;
      }
      if (z > 0.25) z -= 0.042 * Math.exp(-Math.pow((ax - 0.36) / 0.17, 2) - Math.pow((y - 0.03) / 0.17, 2));
      if (y < -0.45) { var ch = Math.pow((-y - 0.45) / 0.55, 1.6); y += 0.06 * ch; z *= (1 - 0.07 * ch); }
      pos.setXYZ(i, x * profile.rx, y * profile.ry, z * profile.rz);
    }
    geo.computeVertexNormals();
    return geo;
  }

  function sculptBodyGeometry(THREE, bodyW, isSpirit) {
    var geo = new THREE.SphereGeometry(1, 44, 32, -Math.PI / 2), pos = geo.attributes.position;
    for (var i = 0; i < pos.count; i++) {
      var x = pos.getX(i), y = pos.getY(i), z = pos.getZ(i);
      if (isSpirit) {
        var tap = y < 0 ? Math.max(0.18, 1 + y * 0.72) : (1 - y * 0.22);
        pos.setXYZ(i, x * bodyW * tap, y * 0.56, z * bodyW * tap);
      } else {
        var pear = y < 0 ? (1 + (-y) * 0.22) : (1 - y * 0.26);
        var tummy = z > 0 ? Math.exp(-Math.pow((y + 0.15) / 0.48, 2)) * 0.08 * z : 0;
        var flatY = y < -0.78 ? (-0.78 - (-y - 0.78) * 0.28) : y;
        pos.setXYZ(i, x * bodyW * pear, flatY * 0.52, (z * 0.50 * pear) + tummy);
      }
    }
    geo.computeVertexNormals();
    return geo;
  }

  function sculptDragonHornGeo(THREE) {
    var curve = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.03, 0.11, -0.02], [0.06, 0.22, -0.08], [0.075, 0.31, -0.15]]));
    return createTaperedTube(THREE, curve, 28, function (t) { return 0.066 * (1 - t * 0.76) * (1 + 0.14 * Math.sin(t * 7 * Math.PI * 2)); }, 12);
  }

  function sculptUnicornHornGeo(THREE) {
    var curve = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0, 0.15, 0.02], [0, 0.30, 0.04], [0, 0.42, 0.055]]));
    return createTaperedTube(THREE, curve, 30, function (t) { return 0.072 * (1 - t * 0.85) * (1 + 0.13 * Math.sin(t * 9 * Math.PI * 2)); }, 14);
  }

  function sculptPlushEarShell(THREE, isInner, heightScale, widthScale) {
    var g = new THREE.SphereGeometry(1, 28, 22), pos = g.attributes.position;
    var hS = heightScale || 1.0, wS = widthScale || 1.0;
    for (var i = 0; i < pos.count; i++) {
      var nx = pos.getX(i), ny = pos.getY(i), nz = pos.getZ(i);
      var h = (ny + 1) * 0.5;
      var taper = Math.pow(1 - h * 0.80, 0.76);
      var x = nx * (isInner ? 0.145 : 0.225) * wS * taper;
      var y = h * (isInner ? 0.31 : 0.41) * hS;
      var z = nz * (isInner ? 0.058 : 0.125) * taper;
      z -= (1 - Math.abs(nx)) * Math.sin(h * Math.PI) * (isInner ? 0.010 : 0.036);
      z -= Math.pow(h, 2.2) * 0.032;
      pos.setXYZ(i, x, y, z);
    }
    g.computeVertexNormals();
    return g;
  }

  function sculptLopEarGeo(THREE, arcLen, widthMax) {
    var curve = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.11, -arcLen * 0.22, 0.02], [0.16, -arcLen * 0.58, 0.06], [0.12, -arcLen * 0.92, 0.08], [0.08, -arcLen, 0.07]]));
    var geo = createTaperedTube(THREE, curve, 26, function (t) {
      var w = Math.sin(Math.pow(Math.max(0.02, Math.min(0.99, t)), 0.72) * Math.PI);
      return Math.max(0.018, widthMax * (0.34 + 0.66 * w));
    }, 12);
    geo.scale(1.0, 1.0, 0.46);
    geo.computeVertexNormals();
    return geo;
  }

  function createHeadSampler(THREE, headGeo) {
    var probeMat = new THREE.MeshBasicMaterial({ side: THREE.DoubleSide });
    var probeMesh = new THREE.Mesh(headGeo, probeMat);
    probeMesh.updateMatrixWorld(true);
    var ray = new THREE.Raycaster(), origin = new THREE.Vector3();
    var dirZ = new THREE.Vector3(0, 0, -1), dirY = new THREE.Vector3(0, -1, 0);
    return {
      sampleHeadZ: function (x, y, fb) { origin.set(x, y, 2.0); ray.set(origin, dirZ); var h = ray.intersectObject(probeMesh, false); return h.length ? h[0].point.z : fb; },
      sampleHeadY: function (x, z, fb) { origin.set(x, 2.0, z); ray.set(origin, dirY); var h = ray.intersectObject(probeMesh, false); return h.length ? h[0].point.y : fb; },
      dispose: function () { probeMat.dispose(); }
    };
  }

  function createPetModel(THREE, PetTextures, params, bumpBank) {
    var species = SPECIES_PROFILES[params.species] ? params.species : 'cat';
    var stage = STAGE_SCALES[params.stage] || STAGE_SCALES.adult;
    var finish = FINISH_PARAMS[params.finish] ? params.finish : 'flocked';
    var coat = getCoat(species, params.coatId), profile = SPECIES_PROFILES[species], isSpirit = species === 'spirit';

    var disposables = { geos: [], mats: [], texs: [] };
    function tG(g) { disposables.geos.push(g); return g; }
    function tM(m) { disposables.mats.push(m); return m; }
    function tT(t) { disposables.texs.push(t); return t; }

    var spEx = isSpirit ? { emissive: new THREE.Color(coat.base), emissiveIntensity: 0.22 } : null;
    var headMat = tM(makeCoatMaterial(THREE, finish, tT(PetTextures.createHeadCoatTexture(THREE, species, coat)), bumpBank, spEx, coat.base));
    var bodyMat = tM(makeCoatMaterial(THREE, finish, tT(PetTextures.createBodyCoatTexture(THREE, species, coat)), bumpBank, spEx, coat.base));
    var solidMat = tM(makeCoatMaterial(THREE, finish, coat.base, bumpBank, spEx));
    var shadowMat = tM(makeCoatMaterial(THREE, finish, coat.shadow, bumpBank, spEx));
    var bellyMat = tM(makeCoatMaterial(THREE, finish, coat.belly, bumpBank, spEx));
    var innerEarMat = tM(makeCoatMaterial(THREE, finish, coat.innerEar, bumpBank, { roughness: 0.65 }));
    var padMat = tM(new THREE.MeshPhysicalMaterial({ color: 0xf08c9a, roughness: 0.36, clearcoat: 0.42 }));
    var darkMat = tM(new THREE.MeshPhysicalMaterial({ color: 0x452f27, roughness: 0.36, clearcoat: 0.35 }));
    var pawToneMat = tM(makeCoatMaterial(THREE, finish, coat.mid || coat.base, bumpBank, spEx));

    var rootGroup = new THREE.Group(), squashBone = new THREE.Group(), bodyBone = new THREE.Group();
    rootGroup.add(squashBone); squashBone.add(bodyBone);
    bodyBone.position.set(0, (isSpirit ? 0.64 : 0.46) * stage.bodyS, 0);

    var hitMeshes = [];
    function tag(mesh, zone) { mesh.userData.zone = zone; mesh.castShadow = mesh.receiveShadow = true; hitMeshes.push(mesh); return mesh; }

    var bodyMesh = tag(new THREE.Mesh(tG(sculptBodyGeometry(THREE, profile.bodyW, isSpirit)), bodyMat), 'belly');
    bodyMesh.scale.setScalar(stage.bodyS);
    bodyBone.add(bodyMesh);

    var spiritRing = null;
    if (isSpirit) {
      var rG = tG(new THREE.RingGeometry(0.32, 0.56, 36)); rG.rotateX(-Math.PI / 2);
      spiritRing = new THREE.Mesh(rG, tM(new THREE.MeshBasicMaterial({ color: new THREE.Color(coat.accent), transparent: true, opacity: 0.36, side: THREE.DoubleSide, depthWrite: false })));
      spiritRing.position.set(0, 0.03, 0); rootGroup.add(spiritRing);
    }

    if (species === 'dragon') {
      for (var ri = 0; ri < 5; ri++) {
        var rSc = (1.0 - Math.abs(ri - 2) * 0.14) * stage.bodyS;
        var ribG = tG(new THREE.CapsuleGeometry(0.036 * rSc, 0.24 * rSc, 8, 12)); ribG.rotateZ(Math.PI / 2);
        var rib = new THREE.Mesh(ribG, bellyMat);
        rib.position.set(0, (0.16 - ri * 0.095) * stage.bodyS, (0.43 - Math.abs(ri - 2) * 0.025) * stage.bodyS);
        rib.scale.set(1, 0.85, 0.72); rib.castShadow = true; bodyBone.add(rib);
      }
    }

    if (species === 'rabbit') {
      for (var pi = 0; pi < 7; pi++) {
        var pa = -Math.PI * 0.42 + (pi / 6) * Math.PI * 0.84;
        var pf = new THREE.Mesh(tG(new THREE.SphereGeometry(0.115 * stage.bodyS, 14, 12)), bellyMat);
        pf.position.set(Math.sin(pa) * 0.34 * stage.bodyS, 0.35 * stage.bodyS, Math.cos(pa) * 0.32 * stage.bodyS);
        pf.castShadow = true; bodyBone.add(pf);
      }
    }

    if (!isSpirit) {
      var pawG = tG(new THREE.SphereGeometry(0.118, 16, 14)), hindG = tG(new THREE.SphereGeometry(0.142, 16, 14));
      var hoofM = species === 'unicorn' ? tM(new THREE.MeshPhysicalMaterial({ color: new THREE.Color(coat.accent), roughness: 0.22, metalness: 0.12, clearcoat: 0.75, clearcoatRoughness: 0.14 })) : null;
      [-1, 1].forEach(function (side) {
        var paw = tag(new THREE.Mesh(pawG, pawToneMat), 'belly');
        paw.scale.set(0.96 * stage.bodyS, 1.08 * stage.bodyS, 0.92 * stage.bodyS);
        paw.position.set(side * 0.25 * stage.bodyS, -0.07 * stage.bodyS, 0.44 * stage.bodyS);
        paw.rotation.set(0.24, side * -0.14, side * 0.12); bodyBone.add(paw);
        var ft = tag(new THREE.Mesh(hindG, hoofM || pawToneMat), 'belly');
        ft.scale.set(0.95 * stage.bodyS, 0.72 * stage.bodyS, 1.18 * stage.bodyS); ft.position.set(side * 0.30 * stage.bodyS, -0.34 * stage.bodyS, 0.27 * stage.bodyS);
        bodyBone.add(ft);
        if (species === 'dragon') {
          for (var ci = -1; ci <= 1; ci++) {
            var cl = new THREE.Mesh(tG(new THREE.SphereGeometry(0.024 * stage.bodyS, 8, 8)), bellyMat);
            cl.position.set((side * 0.25 + ci * 0.036) * stage.bodyS, -0.145 * stage.bodyS, 0.515 * stage.bodyS); bodyBone.add(cl);
          }
        } else if (species !== 'unicorn') {
          var pd = new THREE.Mesh(tG(new THREE.SphereGeometry(0.038 * stage.bodyS, 10, 10)), padMat);
          pd.scale.set(1.05, 0.84, 0.38); pd.position.set(side * 0.25 * stage.bodyS, -0.09 * stage.bodyS, 0.535 * stage.bodyS); bodyBone.add(pd);
        }
      });
    }

    // Head bone + Raycaster surface sampler
    var headBone = new THREE.Group();
    headBone.position.set(0, (isSpirit ? 0.52 : 0.56) * stage.bodyS + 0.34 * stage.headS, 0.03);
    bodyBone.add(headBone);

    var headGeo = tG(sculptHeadGeometry(THREE, profile)), sampler = createHeadSampler(THREE, headGeo);
    var headMesh = tag(new THREE.Mesh(headGeo, headMat), 'head'); headMesh.scale.setScalar(stage.headS); headBone.add(headMesh);

    var eyeX = 0.245, eyeY = 0.025, eyeSurfZ = sampler.sampleHeadZ(eyeX, eyeY, profile.rz * 0.92), eyeZ = eyeSurfZ - 0.056;
    var noseSurfZ = sampler.sampleHeadZ(0, -0.095, profile.rz * 0.98), mouthSurfZ = sampler.sampleHeadZ(0, -0.165, profile.rz * 0.95);
    var headTopY = sampler.sampleHeadY(0, 0, profile.ry) * stage.headS;

    var faceGroup = new THREE.Group(); faceGroup.scale.setScalar(stage.headS); headBone.add(faceGroup);
    var eyesOpenGroup = new THREE.Group(), eyesHappyGroup = new THREE.Group(), eyesSleepGroup = new THREE.Group();
    eyesHappyGroup.visible = eyesSleepGroup.visible = false;
    faceGroup.add(eyesOpenGroup, eyesHappyGroup, eyesSleepGroup);

    var irisL = tT(PetTextures.createPixarIrisTexture(THREE, coat.irisOuter, coat.irisInner));
    var irisR = (coat.irisOuterR && coat.irisInnerR) ? tT(PetTextures.createPixarIrisTexture(THREE, coat.irisOuterR, coat.irisInnerR)) : irisL;
    var eyeG = tG(new THREE.SphereGeometry(0.118, 28, 22, -Math.PI / 2)), corG = tG(new THREE.SphereGeometry(0.118 * 1.045, 24, 18));
    var corM = tM(new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.02, clearcoat: 1.0, clearcoatRoughness: 0.02, transparent: true, opacity: 0.24, depthWrite: false }));
    var catchM = tM(new THREE.MeshBasicMaterial({ color: 0xffffff }));
    var lidG = tG(new THREE.SphereGeometry(0.128, 22, 16, 0, Math.PI * 2, 0, Math.PI * 0.56));
    var lashG = tG(new THREE.TubeGeometry(new THREE.CatmullRomCurve3(vecList(THREE, [[-0.096, 0.022, 0.092], [0, 0.104, 0.099], [0.096, 0.022, 0.092]])), 16, 0.010, 8, false));

    var eyeSockets = [], eyelids = [];
    [-1, 1].forEach(function (side) {
      var socket = new THREE.Group(); socket.position.set(side * eyeX, eyeY, eyeZ); socket.rotation.y = side * 0.20; eyesOpenGroup.add(socket);
      var irisM = tM(new THREE.MeshPhysicalMaterial({ map: side < 0 ? irisL : irisR, roughness: 0.16, clearcoat: 0.72, clearcoatRoughness: 0.06 }));
      var pivot = new THREE.Group(); socket.add(pivot);
      pivot.add(new THREE.Mesh(eyeG, irisM), new THREE.Mesh(corG, corM));
      var pBig = new THREE.Mesh(tG(new THREE.SphereGeometry(0.028, 12, 10)), catchM);
      pBig.position.set(-0.036, 0.042, 0.117); pBig.scale.set(1.18, 0.94, 0.35);
      var pSm = new THREE.Mesh(tG(new THREE.SphereGeometry(0.014, 10, 8)), catchM);
      pSm.position.set(0.038, -0.034, 0.118); pSm.scale.set(1.0, 1.0, 0.35);
      pivot.add(pBig, pSm);
      var lp = new THREE.Group(); lp.rotation.x = -1.65; lp.add(new THREE.Mesh(lidG, solidMat)); socket.add(lp); eyelids.push(lp);
      socket.add(new THREE.Mesh(lashG, darkMat)); eyeSockets.push(pivot);

      var hc = new THREE.CatmullRomCurve3(vecList(THREE, [[side * eyeX - 0.085, eyeY - 0.015, eyeSurfZ + 0.010], [side * eyeX, eyeY + 0.058, eyeSurfZ + 0.016], [side * eyeX + 0.085, eyeY - 0.015, eyeSurfZ + 0.010]]));
      eyesHappyGroup.add(new THREE.Mesh(tG(new THREE.TubeGeometry(hc, 14, 0.018, 8, false)), darkMat));
      var sc = new THREE.CatmullRomCurve3(vecList(THREE, [[side * eyeX - 0.085, eyeY + 0.022, eyeSurfZ + 0.010], [side * eyeX, eyeY - 0.035, eyeSurfZ + 0.015], [side * eyeX + 0.085, eyeY + 0.022, eyeSurfZ + 0.010]]));
      eyesSleepGroup.add(new THREE.Mesh(tG(new THREE.TubeGeometry(sc, 14, 0.016, 8, false)), darkMat));
    });

    // Nose, :3 mouth, tongue, teeth, whiskers
    var noseM = tM(new THREE.MeshPhysicalMaterial({ color: new THREE.Color(coat.nose), roughness: species === 'dog' ? 0.16 : 0.34, clearcoat: species === 'dog' ? 0.92 : 0.45 }));
    if (species === 'dragon') {
      [-0.048, 0.048].forEach(function (nx) {
        var ns = new THREE.Mesh(tG(new THREE.SphereGeometry(0.018, 10, 10)), noseM);
        ns.position.set(nx, -0.085, sampler.sampleHeadZ(nx, -0.085, noseSurfZ) + 0.012); faceGroup.add(ns);
      });
    } else if (species !== 'spirit') {
      var nose = new THREE.Mesh(tG(new THREE.SphereGeometry(species === 'dog' ? 0.056 : 0.038, 16, 14)), noseM);
      nose.scale.set(1.25, 0.85, 0.78); nose.position.set(0, -0.095, noseSurfZ + 0.012); faceGroup.add(nose);
    }
    [-1, 1].forEach(function (side) {
      var mc = new THREE.CatmullRomCurve3(vecList(THREE, [[0, -0.145, mouthSurfZ + 0.009], [side * 0.045, -0.185, mouthSurfZ + 0.007], [side * 0.092, -0.155, mouthSurfZ - 0.005]]));
      faceGroup.add(new THREE.Mesh(tG(new THREE.TubeGeometry(mc, 12, 0.011, 8, false)), darkMat));
    });
    var tongueMesh = new THREE.Mesh(tG(new THREE.SphereGeometry(0.036, 12, 10)), tM(new THREE.MeshPhysicalMaterial({ color: 0xf27f8e, roughness: 0.3, clearcoat: 0.4 })));
    tongueMesh.scale.set(1.0, 0.78, 0.48); tongueMesh.position.set(0, -0.195, mouthSurfZ + 0.008); tongueMesh.visible = false; faceGroup.add(tongueMesh);

    if (species === 'hamster') {
      var tm = tM(new THREE.MeshPhysicalMaterial({ color: 0xffffff, roughness: 0.2, clearcoat: 0.6 }));
      [-0.018, 0.018].forEach(function (tx) { var t = new THREE.Mesh(tG(new THREE.BoxGeometry(0.026, 0.032, 0.016)), tm); t.position.set(tx, -0.182, mouthSurfZ + 0.009); faceGroup.add(t); });
    }
    if (species === 'cat') {
      var wm = tM(new THREE.MeshBasicMaterial({ color: 0x8e7a6e }));
      [-1, 1].forEach(function (side) {
        [-0.08, -0.15].forEach(function (wy, idx) {
          var wz = sampler.sampleHeadZ(side * 0.34, wy, profile.rz * 0.72);
          var wc = new THREE.CatmullRomCurve3(vecList(THREE, [[side * 0.34, wy, wz + 0.004], [side * 0.54, wy + (idx === 0 ? 0.025 : -0.02), wz - 0.02], [side * 0.70, wy + (idx === 0 ? 0.035 : -0.04), wz - 0.07]]));
          faceGroup.add(new THREE.Mesh(tG(new THREE.TubeGeometry(wc, 8, 0.005, 6, false)), wm));
        });
      });
    }

    // Ears / horns / mane / ahoge
    var ears = [];
    if (species === 'cat' || species === 'rabbit') {
      var ac = new THREE.CatmullRomCurve3(vecList(THREE, [[0, headTopY - 0.03, 0.02], [0.05, headTopY + 0.11, 0.05], [-0.04, headTopY + 0.16, 0.04]]));
      headBone.add(new THREE.Mesh(tG(createTaperedTube(THREE, ac, 14, function (t) { return 0.034 * (1 - t * 0.75); }, 8)), solidMat));
    }

    if (species === 'cat' || (species === 'dog' && (coat.id === 'shiba' || coat.id === 'corgi')) || species === 'unicorn') {
      var eHS = species === 'unicorn' ? 1.06 : 1.00, eWS = species === 'unicorn' ? 0.80 : 1.00;
      var eG = tG(sculptPlushEarShell(THREE, false, eHS, eWS));
      var iG = tG(sculptPlushEarShell(THREE, true, eHS, eWS));
      [-1, 1].forEach(function (side) {
        var ep = new THREE.Group();
        ep.position.set(side * 0.36 * stage.headS, sampler.sampleHeadY(side * 0.36, 0.0, profile.ry * 0.8) * stage.headS - 0.09, -0.01);
        ep.rotation.set(0.08, side * -0.18, side * -0.34); ep.scale.setScalar(stage.earS);
        var earMat = (species === 'cat' && coat.id === 'calico')
          ? tM(makeCoatMaterial(THREE, finish, side < 0 ? coat.patch1 : coat.patch2, bumpBank, spEx))
          : (species === 'cat' && coat.id === 'ginger' ? pawToneMat : solidMat);
        var o = new THREE.Mesh(eG, earMat); o.castShadow = true;
        var inn = new THREE.Mesh(iG, innerEarMat); inn.position.set(0, 0.035, 0.048);
        ep.add(o, inn); headBone.add(ep); ears.push({ pivot: ep, side: side, baseRotZ: ep.rotation.z, lop: false });
      });
    } else if (species === 'rabbit' || (species === 'dog' && (coat.id === 'bichon' || coat.id === 'golden'))) {
      var isRab = species === 'rabbit';
      var lG = tG(sculptLopEarGeo(THREE, isRab ? 0.88 : 0.52, isRab ? 0.155 : 0.145));
      var lInG = tG(sculptLopEarGeo(THREE, isRab ? 0.72 : 0.40, isRab ? 0.095 : 0.088));
      [-1, 1].forEach(function (side) {
        var ep = new THREE.Group(); ep.position.set(side * (isRab ? 0.44 : 0.46) * stage.headS, 0.25 * stage.headS, 0.02);
        ep.scale.set(side * stage.earS, stage.earS, stage.earS);
        var o = new THREE.Mesh(lG, solidMat); o.castShadow = true;
        var inn = new THREE.Mesh(lInG, innerEarMat); inn.position.set(-0.015, -0.05, 0.038);
        ep.add(o, inn); headBone.add(ep); ears.push({ pivot: ep, side: side, baseRotZ: 0, lop: true });
      });
    } else if (species === 'hamster') {
      var cG = tG(new THREE.SphereGeometry(0.17, 16, 14)); cG.scale(1, 0.92, 0.48);
      var cIG = tG(new THREE.SphereGeometry(0.11, 12, 10)); cIG.scale(1, 0.9, 0.32);
      [-1, 1].forEach(function (side) {
        var ep = new THREE.Group(); ep.position.set(side * 0.42 * stage.headS, 0.42 * stage.headS, -0.02);
        ep.rotation.set(0.12, side * 0.22, side * -0.35); ep.scale.setScalar(stage.earS);
        var o = new THREE.Mesh(cG, solidMat); o.castShadow = true; var inn = new THREE.Mesh(cIG, innerEarMat); inn.position.z = 0.055;
        ep.add(o, inn); headBone.add(ep); ears.push({ pivot: ep, side: side, baseRotZ: ep.rotation.z, lop: false });
      });
    } else if (species === 'dragon') {
      var hM = tM(new THREE.MeshPhysicalMaterial({ color: 0xf6df9c, roughness: 0.26, metalness: 0.18, clearcoat: 0.72 })), dhG = tG(sculptDragonHornGeo(THREE));
      var fG = tG(new THREE.SphereGeometry(0.16, 14, 12)); fG.scale(1.35, 0.72, 0.26);
      [-1, 1].forEach(function (side) {
        var hm = new THREE.Mesh(dhG, hM); hm.position.set(side * 0.24 * stage.headS, headTopY - 0.05, 0.02); hm.scale.set(side * stage.earS, stage.earS, stage.earS); hm.castShadow = true; headBone.add(hm);
        var ep = new THREE.Group(); ep.position.set(side * 0.56 * stage.headS, 0.08 * stage.headS, -0.04); ep.rotation.set(0.1, side * -0.35, side * 0.24); ep.scale.setScalar(stage.earS);
        var fn = new THREE.Mesh(fG, shadowMat); fn.castShadow = true; ep.add(fn); headBone.add(ep); ears.push({ pivot: ep, side: side, baseRotZ: ep.rotation.z, lop: false });
      });
    } else if (species === 'spirit') {
      var wM = tM(new THREE.MeshPhysicalMaterial({ color: new THREE.Color(coat.accent), emissive: new THREE.Color(coat.base), emissiveIntensity: 0.35, roughness: 0.16, clearcoat: 0.9, transparent: true, opacity: 0.84 }));
      var cg = tG(createTaperedTube(THREE, new THREE.CatmullRomCurve3(vecList(THREE, [[0, -0.14, 0], [0.12, 0.02, 0.03], [0.06, 0.24, -0.02]])), 16, function (t) { return 0.055 * Math.sin(Math.max(0.08, Math.min(0.95, t)) * Math.PI); }, 10));
      [-1, 1].forEach(function (side) {
        var ep = new THREE.Group(); ep.position.set(side * 0.66 * stage.headS, 0.26 * stage.headS, -0.02); ep.scale.set(side * stage.earS, stage.earS, stage.earS);
        ep.add(new THREE.Mesh(cg, wM)); headBone.add(ep); ears.push({ pivot: ep, side: side, baseY: ep.position.y, baseRotZ: 0, floating: true });
      });
      var sm = new THREE.Mesh(tG(new THREE.OctahedronGeometry(0.052, 0)), tM(new THREE.MeshBasicMaterial({ color: 0xfff8d8 })));
      sm.scale.set(0.85, 1.35, 0.35); sm.position.set(0, 0.24 * stage.headS, sampler.sampleHeadZ(0, 0.24, profile.rz * 0.82) * stage.headS + 0.015); headBone.add(sm);
    }

    if (species === 'unicorn') {
      var uHM = tM(new THREE.MeshPhysicalMaterial({ color: 0xf9e4a8, roughness: 0.18, metalness: 0.22, clearcoat: 0.90, clearcoatRoughness: 0.08 }));
      var uH = new THREE.Mesh(tG(sculptUnicornHornGeo(THREE)), uHM); uH.position.set(0, headTopY - 0.05, 0.16 * stage.headS); uH.rotation.x = 0.24; uH.castShadow = true; headBone.add(uH);
      [coat.mane1 || '#F7B7D2', coat.mane2 || '#C8B8F6', coat.mane3 || '#AEE4F8'].forEach(function (mc, mi) {
        var curve = new THREE.CatmullRomCurve3(vecList(THREE, [[(mi - 1) * 0.09, headTopY - 0.02, 0.08 - mi * 0.06], [(mi - 1) * 0.14, headTopY + 0.06, -0.26 - mi * 0.04], [(mi - 1) * 0.12, 0.05 - mi * 0.12, -0.58], [(mi - 1) * 0.08, -0.28 - mi * 0.10, -0.52]]));
        var m = new THREE.Mesh(tG(createTaperedTube(THREE, curve, 20, function (t) { return 0.085 * (0.45 + 0.55 * Math.sin(t * Math.PI)); }, 10)), tM(makeCoatMaterial(THREE, finish, mc, bumpBank)));
        m.castShadow = true; headBone.add(m);
      });
    }

    // Tail & back features
    var tailBone = new THREE.Group(); tailBone.position.set(0, -0.22 * stage.bodyS, -0.44 * stage.bodyS); bodyBone.add(tailBone);
    var spiritOrbs = [], tailLight = null;
    if (species === 'cat') {
      var ct = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.14, 0.08, -0.34], [0.32, 0.42, -0.38], [0.24, 0.72, -0.22]]));
      tailBone.add(tag(new THREE.Mesh(tG(createTaperedTube(THREE, ct, 24, function (t) { return (0.085 + 0.03 * Math.sin(t * Math.PI)) * stage.tailS; }, 12)), solidMat), 'tail'));
      var tip = tag(new THREE.Mesh(tG(new THREE.SphereGeometry(0.105 * stage.tailS, 14, 12)), bellyMat), 'tail'); tip.position.set(0.24, 0.72, -0.22); tailBone.add(tip);
    } else if (species === 'dog') {
      if (coat.id === 'corgi') {
        var st = tag(new THREE.Mesh(tG(new THREE.SphereGeometry(0.13 * stage.tailS, 16, 14)), bellyMat), 'tail'); st.position.set(0, 0.06, -0.05); tailBone.add(st);
      } else if (coat.id === 'golden') {
        var gc = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.10, 0.14, -0.28], [0.24, 0.36, -0.38]]));
        tailBone.add(tag(new THREE.Mesh(tG(createTaperedTube(THREE, gc, 20, function (t) { return (0.085 + 0.045 * Math.sin(t * Math.PI)) * stage.tailS; }, 10)), solidMat), 'tail'));
      } else {
        var dc = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.08, 0.24, -0.22], [0.02, 0.44, -0.06], [-0.04, 0.30, 0.04]]));
        tailBone.add(tag(new THREE.Mesh(tG(createTaperedTube(THREE, dc, 22, function (t) { return (0.095 + 0.025 * Math.sin(t * Math.PI)) * stage.tailS; }, 12)), solidMat), 'tail'));
      }
    } else if (species === 'rabbit') {
      [[0, 0.04, -0.04], [0.06, 0.09, -0.07], [-0.06, 0.08, -0.07], [0, 0.12, -0.10]].forEach(function (pt) {
        var pf = tag(new THREE.Mesh(tG(new THREE.SphereGeometry(0.095 * stage.tailS, 12, 12)), bellyMat), 'tail');
        pf.position.set(pt[0] * stage.tailS, pt[1] * stage.tailS, pt[2] * stage.tailS); tailBone.add(pf);
      });
    } else if (species === 'hamster') {
      var bn = tag(new THREE.Mesh(tG(new THREE.SphereGeometry(0.085 * stage.tailS, 12, 12)), bellyMat), 'tail'); bn.position.set(0, 0.02, -0.04); tailBone.add(bn);
    } else if (species === 'dragon') {
      var dtc = new THREE.CatmullRomCurve3(vecList(THREE, [[0, 0, 0], [0.12, -0.02, -0.34], [0.32, 0.14, -0.52], [0.42, 0.42, -0.44]]));
      tailBone.add(tag(new THREE.Mesh(tG(createTaperedTube(THREE, dtc, 24, function (t) { return 0.14 * (1 - t * 0.68) * stage.tailS; }, 12)), solidMat), 'tail'));
      var spM = tM(new THREE.MeshPhysicalMaterial({ color: 0xf5d47d, roughness: 0.25, metalness: 0.22, clearcoat: 0.7 }));
      for (var si = 0; si < 5; si++) {
        var sp = new THREE.Mesh(tG(new THREE.SphereGeometry((0.052 - si * 0.005) * stage.bodyS, 10, 10)), spM);
        sp.position.set(0, (0.34 - si * 0.12) * stage.bodyS, (-0.42 - si * 0.03) * stage.bodyS); bodyBone.add(sp);
      }
      var fO = new THREE.Mesh(tG(new THREE.SphereGeometry(0.115 * stage.tailS, 14, 12)), tM(new THREE.MeshBasicMaterial({ color: new THREE.Color(coat.flameOuter || '#FFAA55'), transparent: true, opacity: 0.78 })));
      fO.scale.set(0.88, 1.32, 0.88); fO.position.set(0.42, 0.47, -0.44);
      var fI = new THREE.Mesh(tG(new THREE.SphereGeometry(0.062 * stage.tailS, 10, 10)), tM(new THREE.MeshBasicMaterial({ color: new THREE.Color(coat.flameInner || '#FFF4B8') })));
      fI.position.set(0.42, 0.45, -0.44);
      tailLight = new THREE.PointLight(new THREE.Color(coat.flameOuter || '#FFAA55'), 0.75, 2.8, 1.8); tailLight.position.set(0.42, 0.48, -0.44);
      tailBone.add(fO, fI, tailLight);
      [-1, 1].forEach(function (side) {
        var dw = new THREE.Mesh(tG(new THREE.SphereGeometry(0.20 * stage.bodyS, 14, 12)), shadowMat);
        dw.scale.set(1.3, 0.85, 0.22); dw.position.set(side * 0.40 * stage.bodyS, 0.16 * stage.bodyS, -0.34 * stage.bodyS); dw.rotation.set(0.2, side * -0.45, side * 0.35); bodyBone.add(dw);
      });
    } else if (species === 'unicorn') {
      [coat.mane1 || '#F7B7D2', coat.mane2 || '#C8B8F6', coat.mane3 || '#AEE4F8'].forEach(function (uc, ui) {
        var ph = (ui - 1) * 0.12;
        var uC = new THREE.CatmullRomCurve3(vecList(THREE, [[ph * 0.3, 0.04, 0], [ph * 1.4, -0.02, -0.28], [ph * 2.2 + 0.12, 0.18 + ui * 0.04, -0.52], [ph * 1.6 + 0.18, 0.02, -0.66]]));
        tailBone.add(tag(new THREE.Mesh(tG(createTaperedTube(THREE, uC, 22, function (t) { return 0.075 * (0.4 + 0.6 * Math.sin(t * Math.PI)) * stage.tailS; }, 10)), tM(makeCoatMaterial(THREE, finish, uc, bumpBank))), 'tail'));
      });
    } else if (species === 'spirit') {
      var oM = tM(new THREE.MeshPhysicalMaterial({ color: 0xffffff, emissive: new THREE.Color(coat.accent), emissiveIntensity: 0.65, roughness: 0.1, clearcoat: 1.0, transparent: true, opacity: 0.86 }));
      for (var oi = 0; oi < 3; oi++) {
        var orb = tag(new THREE.Mesh(tG(new THREE.SphereGeometry((0.085 - oi * 0.014) * stage.tailS, 14, 12)), oM), 'tail');
        orb.position.set(Math.cos(oi * 2.1) * 0.34, 0.14 + oi * 0.16, -0.32); tailBone.add(orb);
        spiritOrbs.push({ mesh: orb, phase: oi * 2.1, radius: 0.28 + oi * 0.06, baseY: 0.14 + oi * 0.15 });
      }
    }

    return {
      species: species, coat: coat, stage: stage, root: rootGroup, squashBone: squashBone, bodyBone: bodyBone, headBone: headBone,
      eyeLeft: eyeSockets[0], eyeRight: eyeSockets[1], eyesOpenGroup: eyesOpenGroup, eyesHappyGroup: eyesHappyGroup, eyesSleepGroup: eyesSleepGroup,
      eyelids: eyelids, tongueMesh: tongueMesh, ears: ears, tailBone: tailBone, spiritOrbs: spiritOrbs, spiritRing: spiritRing, tailLight: tailLight,
      headTopY: headTopY, neckY: 0.42 * stage.bodyS, backZ: -0.44 * stage.bodyS, bodyS: stage.bodyS, headS: stage.headS,
      hitMeshes: hitMeshes, sampleHeadZ: sampler.sampleHeadZ, sampleHeadY: sampler.sampleHeadY,
      dispose: function () {
        sampler.dispose();
        disposables.geos.forEach(function (g) { g.dispose(); });
        disposables.mats.forEach(function (m) { m.dispose(); });
        disposables.texs.forEach(function (t) { t.dispose(); });
      }
    };
  }

  var api = {
    SPECIES_COATS: SPECIES_COATS, STAGE_SCALES: STAGE_SCALES, SPECIES_PROFILES: SPECIES_PROFILES, FINISH_PARAMS: FINISH_PARAMS,
    getCoat: getCoat, makeCoatMaterial: makeCoatMaterial, createTaperedTube: createTaperedTube, sculptDragonHornGeo: sculptDragonHornGeo, createPetModel: createPetModel
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.PetSpecies = api;
})(typeof window !== 'undefined' ? window : globalThis);
