# Architecture

Status: **Proposed 2026-11-15**, revised 2026-11-16 (what is declared and what is loaded) and 2026-11-23 (*The
runtime underneath*) and 2026-11-29 (step 1 built; the runtime's Q15 and BQ10 ruled). Step 1 is built in game-core;
the other modules are empty. This is the plan for what goes in them, in what
order, and what each needs from the rest of the stack. Nothing here is decided until it is built or ruled; the open
questions are at the end.

## The ask

The author's, 2026-11-15:

- A game engine on the VexelRay stack.
- **It runs as a view inside a vexelray-gui application, and a vexelray-gui interface runs as an overlay inside a
  game.** Neither host is the real one and the other a port.
- **The same patterns the GUI already lives by:** an uber shader extended with shadelets, the framework's compile-time
  wiring, kronometer for clocks running at different rates, and lanes that talk only through mailboxes.
- **The headline is fractals:** how they are worked into the visuals and the 3D art, not bolted on as a special
  effect.
- *Added 2026-11-16:* **a game is not shaped like a GUI application.** The framework wants every interactive part
  declared at compile time and listening by the first frame. A game wants the opposite for its content: scenes,
  progressive loading, things that appear and go while it runs.

## Where this sits

| Module | What it is | Depends on |
| --- | --- | --- |
| `vexelray-game-core` | The world as data: what is in it, a step as messages, the clocks. No device, no window | kronometer, atchung |
| `vexelray-game-scene` | What the world holds, loaded at run time: scenes, regions, residency, the loader's budgets. No device | game-core |
| `vexelray-game-shadelets` | The 3D host for shadelets: the world's uber shader, its roles and injection points | vastir, vexelray-surface, vexelray-shader |
| `vexelray-game-fractal` | Fractals as shadelets, their level of detail, and their CPU twin | game-shadelets, vexelray-fields-fractal |
| `vexelray-game-render` | The world drawn, as `RenderTechnique`s. Knows neither a pane nor a window | game-core, game-scene, game-shadelets, technique-sdf, technique-mesh |
| `vexelray-game-pane` | A game in a vexelray-gui application | game-render, vexelray-gui, framework-api |
| `vexelray-game-window` | A game in a window of its own, with a vexelray-gui overlay | game-render, technique-canvas, vexelray-gui, framework-api |

Dependencies point downward only. **`-core`, `-scene` and `-shadelets` never see a device**, so a world can be stepped, saved
and judged in a test with no GPU, and every shadelet runs on the CPU. **`-render` never sees a host**: the two hosts are
thin, and anything both need is in `-render` or below.

Modules that will come, and are not made until there is code for them:

| Later | What for |
| --- | --- |
| `vexelray-game-physics` | The bridge to vexelray-sim-physics: bodies and fluids meeting the world's fields, fractals included (*Fractals*, the CPU twin) |
| `vexelray-game-audio` | A mixer on vexelray-audio, its voices on the world's clock |
| `vexelray-game-assets` | Fractals, meshes and materials as files: a record of parameters, not a bake |
| `vexelray-game-demo` | The first game, in both hosts, behind a `demos` profile until it builds |

## What is declared, and what is loaded

The framework's static rules are right for what they govern, and what they govern is the game's **machinery**, not
its **content**. The line between the two is the design.

| Declared at compile time (the framework's) | Loaded at run time (the world's) |
| --- | --- |
| The lanes: the world's, the loader's jobs, sources, the GUI | Scenes, and the regions a scene is cut into |
| The topics between them: input, a step finished, a region loaded, a scene changed | Entities, as many as the scene holds, made and destroyed as it runs |
| The services: the lent `DeviceQueue`, the feeds, settings | Meshes, textures, sounds, a fractal's parameters |
| The overlay's screens: menus, HUD, inventory, settings, debug panels | Behaviours, and the events entities send each other |
| The shadelet composition the game ships | Compositions a scene or a mod adds (open question 9) |

So **an entity is never a framework component.** It has no mailbox of the framework's, no lane and no topic. It is
data inside the world, which is one component on one lane, and the world runs its own dispatch for what entities say
to each other, in order, within its step. The framework sees one part that hears "a region is loaded" and publishes
"a step is finished"; how many things live inside it is the world's business and changes every frame.

The framework's guarantees still hold for that one part, and they are the ones a game wants: the world's step never
blocks (loading is a job), nothing outside the world holds its state (a snapshot crosses, never the world), and a
wedged world is reported by name while the overlay keeps painting.

### Progressive loading (game-scene)

`game-scene` decides **what should be resident, at what detail, and when**; it loads nothing itself.

- **A scene is cut into regions** (cells of a grid, portals between rooms, or both), each with a bound and the assets
  it needs at each level of detail.
- **Each region moves through residency states**: absent, wanted, loading, resident on the CPU, resident on the GPU,
  evicting. The world asks for what it needs by position, velocity and look direction, ahead of the camera, and the
  scene ranks the requests against budgets: memory on each side, bytes uploaded per frame, jobs in flight.
- **Loading is a `@Job`** (T5.8): disk and decode on the job lane, the reply a message the world hears at its next
  tick. Upload is a `@Source` holding a lent `DeviceQueue` writing a device feed, so the GUI thread copies nothing.
  A region is drawn only once its slot has landed (device-feed.md's rule), so nothing pops in half-made: a region
  not landed is drawn at the detail it had, or not yet.
- **A scene change is a swap, not a stop.** The next scene loads while the current one runs, behind a loading screen
  that is an ordinary overlay view, and the world switches in one step once enough of it is resident.
- **Fractals make this cheap.** A fractal is parameters, a few dozen floats, so a fractal region is resident the step
  it is wanted, drawn first at few iterations and refined as the footprint asks. What streams is what is not
  procedural: meshes, textures, sounds, a shell's baked far texture. A world built mostly of fractals loads mostly
  for free, and that is an argument for building it that way.

**What the framework does not give yet** (docs/TODO.md): loaded data is arrays, and an array may not cross a lane
(T2.4 allows primitives, records and immutable collections, not `float[]`). A mesh sent from a loading job to the world
needs a deeply immutable bulk type, or a handle the framework treats as shareable as it treats a feed. That is a
framework change, argued there.

## Two hosts, one world

**A world is drawn as a list of techniques**, with the buffers they bind and the numbers they read each frame. That
is the only thing a host is given, and both hosts already know how to run one.

### In a pane (game-pane)

vexelray-gui 0.2 has this today: a `TechniqueView` in a `TechniquePane` (`vexelray-gui-core`, `-widget`). The host
owns the target and its resize, records the techniques into the frame's pre-pass through `SampledTechniqueHost`, binds
device feeds by name, and gives the technique `params()` set by the view's `@Draw`. A technique is never called by
application code (the processor's T7.6). So the pane host is: a `@View` whose `@Draw` chooses the world's snapshot
and sets the camera, a `TechniquePane` holding the world's techniques, and input through `Seams`.

One limit shows at once: **`params()` is 32 floats.** A camera is 16 of them before the time, the blend and the
exposure. Either the camera crosses as a bound buffer in a feed, or `TechniqueView.PARAMS` grows (open question 3).

### In a window of its own (game-window)

Two ways, and the plan is to take the first and measure before taking the second:

1. **A full-bleed pane.** The window is a framework application whose root is one `TechniquePane` the size of the
   window, and the overlay is ordinary nodes laid over it. Everything in it exists: the HUD, menus and debug panels
   are widgets, input reaches the overlay first and what it does not take goes to the game, and automation
   (`ottermate`) drives a game as it drives any application. The cost is one extra pass: the world is drawn into a
   target and the canvas samples it.
2. **The engine owns the frame.** `vexelray-engine` runs the window and swapchain, the world's techniques draw
   straight into it, and the GUI is the last technique (`CanvasTechnique`, depth `NONE`, as the HUD case in
   vexelray's `techniques.md`). This buys exclusive fullscreen, present-mode control, render scale and upscaling, and
   no sampling pass. It needs what does not exist: **a `Gui` tree whose layout, input and frame are driven by a host
   other than `GuiApp`.** Today only the canvas is a technique, not the widget tree. That is a plan for vexelray-gui
   to own, not this repo.

`game-window` starts as (1), so the overlay works on day one and both hosts share every line below them. (2) is
worth building only when the sampling pass measures as a cost, or when exclusive fullscreen is wanted.

**A third case comes free:** a GUI drawn *into* the world, on a surface in it (a terminal on a wall, a map on a
table). That is `technique-panel`'s canvas-on-a-plane, depth-tested, and wants nothing new but input routed through
the plane (a ray from the camera, hit against the panel's quad).

## One uber shader for the world

The canvas has one uber shader (`CanvasShader`) extended by shadelets: pure functions in SupirVast IR, each placed at
a named injection point, chained `source → modifier* → painter+ → composite → clip`, composed once per application
and compiled to SPIR-V at build time under a name that is the manifest's hash (`supirvast/docs/shadelets.md`). The
world gets the same shape in three dimensions:

| Role | Canvas | World |
| --- | --- | --- |
| source | `vec2(distance, reach)` to an edge | distance to a surface, and its **step factor**: how far a march may trust it |
| modifier | reshapes a distance | domain operations: fold, repeat, twist, smooth union, displacement |
| painter | premultiplied colour | **material**: albedo, roughness, metal, emission, from the point and the trap values its source left |
| — | — | **light**: `vexelray-shader`'s `Shading`, or `vastir-pbr`'s `PbrShader`, per the composition |
| composite | layers | fog, volume, glow along the ray, tone |

As on the canvas:

- **Per-object numbers are a style table**, one float buffer, written by records the `@Style` processor
  (`vexelray-shadelet-codegen`) generates writers for. Changing a fractal's parameters, animating it, or placing a
  thousand of them is a table write, never a recompile.
- **Every role is pure, so every role runs on the CPU** through vast. The canvas uses that for agreement tests. The
  world uses it for gameplay as well (*Fractals*, the CPU twin).
- **No function values, so a generated dispatcher**, `distanceAt(id, p)`, over the shadelets the game composed. The
  world's distance is that dispatcher over the objects a ray may meet, culled by their bounds first (`Bounds`, `Cones`
  in `vexelray-surface`).
- **A composition is the game's, and a scene may add to it.** A game names the shadelets it ships with, as an
  application names `DemoShader`, and those are compiled at build time. Content is mostly parameters, so most scenes
  need nothing more. A scene or a mod that brings a shadelet the game did not ship has it lowered by a loading job
  (`Shaders.loadOrLower`) and its pipeline made before the scene is swapped in, never in a frame (open question 9).

**Meshes share the material and light roles.** A rasterised mesh's fragment shader is the same composition from
*material* on, given the point and normal the rasteriser found. So a mesh can wear a fractal material, and a fractal
and a mesh next to each other are lit by the same code. Depth agrees across techniques through `ClipDepth`, as the
built-in SDF and mesh techniques already agree.

**Where the 3D host lives** is open question 1: here first, and the shared machinery (manifest, style tables,
dispatcher generation) lifted into `vexelray-canvas` or `vastir` once there are two hosts to lift it from.

## Fractals

The headline. A fractal is a shadelet like any other, so everything above applies, and what follows is what makes
them art and not a screensaver.

- **Distance estimators as sources.** Mandelbulb, Mandelbox, Menger, Sierpinski and kaleidoscopic IFS, Kleinian and
  other inversion fractals, Julia sets in quaternions. Each declares its step factor, since many overestimate. That is
  the question `vexelray/docs/clip-shells.md` left open, and it is answered here per shadelet.
- **Bounded by clip shells.** A fractal is marched only inside a mesh that holds it, rasterised first, so it is culled,
  depth-sorted and sized like a mesh. `clip-shells.md` prototyped this with a Menger sponge
  (`MengerShellTechnique`, test code in `vexelray-technique-mesh`); here it is promoted to the way every fractal is
  placed. A shell is also the level of detail's far step: past some distance the shell *is* the fractal, with a baked
  texture.
- **Detail from the pixel's footprint.** Iterations follow the cone a pixel covers, so a fractal never shimmers and
  never spends iterations below a pixel. `vexelray-fields-fractal`'s `Lod`, `Footprint` and prefiltered `Coverage`
  are the start.
- **Fractals as materials.** Orbit traps (the point's closest approach to a plane, a point, a shape, over the
  iteration) are what a source leaves for the material role, so colour comes from the fractal's own structure. A
  mesh can wear one too.
- **Fractal detail on other surfaces.** A modifier that carves or lays fractal detail onto a surface: rock that is a
  box with a Menger erosion, bark that is a cylinder with an IFS displacement, a terrain whose small scale is
  fractal. Bounded by the cone, so it costs nothing where it is below a pixel.
- **The CPU twin.** The same IR a fractal is drawn with runs on the CPU, so the game asks the *same* function where a
  surface is: collision, picking, line of sight, navigation, footstep sounds. Never a separate collision mesh that
  drifts from what is drawn, and the agreement is a test. This is also what vexelray-sim-physics wants (its TODO's
  *static SDF geometry both simulations meet*, a Menger-carved tunnel system), so the world's fields and the
  simulations' boundaries are one contract (open question 5).
- **Fractals that move.** Parameters are kronometer cells on a clock of their own, so a fractal breathes, morphs and
  unfolds in time with the world, slows with it, and reaches the GPU as a table write.
- **Scale.** A fractal invites zooming in without end. Floating point runs out long before the fractal does: a
  floating origin per region, doubles on the CPU, and what a deep zoom needs on the GPU are open question 6.

## The world and its lanes

The framework's rules (`vexelray-framework/docs/threading.md`, T1 to T7) are the engine's rules. Nothing here
invents a thread.

- **The world is a `@Component` on a lane of its own** (`lane = "world"`), stepped by a fixed rate. It hears input,
  loaded regions and other parts' messages as messages, and publishes each finished step as a deeply immutable
  snapshot on a state topic. It holds no device and draws nothing. Everything in it, entities and their events
  included, is its own data (*What is declared, and what is loaded*).
- **One lane is one core.** A world of many entities wants its systems run in parallel, and the lanes are a closed
  list (T1.1). The heavy, uniform work (particles, crowds, animation) goes to the GPU through vast, as the
  simulations' does; what is left on the CPU is open question 8.
- **The view chooses.** The pane's (or window's) `@View` runs on the GUI thread inside the frame: its `@Draw` takes the
  snapshot due, blends it with the one before by the clock's phase, and sets the camera and per-frame numbers for the
  techniques. It decides nothing about the world.
- **What lives on the GPU stays there.** Particles, instance transforms, a fluid: a `@Source` holding a lent
  `DeviceQueue` writes them into a device feed, and the techniques bind the slot the view chose. That is
  vexelray-gui's `device-feed.md`, built for the simulations, and the engine takes it as it is.
- **Slow work is a `@Job`**: loading, baking a shell's far texture, building a world chunk.

**Clocks are kronometer's**, each a rate domain on one timeline:

| Clock | Rate | What keeps it |
| --- | --- | --- |
| the world | fixed, `kron.fixed(hz(60)).maxCatchUp(n)` | the world's lane; reaches it as a message |
| the display | whatever the display runs at | the frame; `FrameStage.CLOCK` |
| animation | the display's, sampled between world steps | `kronometer-anim`, `Sampled`, `handoff` |
| fractal motion | its own tempo, a child of the world's | cells the composition reads as table writes |
| slow motion | the world's, dilated | `Dilated`, or a child tempo per region (`tempo().child(Ratio.of(1, 4))`) |
| the overlay | the GUI's | `vexelray-gui-krono`, as any application's |

Components never touch kronometer's cells (T3.2): a step reaches a component as a message, and what it changes
returns through `KronBridge`. Timers inside the world (a door that closes in three seconds, a fractal that unfolds
over a minute) are made and dropped at run time with the entities that own them, so they cannot be the framework's.
They are a kronometer driven by the world's step, `Kron.driven()`, private to the world lane (open question 10).

**Input** in the pane is the GUI's (`Seams`); in a window of its own it is still the GUI's under plan (1). Controllers
come through tactroller.

## The runtime underneath (vexelray-runtime)

`vexelray-runtime` (`docs/plans/clean-slate.md` there) is the framework's runtime model written for any jar or native
binary: daemons as its unit, lifecycle hooks, named job lanes, a headless host. `vexelray-framework` is to become its
GUI profile, in a migration that has its own plan, not yet written (clean-slate §4.2). As of 2026-11-23 R3 and R4 are
built, and bindings B0 and B1.

**What it means for the hosts: nothing yet.** `@Draw`, `TechniquePane` and the frame stay `vexelray-framework`'s until
that migration, so game-pane and game-window are written against the framework as planned above, and move with every
other consumer when it moves (this repo is on its list of consumers).

**What it means for the world: a lot, and the two plans agree on the principle.** The runtime refuses keyed or dynamic
daemons (its non-goals): the parts are fixed at compile time and what varies is messages or more runtimes. That is
*What is declared, and what is loaded* reached from the other side.

| This plan | The runtime | Status there |
| --- | --- | --- |
| Steps 1 and 7, judged headless | The headless host, and `-testing` (`Compilation`, `Golden`): a world can run as a real runtime in a test, and as a native binary with no reachability config | Built (R3, R4) |
| Loading is a `@Job` | `@Job(lane = ...)`: disk, decode and baking each on a named job lane | Built (R4) |
| A wedged world is reported by name | The watchdog's per-daemon `stall` and `busy` timeouts | Built (R4) |
| The world opens and saves around its life | `@Started`, `@Stopping`, `@Stopped`, and an orderly close on a signal | Built (R4) |
| A snapshot on a state topic, read by the view | `Owned<Snapshot>` and `Live<Snapshot>`; HUD values as `@Derive` over the snapshot and settings | B0 runs from hand-written wirings; generation is B2 |
| The view blends snapshots by the clock's phase | `Timed<T>`: a bound value handed to a kronometer `Cell` | B3, after the GUI profile |
| A dedicated server | A headless runtime of the world | Built, as a host |
| One world in both hosts, single-player or served | Runtimes spawning runtimes, linked over elektro-Q (clean-slate §2.6) | R5, not built |

Where they rub:

- **A world as a `@Daemon` speaks intrabuf.** Every daemon payload is an `@IntrabufMessage` record, and a request
  carries a deadline and an idempotency key (clean-slate §2.5); the clusters plan proposes holding that at every
  runtime boundary, even an in-process one. Input and *a region is loaded* are small; a snapshot of thousands of
  entities is not. A world as a `@Component` on a `world` lane escapes the rule but runs in the logic tick, and
  components stay a kind of their own beside the daemon (the runtime's Q15, ruled 2026-11-28). Open question 11.
- **A daemon's frame is not a fixed step.** `Pacing` is a gap after each batch (30 Hz headless by default) measured
  from the last batch's start, and a daemon with an empty mailbox parks. A 60 Hz fixed-step world still has its tick
  arrive as a message from a kronometer rate, as *The world and its lanes* says. A shared frame clock (the runtime's
  Q20, item 1) is not built, and kronometer stays the GUI profile's until a headless runtime asks for it (its BQ10,
  ruled 2026-11-29). Open question 12.
- **Bulk data becomes intrabuf's question.** Under the runtime a payload's rule is intrabuf, not T2.4. Intrabuf has
  `byte[]`, whose arrays alias in a reader, and its bundles (`intrabuf/docs/bundle-format.md`) are designed for
  exactly a world keyframe, but their binary body and shared blobs are proposals (docs/TODO.md).
- **One world lane is still one core.** The runtime's answer to many of something is more runtimes, which fits
  shards, not regions inside one step; a fixed set of region daemons is allowed (its Q17) but their count is still
  the compile's (open question 8).

So **game-core is written against kronometer and atchung only**, naming neither framework nor runtime types: its world
is a plain object a test steps, and whichever part holds it (a framework `@Component`, a runtime `@Daemon`) is a thin
adapter decided once questions 11 and 12 are.

## The order of work

Each step ends in a test or a picture. The first two need no device.

1. **game-core: a world that steps headless.** Entities as data made and destroyed while it runs, their events
   dispatched inside the step, the world lane on a fixed kronometer rate, snapshots published. A test steps it and
   reads them. No framework or runtime types in it (*The runtime underneath*).
   **Built 2026-11-29**: `World` (entities as slots with generations, behaviours as data, a step of entity steps
   then events in send order with a per-step limit, snapshots committed to an atchung `State`) and `WorldSteps` (a
   fixed kronometer rate through a `Handoff`, run on the world's thread), held by `WorldTest` and `WorldStepsTest`.
   What it found is in docs/TODO.md.
2. **game-shadelets: the 3D roles on the CPU.** Source, modifier, material, light, composite as vastir functions; one
   composition; the generated dispatcher; agreement of a sphere and a box on the CPU.
3. **game-fractal: one fractal, both ways.** A Menger sponge and a Mandelbulb as sources, with step factors and an
   orbit trap; the CPU twin answering where the surface is, judged against known geometry.
4. **game-render and game-pane: the first picture.** The composition lowered to SPIR-V at build time, marched by a
   technique in a `TechniquePane` in a small framework application; the camera through `@Draw`.
5. **Meshes and fractals in one depth.** A mesh technique sharing material and light; a fractal in a clip shell beside
   a mesh, `ClipDepth` agreeing.
6. **game-window (plan 1): a game with an overlay.** A full-bleed pane, a HUD and a menu over it, driven by
   `ottermate`.
7. **game-scene: a world bigger than memory.** Regions, residency and budgets, judged headless first: a camera flown
   through a scene in a test, asserting what was resident when, and that the budgets held. Then on the device, with
   loading jobs, the upload source and a scene swap behind a loading screen.
8. **Level of detail and motion.** Footprint-driven iterations, a shell's far texture baked by a job, a fractal whose
   parameters move on its own clock.
9. **The physics bridge**, once vexelray-sim-physics' boundary contract exists.

## Open questions

1. **Where the 3D shadelet host lives.** Here first, then the shared machinery lifted into `vexelray-canvas` or
   `vastir` once there are two hosts. Or generalise canvas `Composition` now, before there is a second host to
   generalise from.
2. **An engine-owned frame (window plan 2).** It needs a `Gui` tree driven by a host other than `GuiApp`; that is
   vexelray-gui's to plan, and only worth it if the sampling pass costs.
3. **Per-frame numbers.** `TechniqueView.PARAMS` is 32 floats. Grow it, or put the camera and lights in a bound buffer.
4. **A technique of many objects.** One march over a dispatcher of every object, culled by bounds, or one technique
   per kind of object; and where the bounding structure is built (a job, the world lane, the GPU).
5. **Who owns the field contract.** The world's fields and vexelray-sim-physics' static boundaries are the same idea.
   One contract, in vexelray-surface or a shared module, rather than one per repo.
6. **Precision at depth.** A floating origin per region is cheap; a fractal zoomed past single precision needs more
   (perturbation, doubles on the CPU feeding the GPU), and it is not settled how much the engine promises.
7. **Shell far textures.** Baked at load by a job, baked offline into an asset, or rendered on demand into an atlas.
8. **Parallelism inside the world.** The GPU takes the uniform work. For what stays on the CPU: one world lane and
   accept it, several world lanes each owning a part of the world (regions) and meeting at the round's end as declared
   lanes already do, or a worker pool for data-parallel systems, which T1.1 calls a design change to argue in
   vexelray-framework's architecture.md. Regions as lanes fits the framework best, but the count of regions is the
   world's and changes as it runs, and the count of lanes is fixed at compile time.
9. **Shadelets a scene brings.** Whether a game may load a shadelet it did not ship (mods, downloaded content), or the
   shipped composition is final and content is only parameters. The first costs a lowering and a pipeline per new
   shadelet at load, and a composition that changes as the game runs.
10. **Clocks inside the world.** Whether a private, step-driven `Kron` on the world lane is within T3.2's reading, or
    the world keeps its own timer wheel and kronometer is only the framework's.
11. **What part holds the world.** A framework `@Component` on a `world` lane (as planned), or a runtime `@Daemon`,
    whose payloads are intrabuf records with deadlines and idempotency keys. The runtime ruled that components stay a
    kind of their own (its Q15), so both are open to the world; it turns on what a snapshot costs as intrabuf.
12. **Where the world's fixed rate comes from in a headless runtime.** A daemon's `Pacing` frame is a gap after a
    batch, not a rate. A kronometer rate sending the step as a message needs a `Kron` somewhere. The runtime ruled
    that kronometer stays the GUI profile's until a headless runtime asks (its BQ10), so a headless world either asks
    for a `Kron` root, shares a frame clock (its Q20, item 1, not built), or keeps a `Kron` private to the world
    (question 10). `WorldSteps` takes any fixed `Rate`, so game-core does not have to choose.
