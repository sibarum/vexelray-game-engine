# TODO

Known gaps. An entry is deleted when it is done, not ticked. The order of work is in
[architecture.md](architecture.md); this is what is noticed along the way.

- [ ] **No `Gui` tree as a technique.** A game drawing its own frame (window plan 2) and a GUI on a surface in the world
      both need vexelray-gui to drive layout, input and the frame from a host other than `GuiApp`. Not needed for plan 1.
      Layout, painting and input are public already; the frame's pacing, focus and popups are not (architecture.md,
      *A GUI in the world*). Write it up in vexelray-gui.
- [ ] **`Panel` has no roll for its camera** (vexelray, technique-panel): it takes a yaw and a pitch. A camera that is a
      motor needs `viewBasis` from a placement.
- [ ] **A material cannot read a picture** (game-shadelets). Its roles are given numbers only. Wanted for a GUI drawn
      through a texture, and for any textured mesh by step 5.
- [ ] **Bulk data cannot cross a lane** (vexelray-framework, T2.4): a payload may hold primitives, records and immutable
      collections, not a `float[]` or a `ByteBuffer`. A mesh or texture loaded by a job cannot reach the world as a
      message. Needs a deeply immutable bulk type, or a handle the processor treats as shareable as it does a feed.
      Argue it in vexelray-framework before game-scene's loading step (architecture.md, *Progressive loading*).
      Under vexelray-runtime the rule for a daemon's payload is intrabuf instead: `byte[]` is carried but aliases in
      the reader, and intrabuf's bundles (`docs/bundle-format.md`, motivated by a world keyframe) are where a snapshot
      or a mesh would go, though their binary body and shared blobs are proposals. Argue it in whichever the world
      lands on (architecture.md, open question 11), or in both.
- [ ] **One world lane is one core** (T1.1). Parallel systems on the CPU are a framework design change, or regions as
      lanes whose count is fixed at compile time (architecture.md, open question 8). vexelray-runtime does not change
      this: many daemon threads are allowed (its Q17), but their count is fixed at compile time too.
- [ ] **A world over budget bursts, it does not slow** (game-core, `WorldSteps`). It runs on kronometer's `Handoff`, so
      every step due runs: a driven tick carries up to a second (`Driven.maxAdvance`), walked one grid line at a time,
      and `maxCatchUp` never applies to it. A world whose steps cost more than its grid wants kronometer's `Dilated`,
      which forgives owed steps and slows world time instead. Choose per world, or offer both, before a world has
      steps that cost anything.
- [ ] **An event is trusted to be immutable** (game-core). Parts are checked when they are declared; an event is any
      `Object`, and a `Save` carries those not yet heard as they are. Declare events to the `Rules` as parts are, with a
      name and a version, which writing a save to a file needs anyway.
- [ ] **A behaviour costs far more than a system** (game-core). Each call builds the part's record from boxed fields
      through method handles, and a fresh `Act`. Adding a velocity to a position, measured once on 2026-12-22: 5.9 ms a
      step for 100,000 entities as a behaviour, 0.2 ms as a `WorldSystem`; 0.65 and 0.09 ms for 10,000. A generated
      reader per part would remove the boxing. Until then, what runs for thousands is a system.
- [ ] **An array a system keeps can change a published snapshot** (game-core, `Rows.floats` and its kind). It is the bare
      array, for speed; `Rows` refuses use after the call, but the array cannot. Documented, not checked.
- [ ] **Parts are read by reflection** (game-core, `Layout`). A native image needs each part's record registered, or the
      reader generated.
- [ ] **A `Save` is not a file, and is the whole world** (game-core). Bytes wait for `.vxa` to carry another schema's (below);
      the difference from a scene waits for game-scene. A list of records inside a part is one value to an `Upgrade`,
      and its element type is not checked when read.
