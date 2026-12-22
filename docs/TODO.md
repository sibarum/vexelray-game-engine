# TODO

Known gaps. An entry is deleted when it is done, not ticked. The order of work is in
[architecture.md](architecture.md); this is what is noticed along the way.

- [ ] **`TechniqueView.PARAMS` is 32 floats** (vexelray-gui-core). A camera is 16. Decide whether it grows or the camera
      crosses as a bound buffer (architecture.md, open question 3) before game-pane's first picture.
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
      game-math `Rotor`: four fields in the record and a line in `WorldComposition.toLocal`, with `CODE_REVISION` moved. Normals come from the distance, so they follow.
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
      composition of its own. `CoreWorld.SUN` reads its numbers from the table but is Lambert only; a light that uses
      roughness and metal (vastir-pbr) is wanted before the first picture.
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
- [ ] **A Mandelbulb's proved step costs a march** (game-fractal). In a trial a ray took about 4 times the steps of the usual
      half-estimate march, and one that grazes took thousands. Right for collision. For the picture, measure at step 4
      whether the renderer wants a looser step, and make it the marcher's choice, since the source's promise is not to
      be loosened. A cap on steps is the marcher's too; `Twin.cast` has none.
- [ ] **A Mandelbulb cannot morph between powers** (game-fractal). A power that is not whole tears it along a half plane, so
      only the whole part counts, and `iterations` and `levels` step too. A fractal that breathes (step 8) needs a
      parameter that moves it whole: a Julia constant, a turn in the iteration.
- [ ] **The rest of the stack is on supirvast 0.2.4** in its installed jars and in vexelray-gui's and
      vexelray-framework's poms, while this repo needs 0.2.5 for vast. The tests here pass across the two; bring the
      others up before step 4 puts them all in one application.
- [ ] **The style types live in vexelray-canvas** (`StyleLayout`, `StyleView`, `@Style`, `Look.Use`), which this repo's 3D
      host depends on for nothing else. There are two hosts to lift them from now (open question 1).
