(function (root) {
  'use strict';

  function disposeTree(obj) {
    if (!obj) return;
    obj.traverse(function (n) {
      if (n.geometry) n.geometry.dispose();
      if (n.material) (Array.isArray(n.material) ? n.material : [n.material]).forEach(function (m) { m.dispose(); });
    });
  }

  function buildHeadAccessory(THREE, id, rig) {
    if (!id || id === 'none') return null;
    var g = new THREE.Group(); g.position.set(0, rig.headTopY - 0.005, 0.02);
    if (id === 'crown') {
      var gold = new THREE.MeshPhysicalMaterial({ color: 0xeab954, roughness: 0.24, metalness: 0.72, clearcoat: 0.8, envMapIntensity: 0.85 });
      var base = new THREE.Mesh(new THREE.CylinderGeometry(0.16, 0.145, 0.09, 20), gold); base.position.y = 0.045; g.add(base);
      var pMat = new THREE.MeshPhysicalMaterial({ color: 0xfff8ec, roughness: 0.12, clearcoat: 1.0 });
      for (var i = 0; i < 5; i++) {
        var a = (i / 5) * Math.PI * 2, sx = Math.sin(a) * 0.135, cz = Math.cos(a) * 0.135;
        var pt = new THREE.Mesh(new THREE.ConeGeometry(0.046, 0.11, 10), gold); pt.position.set(sx, 0.125, cz); g.add(pt);
        var pr = new THREE.Mesh(new THREE.SphereGeometry(0.022, 10, 10), pMat); pr.position.set(sx, 0.18, cz); g.add(pr);
      }
      var ruby = new THREE.Mesh(new THREE.OctahedronGeometry(0.036, 0), new THREE.MeshPhysicalMaterial({ color: 0xe64556, roughness: 0.12, clearcoat: 1.0 }));
      ruby.position.set(0, 0.055, 0.155); g.add(ruby);
    } else if (id === 'beret') {
      var felt = new THREE.MeshPhysicalMaterial({ color: 0xc96b5c, roughness: 0.88, sheen: 0.85, sheenRoughness: 0.5 });
      var cap = new THREE.Mesh(new THREE.SphereGeometry(0.32, 24, 18), felt); cap.scale.set(1.12, 0.42, 1.08); cap.position.set(0.08, 0.06, -0.02); cap.rotation.z = -0.22;
      var stem = new THREE.Mesh(new THREE.CylinderGeometry(0.014, 0.018, 0.08, 8), felt); stem.position.set(0.11, 0.18, -0.02);
      g.add(cap, stem);
    } else if (id === 'daisy') {
      var pM = new THREE.MeshPhysicalMaterial({ color: 0xfffdf8, roughness: 0.38, clearcoat: 0.25 });
      var fG = new THREE.Group(); fG.position.set(0.24, -0.02, 0.18); fG.rotation.set(0.3, 0.4, -0.35);
      for (var p = 0; p < 7; p++) {
        var pa = (p / 7) * Math.PI * 2, pet = new THREE.Mesh(new THREE.SphereGeometry(0.058, 10, 10), pM);
        pet.scale.set(1.35, 0.52, 0.65); pet.position.set(Math.cos(pa) * 0.095, 0, Math.sin(pa) * 0.095); pet.rotation.y = -pa; fG.add(pet);
      }
      fG.add(new THREE.Mesh(new THREE.SphereGeometry(0.055, 12, 10), new THREE.MeshPhysicalMaterial({ color: 0xf7ca58, roughness: 0.42 })));
      g.add(fG);
    } else if (id === 'ribbon') {
      var sat = new THREE.MeshPhysicalMaterial({ color: 0xee859a, roughness: 0.34, sheen: 0.65, clearcoat: 0.35 });
      var rG = new THREE.Group(); rG.position.set(0.22, -0.02, 0.14); rG.rotation.set(0.22, 0.35, -0.32);
      [-1, 1].forEach(function (side) {
        var lp = new THREE.Mesh(new THREE.SphereGeometry(0.09, 14, 12), sat); lp.scale.set(1.25, 0.78, 0.48); lp.position.set(side * 0.095, 0.02, 0); lp.rotation.z = side * 0.18; rG.add(lp);
      });
      rG.add(new THREE.Mesh(new THREE.SphereGeometry(0.045, 12, 10), sat)); g.add(rG);
    } else return null;
    rig.headBone.add(g);
    return g;
  }

  function buildNeckAccessory(THREE, id, rig, bumpBank) {
    if (!id || id === 'none') return null;
    var g = new THREE.Group(); g.position.set(0, rig.neckY, 0.04); var swayTail = null;
    if (id === 'bowtie') {
      var m = new THREE.MeshPhysicalMaterial({ color: 0xc93b4b, roughness: 0.35, sheen: 0.6, clearcoat: 0.3 });
      var bow = new THREE.Group(); bow.position.set(0, -0.04, 0.38 * rig.bodyS);
      [-1, 1].forEach(function (s) {
        var w = new THREE.Mesh(new THREE.ConeGeometry(0.088, 0.15, 12), m); w.rotation.z = s * Math.PI * 0.5; w.scale.set(0.85, 1, 0.48); w.position.x = s * 0.075; bow.add(w);
      });
      bow.add(new THREE.Mesh(new THREE.SphereGeometry(0.042, 12, 10), m)); g.add(bow);
    } else if (id === 'scarf') {
      var kM = new THREE.MeshPhysicalMaterial({ color: 0xd06d4a, roughness: 0.86, sheen: 0.85, sheenRoughness: 0.48, sheenColor: new THREE.Color(0xffc9b2), envMapIntensity: 0.26, bumpMap: bumpBank ? bumpBank.knit : null, bumpScale: bumpBank && bumpBank.knit ? 0.020 : 0 });
      var ring = new THREE.Mesh(new THREE.TorusGeometry(0.36 * rig.bodyS, 0.076, 16, 32), kM); ring.rotation.x = Math.PI * 0.5 + 0.08; ring.position.y = -0.02; ring.castShadow = true; g.add(ring);
      var stripe = new THREE.Mesh(new THREE.TorusGeometry(0.38 * rig.bodyS, 0.020, 10, 28), new THREE.MeshStandardMaterial({ color: 0xfbf0e2, roughness: 0.9 }));
      stripe.rotation.x = Math.PI * 0.5 + 0.08; stripe.position.y = -0.04; g.add(stripe);
      swayTail = new THREE.Group(); swayTail.position.set(0.19 * rig.bodyS, -0.04, 0.32 * rig.bodyS);
      var tG = new THREE.CapsuleGeometry(0.058, 0.24, 8, 12); tG.scale(1.15, 1, 0.48);
      var tM = new THREE.Mesh(tG, kM); tM.position.set(0, -0.15, 0.02); tM.castShadow = true; swayTail.add(tM); g.add(swayTail);
    } else if (id === 'bell') {
      var col = new THREE.Mesh(new THREE.TorusGeometry(0.34 * rig.bodyS, 0.032, 12, 28), new THREE.MeshPhysicalMaterial({ color: 0xd95b6a, roughness: 0.45 })); col.rotation.x = Math.PI * 0.5;
      var bell = new THREE.Mesh(new THREE.SphereGeometry(0.068, 16, 14), new THREE.MeshPhysicalMaterial({ color: 0xf6cf68, roughness: 0.16, metalness: 0.78, clearcoat: 0.9 }));
      bell.position.set(0, -0.075, 0.36 * rig.bodyS); g.add(col, bell);
    } else if (id === 'lace') {
      var lM = new THREE.MeshPhysicalMaterial({ color: 0xfff8f0, roughness: 0.62, sheen: 0.5 });
      for (var i = 0; i < 12; i++) {
        var a = (i / 12) * Math.PI * 2, sc = new THREE.Mesh(new THREE.SphereGeometry(0.062, 10, 10), lM);
        sc.scale.set(1, 0.42, 1.15); sc.position.set(Math.sin(a) * 0.34 * rig.bodyS, -0.04, Math.cos(a) * 0.34 * rig.bodyS); g.add(sc);
      }
    } else return null;
    rig.bodyBone.add(g);
    return { group: g, swayTail: swayTail };
  }

  function buildBackAccessory(THREE, id, auraActive, rig) {
    var g = new THREE.Group(), hasAny = false, wings = [], auraGroup = null;
    if (id === 'wings') {
      hasAny = true;
      var wM = new THREE.MeshPhysicalMaterial({ color: 0xf2e4ff, emissive: 0xcbb6f7, emissiveIntensity: 0.18, roughness: 0.15, clearcoat: 1.0, transparent: true, opacity: 0.78 });
      [-1, 1].forEach(function (side) {
        var wp = new THREE.Group(); wp.position.set(side * 0.16 * rig.bodyS, 0.14 * rig.bodyS, rig.backZ);
        var u = new THREE.Mesh(new THREE.SphereGeometry(0.24 * rig.bodyS, 16, 14), wM); u.scale.set(1.45, 0.85, 0.14); u.position.set(side * 0.28 * rig.bodyS, 0.12 * rig.bodyS, -0.04); u.rotation.z = side * 0.34;
        var l = new THREE.Mesh(new THREE.SphereGeometry(0.15 * rig.bodyS, 12, 12), wM); l.scale.set(1.2, 0.78, 0.12); l.position.set(side * 0.22 * rig.bodyS, -0.10 * rig.bodyS, -0.04); l.rotation.z = side * -0.22;
        wp.add(u, l); g.add(wp); wings.push({ pivot: wp, side: side });
      });
    } else if (id === 'pack') {
      hasAny = true;
      var bag = new THREE.Mesh(new THREE.CapsuleGeometry(0.18 * rig.bodyS, 0.16 * rig.bodyS, 10, 14), new THREE.MeshPhysicalMaterial({ color: 0x9ab8d4, roughness: 0.72, sheen: 0.45 }));
      bag.scale.set(1.1, 1, 0.65); bag.position.set(0, 0.04 * rig.bodyS, rig.backZ - 0.12);
      var pk = new THREE.Mesh(new THREE.SphereGeometry(0.11 * rig.bodyS, 12, 10), new THREE.MeshPhysicalMaterial({ color: 0xf4e4c8, roughness: 0.7 }));
      pk.scale.set(1.15, 0.85, 0.5); pk.position.set(0, -0.04 * rig.bodyS, rig.backZ - 0.22); g.add(bag, pk);
    }
    if (id === 'aura' || auraActive) {
      hasAny = true; auraGroup = new THREE.Group(); auraGroup.position.set(0, 0.28 * rig.bodyS, 0);
      var halo = new THREE.Mesh(new THREE.TorusGeometry(0.84, 0.012, 10, 48), new THREE.MeshBasicMaterial({ color: 0xffe49c, transparent: true, opacity: 0.68 }));
      halo.rotation.x = Math.PI * 0.44; auraGroup.add(halo);
      var stM = new THREE.MeshBasicMaterial({ color: 0xfff5c8 });
      for (var s = 0; s < 6; s++) {
        var a = (s / 6) * Math.PI * 2, st = new THREE.Mesh(new THREE.OctahedronGeometry(0.042, 0), stM);
        st.position.set(Math.cos(a) * 0.86, Math.sin(a * 2) * 0.14, Math.sin(a) * 0.86); auraGroup.add(st);
      }
      g.add(auraGroup);
    }
    if (!hasAny) return null;
    rig.bodyBone.add(g);
    return { group: g, wings: wings, auraGroup: auraGroup };
  }

  function buildStageProp(THREE, id, stageGroup, bumpBank) {
    if (!id || id === 'none') return null;
    var g = new THREE.Group();
    if (id === 'lamp') {
      g.position.set(-1.02, 0.02, -0.18);
      var st = new THREE.Mesh(new THREE.CylinderGeometry(0.078, 0.125, 0.34, 18), new THREE.MeshPhysicalMaterial({ color: 0xefe3d4, roughness: 0.40, clearcoat: 0.25, envMapIntensity: 0.45 })); st.position.y = 0.17; st.castShadow = true;
      var cp = new THREE.Mesh(new THREE.SphereGeometry(0.26, 24, 18, 0, Math.PI * 2, 0, Math.PI * 0.58), new THREE.MeshPhysicalMaterial({ color: 0xffe4bd, emissive: 0xffb866, emissiveIntensity: 0.38, roughness: 0.34, clearcoat: 0.25, envMapIntensity: 0.40 }));
      cp.position.y = 0.31; cp.scale.set(1.04, 0.86, 1.04); cp.castShadow = true; cp.userData.isLampShade = true;
      g.add(st, cp);
    } else if (id === 'yarn') {
      g.position.set(1.16, 0.21, 0.18);
      var b = new THREE.Mesh(new THREE.SphereGeometry(0.20, 20, 18), new THREE.MeshPhysicalMaterial({ color: 0xf2b5c4, roughness: 0.86, sheen: 0.9, bumpMap: bumpBank ? bumpBank.knit : null, bumpScale: bumpBank && bumpBank.knit ? 0.018 : 0 })); b.castShadow = true; g.add(b);
    } else if (id === 'plant') {
      g.position.set(-1.18, 0.04, 0.24);
      var pot = new THREE.Mesh(new THREE.CylinderGeometry(0.15, 0.11, 0.20, 18), new THREE.MeshPhysicalMaterial({ color: 0xc97b58, roughness: 0.72 })); pot.position.y = 0.10; pot.castShadow = true;
      var lM = new THREE.MeshPhysicalMaterial({ color: 0x8bc38c, roughness: 0.45, clearcoat: 0.25 });
      var sk = new THREE.Mesh(new THREE.CylinderGeometry(0.015, 0.018, 0.18, 8), lM); sk.position.y = 0.26;
      [-1, 1].forEach(function (s) { var lf = new THREE.Mesh(new THREE.SphereGeometry(0.09, 12, 10), lM); lf.scale.set(1.35, 0.35, 0.8); lf.position.set(s * 0.09, 0.35, 0); lf.rotation.z = s * 0.45; g.add(lf); });
      g.add(pot, sk);
    } else if (id === 'starPillow') {
      g.position.set(1.14, 0.17, -0.18);
      var pM = new THREE.MeshPhysicalMaterial({ color: 0xfbe098, roughness: 0.84, sheen: 0.9 });
      var cr = new THREE.Mesh(new THREE.SphereGeometry(0.20, 16, 14), pM); cr.scale.set(1.1, 0.65, 1.1); g.add(cr);
      for (var i = 0; i < 5; i++) {
        var a = (i / 5) * Math.PI * 2, arm = new THREE.Mesh(new THREE.ConeGeometry(0.095, 0.24, 12), pM);
        arm.rotation.z = -Math.PI * 0.5; arm.rotation.y = a; arm.position.set(Math.cos(a) * 0.17, 0, -Math.sin(a) * 0.17); g.add(arm);
      }
    } else return null;
    stageGroup.add(g);
    return g;
  }

  function createNapBlanket(THREE, bumpBank) {
    var mat = new THREE.MeshPhysicalMaterial({ color: 0xf4dfd2, roughness: 0.88, sheen: 0.95, sheenRoughness: 0.48, bumpMap: bumpBank ? bumpBank.knit : null, bumpScale: bumpBank && bumpBank.knit ? 0.022 : 0, side: THREE.DoubleSide });
    var geo = new THREE.SphereGeometry(0.68, 28, 18, 0, Math.PI * 2, 0, Math.PI * 0.54); geo.scale(1.06, 0.72, 1.12);
    var mesh = new THREE.Mesh(geo, mat); mesh.position.set(0, 0.24, 0.08); mesh.visible = false; mesh.castShadow = mesh.receiveShadow = true;
    return mesh;
  }

  function buildSnackMesh(THREE, species) {
    var g = new THREE.Group(); g.position.y = 0.065;
    if (species === 'cat') {
      var fm = new THREE.MeshPhysicalMaterial({ color: 0xe6a664, roughness: 0.55 });
      var bd = new THREE.Mesh(new THREE.SphereGeometry(0.09, 12, 10), fm); bd.scale.set(1.45, 0.55, 0.72);
      var tl = new THREE.Mesh(new THREE.ConeGeometry(0.06, 0.09, 8), fm); tl.rotation.z = Math.PI * 0.5; tl.position.x = -0.13; g.add(bd, tl);
    } else if (species === 'dog') {
      var bm = new THREE.MeshPhysicalMaterial({ color: 0xebd09e, roughness: 0.58 });
      var bar = new THREE.Mesh(new THREE.CapsuleGeometry(0.032, 0.14, 6, 10), bm); bar.rotation.z = Math.PI * 0.5; g.add(bar);
      [[-0.08, 0.03], [-0.08, -0.03], [0.08, 0.03], [0.08, -0.03]].forEach(function (k) { var kn = new THREE.Mesh(new THREE.SphereGeometry(0.034, 8, 8), bm); kn.position.set(k[0], 0, k[1]); g.add(kn); });
    } else if (species === 'rabbit') {
      var cr = new THREE.Mesh(new THREE.ConeGeometry(0.058, 0.22, 12), new THREE.MeshPhysicalMaterial({ color: 0xf28742, roughness: 0.48 })); cr.rotation.z = -Math.PI * 0.5;
      var lf = new THREE.Mesh(new THREE.SphereGeometry(0.048, 10, 8), new THREE.MeshPhysicalMaterial({ color: 0x76b868, roughness: 0.5 })); lf.position.x = -0.12; g.add(cr, lf);
    } else if (species === 'hamster') {
      var ck = new THREE.Mesh(new THREE.CylinderGeometry(0.10, 0.10, 0.04, 16), new THREE.MeshPhysicalMaterial({ color: 0xe7bc7a, roughness: 0.65 }));
      var sd = new THREE.Mesh(new THREE.SphereGeometry(0.028, 8, 8), new THREE.MeshPhysicalMaterial({ color: 0x4b403c, roughness: 0.35 })); sd.scale.set(1.4, 0.6, 0.8); sd.position.y = 0.025; g.add(ck, sd);
    } else {
      var crust = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.085, 0.055, 16), new THREE.MeshPhysicalMaterial({ color: 0xefd09c, roughness: 0.6 }));
      var berryM = new THREE.MeshPhysicalMaterial({ color: 0xd9668c, roughness: 0.22, clearcoat: 0.85 });
      g.add(crust);
      [[0, 0.045, 0], [0.05, 0.038, 0.03], [-0.05, 0.038, 0.03], [0, 0.038, -0.05]].forEach(function (p) { var br = new THREE.Mesh(new THREE.SphereGeometry(0.034, 10, 10), berryM); br.position.set(p[0], p[1], p[2]); g.add(br); });
    }
    return g;
  }

  function createFxSystem(THREE, fxGroup, bumpBank) {
    var items = [], activeBall = null;
    function clearAll() {
      for (var i = 0; i < items.length; i++) { fxGroup.remove(items[i].mesh); disposeTree(items[i].mesh); }
      items.length = 0; activeBall = null;
    }
    function spawnHeart(pos) {
      var m = new THREE.MeshPhysicalMaterial({ color: 0xf57e96, roughness: 0.24, clearcoat: 0.85, transparent: true, opacity: 0.95 });
      var g = new THREE.Group();
      var l = new THREE.Mesh(new THREE.SphereGeometry(0.045, 10, 10), m); l.position.set(-0.032, 0.02, 0);
      var r = new THREE.Mesh(new THREE.SphereGeometry(0.045, 10, 10), m); r.position.set(0.032, 0.02, 0);
      var tp = new THREE.Mesh(new THREE.ConeGeometry(0.068, 0.095, 10), m); tp.rotation.x = Math.PI; tp.position.set(0, -0.038, 0);
      g.add(l, r, tp);
      g.position.set(pos.x + (Math.random() - 0.5) * 0.55, pos.y + (Math.random() - 0.5) * 0.2, pos.z + (Math.random() - 0.5) * 0.25);
      fxGroup.add(g); items.push({ kind: 'heart', mesh: g, age: 0, life: 1.4, vx: (Math.random() - 0.5) * 0.22, vy: 0.65 + Math.random() * 0.3 });
    }
    function spawnFeed(species) {
      var g = new THREE.Group();
      g.add(new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.20, 0.055, 22), new THREE.MeshPhysicalMaterial({ color: 0xfffaf2, roughness: 0.25, clearcoat: 0.6 })), buildSnackMesh(THREE, species));
      g.position.set(0, 0.06, 1.35); fxGroup.add(g); items.push({ kind: 'feed', mesh: g, age: 0, life: 2.4 });
    }
    function spawnClean() {
      var bM = new THREE.MeshPhysicalMaterial({ color: 0xd8f0ff, roughness: 0.06, clearcoat: 1.0, transparent: true, opacity: 0.55 });
      for (var i = 0; i < 16; i++) {
        var b = new THREE.Mesh(new THREE.SphereGeometry(0.055 + Math.random() * 0.065, 14, 12), bM.clone());
        var a = (i / 16) * Math.PI * 2 + Math.random() * 0.3;
        b.position.set(Math.cos(a) * (0.45 + Math.random() * 0.5), 0.25 + Math.random() * 0.6, Math.sin(a) * (0.45 + Math.random() * 0.4));
        fxGroup.add(b); items.push({ kind: 'bubble', mesh: b, age: 0, life: 2.4, vy: 0.45 + Math.random() * 0.35, wobble: Math.random() * 6.28 });
      }
    }
    function spawnPlay() {
      var ball = new THREE.Mesh(new THREE.SphereGeometry(0.14, 18, 16), new THREE.MeshPhysicalMaterial({ color: 0xf49eb0, roughness: 0.85, sheen: 0.9, bumpMap: bumpBank ? bumpBank.knit : null, bumpScale: bumpBank && bumpBank.knit ? 0.018 : 0 }));
      ball.position.set(-1.25, 1.75, 0.72); ball.castShadow = true; fxGroup.add(ball);
      var rec = { kind: 'ball', mesh: ball, age: 0, life: 2.6, vx: 1.15, vy: 0.35, vz: 0.08 }; items.push(rec); activeBall = rec;
    }
    function spawnCelebrate() {
      var sM = new THREE.MeshPhysicalMaterial({ color: 0xf9d876, emissive: 0xffc852, emissiveIntensity: 0.45, roughness: 0.2, metalness: 0.6, transparent: true, opacity: 1.0 });
      for (var i = 0; i < 18; i++) {
        var st = new THREE.Mesh(new THREE.OctahedronGeometry(0.055, 0), sM.clone()); st.position.set(0, 0.95, 0.1);
        var a = (i / 18) * Math.PI * 2, spd = 0.85 + Math.random() * 0.85;
        fxGroup.add(st); items.push({ kind: 'star', mesh: st, age: 0, life: 2.8, vx: Math.cos(a) * spd, vy: 1.2 + Math.random() * 1.1, vz: Math.sin(a) * spd });
      }
    }
    function update(dt) {
      for (var i = items.length - 1; i >= 0; i--) {
        var it = items[i]; it.age += dt; var p = it.age / it.life;
        if (p >= 1) { fxGroup.remove(it.mesh); disposeTree(it.mesh); if (activeBall === it) activeBall = null; items.splice(i, 1); continue; }
        if (it.kind === 'heart') {
          it.mesh.position.x += it.vx * dt; it.mesh.position.y += it.vy * dt; it.mesh.rotation.y += dt * 2.2; it.mesh.scale.setScalar(Math.min(1, p * 4) * (1 - p * 0.45));
        } else if (it.kind === 'feed') {
          it.mesh.position.z = p < 0.2 ? (1.35 - (p / 0.2) * 0.57) : 0.78; it.mesh.scale.setScalar(Math.max(0.01, p > 0.8 ? (1 - (p - 0.8) / 0.2) : 1));
        } else if (it.kind === 'bubble') {
          it.mesh.position.y += it.vy * dt; it.mesh.position.x += Math.sin(it.age * 3.4 + it.wobble) * 0.16 * dt; it.mesh.material.opacity = 0.55 * (1 - p);
        } else if (it.kind === 'ball') {
          it.vy -= 5.8 * dt; it.mesh.position.x += it.vx * dt; it.mesh.position.y += it.vy * dt; it.mesh.position.z += it.vz * dt; it.mesh.rotation.z -= it.vx * dt * 5;
          if (it.mesh.position.y < 0.16) { it.mesh.position.y = 0.16; it.vy = Math.abs(it.vy) * 0.62; it.vx *= 0.82; }
          if (p > 0.82) it.mesh.scale.setScalar(Math.max(0.01, 1 - (p - 0.82) / 0.18));
        } else if (it.kind === 'star') {
          it.vy -= 2.4 * dt; it.mesh.position.x += it.vx * dt; it.mesh.position.y += it.vy * dt; it.mesh.position.z += it.vz * dt;
          it.mesh.rotation.y += dt * 4; it.mesh.rotation.x += dt * 3; it.mesh.material.opacity = 1 - p;
        }
      }
    }
    return {
      spawnHeart: spawnHeart, spawnFeed: spawnFeed, spawnClean: spawnClean, spawnPlay: spawnPlay, spawnCelebrate: spawnCelebrate,
      getActiveBallPos: function () { return activeBall ? activeBall.mesh.position : null; }, update: update, clearAll: clearAll
    };
  }

  var api = {
    disposeTree: disposeTree, buildHeadAccessory: buildHeadAccessory, buildNeckAccessory: buildNeckAccessory,
    buildBackAccessory: buildBackAccessory, buildStageProp: buildStageProp, createNapBlanket: createNapBlanket, createFxSystem: createFxSystem
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.PetAccessories = api;
})(typeof window !== 'undefined' ? window : globalThis);