- [ ] **tactroller has no gamepad** (tactroller-api: pointer, keys, touchpad only). Game-input's actions and prompts
      need a `Gamepad` there with vendor and product identity, a family, hot-plug and rumble (architecture.md,
      *Gamepads*). Plan it in tactroller.
- [ ] **Where the gamepad button art is.** The author has glyphs for every major controller; they are not in
      vexelray-icons or tactroller as of 2026-12-20. Bring them into vexelray-icons as one set per family, so the
      prompts copy them as other art is copied.
- [ ] **`.vxa` lacks what a game loads** (vexelray-codec-asset): sounds, materials, armatures, animation clips, clip shells
      with their level chain, and an item that carries another schema's bytes under a type name, for this repo's scenes,
      prefabs and scripts. `Look` has no material, light or composite role, and `ShaderStage` no host for the world.
      Each is a list or field at the end of a schema, with the minor bumped. Plan it in vexelray-codec (architecture.md,
      *Assets and scripts*).
- [ ] **No glTF import.** vexelray-codec-mesh reads OBJ, PLY, STL and OFF, geometry only, and its README lists glTF as not
      yet. Armatures and clips have no other way in.
- [ ] **A `.vxa` from outside is trusted** (vexelray-codec-asset, intrabuf). It can hold SPIR-V, and intrabuf assumes
      trusted peers. Before a game downloads one: signature and hash before decoding, caps on unpacked sizes, and no
      SPIR-V taken from an untrusted package.
- [ ] **Is vast's CPU code the same on every machine?** Not looked into. It decides whether determinism can cross
      machines (architecture.md, open question 17).
- [ ] **The field contract with vexelray-sim-physics**: its TODO's static SDF geometry (a Menger-carved tunnel system) is
      this repo's fractal CPU twin. One contract, one owner (open question 5).
- [ ] **An object cannot turn** (game-shadelets). Its record is a position and an even scale. A turn is now a
      game-math `Rotor`: four fields in the record and a line in `WorldComposition.toLocal`. Normals come from the distance, so they follow.
- [ ] **No placement part** (game-core). game-math has the motor; the part, and placing children by their `Parent` once a
      step, are not written. `Stance` (game-character) holds a position of its own until then.
- [ ] **No icosian turns** (game-math): the exact snaps for the editor and for a fractal's folds (architecture.md,
      *Transforms*).
- [ ] **No smooth union, repeat or displacement** (game-shadelets). Repeat is a `Domain` like fold. Displacement is a
      `Reshape` that must cut its step. Smooth union joins two sources, and a look has one: either a look holds a small
      tree, or union is between objects and belongs to the march (open question 4).
- [ ] **A twist trusts its `extent`** (game-shadelets). One given too small makes a march step through the surface, and
      nothing checks it. A source that said how far it reaches would let the table work it out.
- [ ] **`Light.of(Shading)` with a style.** vexelray-shader's lights have their numbers in their code, so each is a
      composition of its own.
- [ ] **What a mirror shows is not in the air** (game-shadelets, `litAt`). A composite says now that it is of the
      air, so `airOver` could be put on what a reflected ray met; nothing does. In a thin fog it does not show.
- [ ] **A mirror in a mirror shows the sky**, since a shader cannot call itself. A second bounce would be a loop.
- [ ] **A rough mirror's ray has a hard edge** (game-shadelets, `mirror.svl`). It widens with roughness, so what it meets is
      smoothed, but it meets a thing or does not. How near it passed what it missed could soften that.
- [ ] **The code of reflections costs where nothing is reflected**: the demo's march went from 3 to about 4.2 ms at 1920 x 1080
      with no mirror among what it marches. A world whose marched things are all matt could have its march built without.
      One loop for a surface's two rays, in place of two calls, was tried and took twice as long.
- [ ] **How open a point is, is a guess** (game-shadelets, `openness.svl`). Six cones by the nearest thing in each: beside a wall as high
      as it is far a surface finds 0.71 of the sky and not 0.85, under a small ball 0.75 and not 0.94. On a wide flat floor in the shade
      the cones' edges show as faint folds. What bounces about is a number (`SkyConesStyle.rest`), and the sun's own light does not
      bounce at all: a sunlit wall lights nothing.
- [ ] **Answers chosen by the world cost 2 to 6 percent** (game-shadelets, `WorldComposition.answer`): the demo's frames are 0.6 to 1.5 ms
      longer than when shadow, sky and mirror were called by name. It is gone where the sky's cones are not asked for. Neither the
      sky worked out once a mirror nor one cone fixed in the code of what is in mirrors made a difference that could be measured.
- [ ] **A shadow begins at the lamp's middle** (game-shadelets, `reaching`): it is whole where that is hidden and fades outward, so a
      soft one is half its edge too large. A distance trusted below 0 would let it be right.
- [ ] **A light with a place throws shadows, but there is none** (game-shadelets). `WorldShadelet.Cast` has a distance for a lamp or a
      torch; only the sun is written.
- [ ] **No sheen, no brushed metal, no light through a solid** (game-shadelets, `light.svl`). The rest of a principled model:
      cloth, a highlight drawn out along a grain, and glass or skin.
- [ ] **A sharp highlight on fine relief may sparkle** (game-shadelets). Nothing widens a highlight where a pixel covers many
      normals. Not seen in stills; not looked for in motion.
- [ ] **A sky has no sun in it, nor clouds** (game-shadelets, `SkyStyle`). The sun is a light's alone, so it is seen in a polished
      surface but not when looked at.
- [ ] **How fast the CPU twin is** (game-fractal, `Twin`). Measured once on 2026-12-22, on a JVM without Graal's compiler: 0.5 us
      a question for a sphere, 2.1 for a sponge of 4 levels, 4.3 to 5.5 for a power 8 bulb of 4 and 8 iterations; a ray
      at the bulb to 0.01 takes 0.2 ms, the worst of 40 0.5. Enough for a character and some picks, not for a crowd.
- [ ] **A walking body costs a quarter of a millisecond a step** (game-character). Measured once on 2026-12-22, on a JVM
      without Graal's compiler: on a sponge of 4 levels a median of 0.25 to 0.35 ms, 1 to 1.7 at the 99th in a hundred,
      the worst 4.5. Fine for a few. A crowd wants fewer questions, and a twin that answers several points in one call.
- [ ] **Up is y** (game-character). Walking around a bulb as around a planet needs an up that turns: a direction in
      the `Stance`, and `Walking` written against it and not y.
- [ ] **A body does not feel the ground move, nor other bodies** (game-character). It comes out of a solid that moved
      into it, but is not carried by one it stands on, and two bodies pass through each other.
- [ ] **A Mandelbulb is mostly too steep to walk** (game-character). At 20 times a unit, a body with a slope of 50 degrees
      spent 40 percent of a test's steps in the air, its first fall included. Not looked into: whether it is the shape,
      or the footing asked of it is too strict for ground this rough.
- [ ] **A body's side has gaps** (game-character, `Walker`): it is balls a radius apart, so a sharp edge gets up to a
      seventh of the radius in between two of them.
- [ ] **A Mandelbulb is dear near by** (game-fractal, game-render). In the demo's gem, 2 m off at 1920 x 1080 on an RTX 5070 Ti
      Laptop, 24 ms by its proved step and 10 by half its estimate (`March.trust`), measured once on 2026-12-22. The
      proof, 24 halvings a point, is still worked out for a picture that does not use it: a source could offer its
      estimate alone. Iterations by footprint (step 8) are the other half. `Twin.cast` has no cap on steps at all.
- [ ] **A shell is convex, and its faces flat** (game-shadelets, `Shell`). One with hollows needs several, or a back-face
      depth pass (`vexelray/docs/clip-shells.md`); `Shell.around` quietly fills hollows in. A ball shows its facets: a cut
      face takes its plane's normal, and a smooth one would be mixed between planes.
- [ ] **Outside a shell's edges and corners its distance is short** (game-shadelets, `shellAt`): the farthest plane's, never
      past the truth, but less. So a body stops a little early at a sharp edge, the more the sharper. An exact
      distance to a convex solid would cure it.
- [ ] **Relief is only in the light** (game-shadelets, `ReliefStyle`). The face stays flat: no parallax, a straight outline, and
      nothing for a body to feel. Etched into the shape it would need a bound on how steep a trap is.
- [ ] **Shells never move** (game-render, `ShellPass`): where each is comes from the tables, once, as the marched
      objects do.
- [ ] **A hidden shell is still marched** (game-render, `ShellCode`). It writes its own depth, so nothing is tested before it
      runs. Vulkan's conservative depth would let what is behind something nearer be skipped.
- [ ] **Pressing against a carved thing costs a body 1 to 2 ms a step** (game-character), and 0.4 to 0.7 in the open, in the demo;
      measured once on 2026-12-22 on a JVM without Graal's compiler. Far things are skipped by their shells already.
- [ ] **Far detail shimmers, and edges are jagged** (game-render). A pixel is one ray, and a sponge has all its levels at any
      distance. Levels by footprint are step 8's; nothing is planned for edges.
- [ ] **A pipeline's world never changes** (game-render, `WorldShared`). Its tables are uploaded once. Objects that move
      need the buffer written per frame in flight, or fed from the world's lane.
- [ ] **A march asks every object at every step** (game-render, `WorldCode`). Fine for the demo's two. Culling is open
      question 4.
- [ ] **A technique's GPU time is not told in a game** (vexelray-engine-embedded, `DrawTimes`): it reports only once a compute
      context on the device has calibrated its clock, and a game with no compute has none. The step 4 timings were made
      offscreen by hand.
- [ ] **A stage has no numbers of its own** (game-render, `WorldStage`): how thick a line is or how bright a goggle is in its code, so a
      change is another build. A few floats a frame, as a style's, would do.
- [ ] **A pipeline is chosen once** (game-pane, `WorldPane`). The demo's `-Dlook` is read as it starts; a quality menu or a goggle put
      on wants to change it while it runs (docs/pipeline.md, *Open*, 3).
- [ ] **A build compiles a shader that is not valid** (supirvast, vexelray). `Ir.min` of two whole numbers is written as the float
      one, and nothing says so but spirv-val, which the tests run and `CompileShadersMojo` does not. This driver drew it all the same.
- [ ] **Nothing has checked the passes' synchronisation but the picture** (game-render, vexelray). Vulkan's validation layer is not
      installed here.
- [ ] **An idle game still turns the window's loop** (game-demo). With nobody moving no frame is drawn, but `ottermate frames`
      shows the loop waking about 60 times a second, half a millisecond each. Not looked into: likely the world's own beat,
      a `Timer` message on the bus. A world at rest could also ask for none.
- [ ] **A Mandelbulb cannot morph between powers** (game-fractal). A power that is not whole tears it along a half plane, so
      only the whole part counts, and `iterations` and `levels` step too. A fractal that breathes (step 8) needs a
      parameter that moves it whole: a Julia constant, a turn in the iteration.
- [ ] **Two supirvast versions in the stack's poms**: vexelray is on 0.2.5 as this repo is, vexelray-gui and vexelray-framework
      still on 0.2.4. An application here gets 0.2.5 alone, since the parent pom pins every artifact, and runs; its
      `runtime.stack` warning lists what was built against what. Bring the other two up.
- [ ] **The style types live in vexelray-canvas** (`StyleLayout`, `StyleView`, `@Style`, `Look.Use`), which this repo's 3D
      host depends on for nothing else. There are two hosts to lift them from now (open question 1).
