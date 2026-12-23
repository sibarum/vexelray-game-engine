# Architecture

Status: **Proposed 2026-11-15**, revised 2026-11-16 (what is declared and what is loaded) and 2026-11-23 (*The
runtime underneath*) and 2026-11-29 (step 1 built; the runtime's Q15 and BQ10 ruled) and 2026-12-20 (*The engine's
basics*) and 2026-12-21 (*What the basics left out*, `.vxa` as the package; step 2 built) and
2026-12-22 (entities as parts and columns, and step 3, built). Steps 1 to 3 are built, in game-core, game-shadelets and
game-fractal; the other modules are empty. This is the plan for what goes in them, in what order, and what each needs from the rest of the
stack. Nothing here is decided until it is built or ruled; the open questions are at the end.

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
- *Added 2026-12-20:* **the basics an engine is expected to have** (*The engine's basics*): gamepads with button
  prompts that follow the controller in hand, physically modelled 3D audio, entities as easy as a GameObject and as
  fast as an ECS, instance batching in the uber shader, a world editor, opinionated transforms on rotors, animation and
  armatures, a graphics pipeline the game can replace, and asset bundles with a scripting language that loads over a
  network.

## Where this sits

| Module | What it is | Depends on |
| --- | --- | --- |
| `vexelray-game-math` | Turns as rotors, placements as motors, and the ways between them | the JDK |
| `vexelray-game-core` | The world as data: what is in it, a step as messages, the clocks. No device, no window | kronometer, atchung |
| `vexelray-game-scene` | What the world holds, loaded at run time: scenes, regions, residency, the loader's budgets. No device | game-core |
| `vexelray-game-shadelets` | The 3D host for shadelets: the world's uber shader, its roles and injection points | vastir, vexelray-shader, vexelray-canvas (its style records) |
| `vexelray-game-fractal` | Fractals as shadelets, their level of detail, and their CPU twin | game-shadelets, vexelray-fields-fractal, vast |
| `vexelray-game-character` | Bodies that walk the world's surfaces, fractals included. No device | game-core, game-fractal |
| `vexelray-game-render` | The world drawn, as `RenderTechnique`s. Knows neither a pane nor a window | game-core, game-scene, game-shadelets, technique-sdf, technique-mesh |
| `vexelray-game-pane` | A game in a vexelray-gui application | game-render, vexelray-gui, framework-api |
| `vexelray-game-window` | A game in a window of its own, with a vexelray-gui overlay | game-render, technique-canvas, vexelray-gui, framework-api |
| `vexelray-game-demo` | The first game (*The first game*). In a pane; in both hosts once there are two | game-character, game-pane, framework |

Dependencies point downward only. **`-core`, `-scene` and `-shadelets` never see a device**, so a world can be stepped, saved
and judged in a test with no GPU, and every shadelet runs on the CPU. **`-render` never sees a host**: the two hosts are
thin, and anything both need is in `-render` or below.

Modules that will come, and are not made until there is code for them:

| Later | What for |
| --- | --- |
| `vexelray-game-physics` | The bridge to vexelray-sim-physics: bodies and fluids meeting the world's fields, fractals included (*Fractals*, the CPU twin) |
| `vexelray-game-audio` | Spatial audio: emitters, listeners, propagation through the world's fields and portals, reverb zones, the mixer and its DSP. The DSP is device-free; output is vexelray-audio (*Audio*) |
| `vexelray-game-anim` | Armatures, clips, blending and skinning; poses on the CPU, skinning on the GPU (*Animation*) |
| `vexelray-game-input` | Actions bound to devices, and the active device's family as a state the overlay's prompts read (*Gamepads*) |
| `vexelray-game-assets` | What a game loads, as `.vxa` files (vexelray-codec-asset) and a manifest: the engine's own schemas for scenes, prefabs and scripts, and saves (*Assets and scripts*, *Identity and saves*) |
| `vexelray-game-script` | The scripting language: behaviours as data, loaded at run time, and the same over a network (*Assets and scripts*) |
| `vexelray-game-editor` | The world editor, a vexelray-gui application on game-pane (*The editor*) |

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

### A GUI in the world

A third case, beside the pane and the overlay: a vexelray-gui tree *in* the scene, on a surface of it (a terminal on a
wall, a map on a table). There are two ways, and a game may want both:

- **On a plane, as shapes.** `technique-panel` draws a canvas on a plane in the scene, tested against its depth, sharp at
  any distance because there is no texture. It is not lit by the world. The default for a screen meant to be read.
- **Through a texture.** The tree is drawn into a target that a material samples, so it can lie on a curved or moving
  surface and take the world's light. It has a resolution, wants mip levels, and costs a pass whenever it changes.

A canvas on a plane exists. A widget tree there does not, though its parts are public in vexelray-gui: a tree lays itself
out for a size it is given (`Seams.frame`), is painted onto any canvas (`TreeRenderer.emit`), and hears input on a topic of
its own (`Gui.input`). What is missing is what `GuiApp` does around them for a window: when a frame is owed, focus and
the keyboard, popups. That is the same work as window plan 2, and vexelray-gui's to own. Input is a ray from the camera,
hit against the surface and published in the tree's own pixels.

So that neither way is closed off, step 4 keeps to this, and does but for the last:

- **One camera value** (`Camera`) that every technique is given, a panel's included: its placement, its lens and its `ClipDepth`.
  `Panel` takes a camera's yaw and pitch and no roll, so it needs a form that takes a placement.
- **The camera's ray through a pixel is asked on the CPU** (`Camera.ray`), by the same numbers the march uses. Picking needs it too.
- **The scene has a depth other techniques test**, and passes have an order: a screen in the world comes after the march,
  and whether before or after fog and tone is said by the pipeline and not by accident.
- **A material can read a picture.** The roles have no such input today; the binding is by name, as feeds are. The march
  keeps its tables in descriptor set 0, so a technique's bindings have set 1 to be in.

## One uber shader for the world

The canvas has one uber shader (`CanvasShader`) extended by shadelets: pure functions in SupirVast IR, each placed at
a named injection point, chained `source → modifier* → painter+ → composite → clip`, composed once per application
and compiled to SPIR-V at build time under a name that is the manifest's hash (`supirvast/docs/shadelets.md`). The
world gets the same shape in three dimensions:

| Role | Canvas | World |
| --- | --- | --- |
| source | `vec2(distance, reach)` to an edge | distance to a surface, and its **step factor**: how far a march may trust it |
| modifier | reshapes a distance | domain operations: fold, repeat, twist, smooth union, displacement |
| painter | premultiplied colour | **material**: albedo, roughness, metal, refraction, emission, coat, film, relief, from the point and the trap values its source left |
| — | — | **sky**: what is all around, seen by a ray that meets nothing and by every mirror, blurred as the mirror is rough |
| — | — | **light**: what falls on a surface; the surface itself, one principled model, is `light.svl` |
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
  the question `vexelray/docs/clip-shells.md` left open, and it is answered here per shadelet, and per point: no
  constant is honest for a Mandelbulb, whose estimate was measured to overshoot by 500 times, rarely.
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

## The engine's basics

The author's list, 2026-12-20, each placed in the layering above. Every one keeps the two rules that are the design:
**what needs no device is tested without one**, and **the framework declares the machinery, the world holds the
content**.

### Entities: as easy as a GameObject, as fast as an ECS

Step 1 built the easy half: an entity is a slot with one behaviour and one state, and a step calls each in turn. That is
a GameObject, and it will not be fast at thousands: each state is an object somewhere on the heap, and each behaviour a
virtual call per entity per step (docs/TODO.md, *A step allocates per entity*).

The plan is **one model written two ways, the author's and the machine's**:

- **The author writes an object.** A handle (`EntityId` as now) with named parts on it, `transform`, `body`, `sound`,
  `script`, added and removed while it runs, and behaviours that read and write those parts. In a script or the editor
  that is all there is.
- **The world stores columns.** Entities with the same set of parts share a table (an archetype), one column per part,
  and a part that is a record of numbers is stored as packed numbers, not objects. Adding a part moves the entity to
  another table; the handle does not change (a slot and a generation, as now).
- **A system is a behaviour over a query**: "every entity with a transform and a body", run over the columns in a
  loop with no call per entity. The engine's own work (transforms, animation, audio emitters, culling) is written this
  way. A game's behaviour may be written per entity, as in step 1, and runs as a system the world generates over the
  entities that have it. So the easy form costs a call per entity only where a game chose it.
- **Columns are what crosses.** A snapshot of a column is one immutable array, not a list of thousands of records,
  which is what the bulk-data entry in docs/TODO.md asks for anyway, and what the GPU wants: transforms go to a device
  feed as the column they already are (*Instance batching*).
- **Parts are content, not machinery.** A part type is a record a game or a script declares, registered with the
  world at load, never a framework `@Component`. The engine's own parts are declared in game-core; a script's are
  loaded with it.

**Built 2026-12-22** in game-core, replacing step 1's `Object` state. What the building decided:

- **A part is a Java record**, named by its class and declared to the world's `Rules` with the name and version a save
  keeps. Declaring it checks that it is deeply immutable: numbers, booleans, strings, enums, entity ids, records of
  those, and lists of them. Sets and maps are refused too, since no two runs agree on their order.
- **A behaviour belongs to a part, not to an entity.** An entity gets it by being given the part. So a save holds parts
  and never names code, and new rules for a running world are a save restored under them.
- **Behaviours and systems run in the order the `Rules` declare them.** A behaviour visits its entities in id order. A
  system is handed each table's columns, and what it ends or spawns takes effect after it.
- **A snapshot is the world's own arrays**, copied only when the world next writes one, so a column nothing changes is
  shared from step to step.

The engine's own parts so far are `Parent` and `Lasting`. A placement part, resolved down the parents, can now follow. Systems
running in parallel is still open question 8: columns make it possible, the lanes decide whether it is allowed.

### Transforms (game-math)

Opinionated, as asked: **no quaternions in the API, no Euler angles anywhere, no matrices as the stored form.**

- **A rotation is a rotor**: the even part of the geometric algebra of space, a scalar and a bivector, applied as
  `R v R̃`. It is the same four numbers a quaternion is, and that is said plainly so nobody expects it to be faster.
  What it buys is the language: the bivector *is* the plane of the turn, the logarithm and the slerp read off it, and
  the same algebra extends without a new type.
- **A placement is a motor**: a rotor and a translation in projective geometric algebra (PGA), one object for a rigid
  move, composed by the product and blended by its logarithm. That is what a bone, a camera and an entity's transform
  are, and what dual quaternions would have been.
- **Exact turns are icosians.** `cott-lean`'s `OrientationAlgebras` proves the icosian ring: Hamilton's algebra over
  `ℤ[φ]`, every coordinate an integer pair `p + q·φ`, a turn that keeps its scale `N(Q)` instead of normalising it
  (`turn_mul`, `turn_star_turn`, `IcosianRing.lean`). Those turns compose exactly, forever, with no drift. They are the
  engine's **snaps**: the editor rotates by icosahedral, octahedral and tetrahedral steps that never accumulate error,
  and a fractal's symmetry group (a kaleidoscopic IFS folds by exactly those groups) is written as icosians, so a
  fold's planes are exact. Continuous turns are not icosians; a snap converts to a float rotor without loss of meaning,
  a float rotor never converts back.
- **On the GPU a motor is eight floats**, or a rotor and a vector, and a shadelet's domain operations take them as
  they are. Matrices appear only at the edge where a technique asks for one (`ClipDepth`, a projection).
- **Precision**: a placement is relative to its region's origin (open question 6), so floats are enough inside one.

game-math sits **below game-core** and depends on nothing but the JDK, so its laws are property tests, and the exact
ones can be checked against the Lean statements they come from.

**Built 2026-12-22, the icosians excepted**: `Rotor` and `Motor`, and their logarithms `Bivec` and `Screw`, held to a
geometric product written in the test from its rule alone. What was settled in building it:

- **A motor is kept as a rotor and a vector**, not as the eight numbers of their product. They say the same, and a prefab
  can override `at.move.x`.
- **A turn is said by two directions**, from one towards the other (`Rotor.turn(Vec.Z, Vec.X, a)` looks right), so no
  code depends on the axes' hand. The engine's are x right, y up, z forward, as vexelray's cameras have them.

### Gamepads (tactroller, game-input)

**tactroller has no gamepad today**: its API is pointer, keys and touchpad. So the device half is tactroller's to
build, and the game half is here.

- **In tactroller**: a `Gamepad` beside the pointer, polled per frame like the keys, with sticks, triggers, buttons and
  rumble; each pad identified by vendor and product, and mapped to a **family** (Xbox, PlayStation, Nintendo, Steam,
  generic). On Windows that is XInput or GameInput, on Linux evdev, on macOS GameController, each over Panama as
  tactroller's other bindings are. Hot-plug is an event.
- **In game-input**: the game declares **actions** ("jump", "interact"), not buttons, and a binding table maps each
  action to a button per family, rebindable by the player. Whichever device was used last (a pad, or the keyboard and
  mouse) is the **active family**, a state the overlay reads.
- **Prompts follow the hand.** A prompt widget names an action; it draws the glyph of the button that action is bound
  to on the active family. Pick up a different controller, or touch the mouse, and the state changes and every prompt
  repaints that frame. That is the real-time swap, and it is an ordinary derived value in the overlay, nothing special.
- **The art** is one glyph set per family, drawn on the design canvas like the rest of the suite's art and copied in as
  vexelray-icons' copies are (docs/TODO.md: where the existing button icons live).

Input ownership stays as *Two hosts* says: the overlay takes what it wants first, the game the rest, and a pad drives
the overlay's menus through focus as the keyboard does.

### Audio (game-audio)

Inspired by Half-Life's room DSP, but modelled rather than chosen from a list. The split is the usual one here: **the
DSP is pure and runs in a test; only the last step touches a device** (vexelray-audio's ring).

- **Emitters and a listener are parts** of entities, so they move with the world and are read off its snapshot.
- **Propagation asks the world's fields.** The CPU twin that answers collision answers "what is between this sound
  and the ear": a direct path marched through the field, occluders found, and paths through **portals**, which
  game-scene already cuts the world into. A closed door is a portal with a state; closed, it passes a low-passed,
  attenuated path, and open it passes the direct one. The cost is bounded per frame like any other budget.
- **Materials sound.** The material role gains acoustic absorption and scattering per band beside albedo and
  roughness, so a fractal cave sounds like the surface it is drawn with, from the same shadelet.
- **Reverb zones are regions**, with their reverb either set by hand or estimated from the region's volume and its
  surfaces' absorption. Moving between zones crossfades. **Ambience over a region** is an emitter with an extent
  rather than a point: it surrounds the listener inside the region and narrows to its edge from outside.
- **The DSP**: partitioned FFT convolution for reverb impulse responses and for HRTF binaural rendering, biquads for
  occlusion and distance filtering, delay lines for Doppler, all tunable, and all CPU code with SIMD (the Vector API)
  where it pays. A stereo or surround fallback when HRTF is off. Whether any of it moves to the GPU through vast is a
  measurement, not a plan.
- **Clocks.** Audio runs on its own device clock and a lane of its own; it reads the world's snapshot interpolated as
  the view does, and never waits for a step. A rate domain for audio blocks is a kronometer clock like the others.

### Instance batching in the uber shader

The style table already makes "a thousand fractals is a table write". Batching makes it **one draw**:

- **A batch is everything that shares a composition and a technique.** Its instances are rows: an id into the
  dispatcher, a motor, the instance's style row. The rows are a column of the world (*Entities*), sent to a device
  feed as they stand.
- **Meshes** draw instanced, one call per mesh and material composition, with transforms from that feed.
  **Marched objects** are culled into a per-frame list of instances per tile (bounds, then cones), and the march
  dispatches over that list, which is open question 4 answered towards one march.
- **Culling and the indirect draw are built on the GPU** where the counts are large, so the CPU sends the column and
  nothing per instance.
- A batch never needs a recompile: what changes is rows. A new composition is a new pipeline, made at load
  (open question 9).

### A graphics pipeline the game can replace (game-render)

A world is already drawn as a list of techniques. The pipeline makes that list **data a game owns**: named passes,
the targets each reads and writes, and the techniques in each, checked for a missing target or a cycle when it is
built, not when it draws. The engine ships a default (depth pre-pass for meshes and shells, the march, lighting,
transparency, the overlay, tone), and a game replaces any pass, adds its own, or writes its own pipeline. The roles in
the uber shader are the fine-grained hook; passes are the coarse one. Both hosts take whatever pipeline the game
gives, because `-render` builds it and they only run it.

The design is [pipeline.md](pipeline.md), 2026-12-23, its first three steps built: passes that meet only through named pictures, and what a
surface asks of the world (shadow, sky, mirror) as roles whose answers are chosen.

### Animation and armatures (game-anim)

- **An armature is a tree of bones, each a motor** relative to its parent. A pose is a column of motors; a clip is
  keys on a kronometer tempo; blending is weighted in the motors' logarithms, so it never shears or shrinks.
- **Posing runs on the CPU, skinning on the GPU.** The pose column goes to a device feed and the mesh technique skins
  with it. The CPU keeps the pose so gameplay can ask where a hand is, and the picked mesh agrees with the drawn one
  for the same reason the fractals do: one function, two places.
- **Constraints and inverse kinematics** are systems over the pose column, run after the clips and before the feed.
- **Fractals animate the same way**: a fractal's parameters are keys on a clip as a bone's are, so the timeline
  (*The editor*) edits both.

### Assets and scripts (game-assets, game-script)

- **The package is `.vxa`, which exists.** `vexelray-codec-asset` writes and reads the stack's asset file: any number
  of meshes, point clouds, volumes, 2D and 3D textures, distance fields, compiled shadelet compositions, looks and
  SDG drawings, side by side in one file, each with a name the others refer to it by. It is one intrabuf payload, with a
  text form to diff. It has no GUI type and no device, so game-assets may depend on it. The engine does not make a
  second container.
- **It already has the property a game needs most**: every schema is FULL, so an old game opens a newer file and a new
  game an older one, and an item with a codec or format the reader does not know is one unreadable item, not a failed
  file. The price is that its schemas only grow at the end.
- **A `Look` is nearly a fractal already**: a source, modifiers and painters by name, with their floats, checked
  against the composition by layout hash. What it lacks is the world's material, light and composite roles.
  `ShaderStage` names its host (canvas or panel today), so the world's composition is a third host name.
- **What it lacks for a game** (docs/TODO.md): sounds, materials, armatures, clips, scenes, prefabs and scripts; clip
  shells and their level chain (`vexelray/docs/clip-shells.md`, *In the `.vxa` file*); and streaming, since a file is
  read whole and is 2 GB at most.
- **Who owns a new kind.** What any VexelRay application could use (a sound, a material, an armature, a clip) is a new
  list on `Asset`, in vexelray-codec. What only this engine means (a scene, a prefab, a script) is this repo's schema,
  carried whole as bytes with a type name, as `Drawing` already carries an `.sdgb`. So the codec never learns what an
  entity is.
- **A region's assets are one or more `.vxa` files**, with a game manifest naming each file, its hash and the regions
  and levels of detail that want it. The file is then the unit of loading, caching and download, and reading one whole
  is right. Whether they ship loose or in one archive with an index is open question 16.
- **A script is a behaviour as data.** It declares parts, systems and event handlers; it is loaded into the world at
  run time and runs inside the step under the same rules as a Java behaviour: it reads what it is given and answers
  with writes and events.
- **A script from the network is not safe because it is handed little.** Having no ambient authority (only the parts
  and events it was given) stops it reaching out; it does not stop an endless loop from wedging the world's lane, or a
  script from taking all the memory. So each script also has a **budget of work per step and a cap on memory**. The
  budget counts operations, not time, so that a script is cut off at the same place on every machine (*Determinism*).
  One that overruns is stopped and reported by name, and the world goes on.
- **A downloaded package is hostile until checked.** Intrabuf assumes both ends are trusted, and a `.vxa` can hold
  SPIR-V, which a driver runs. So a package from outside is signed and its hash checked before it is decoded, its
  unpacked sizes are capped, and a composition from an untrusted source is lowered here from vastir, never taken as
  SPIR-V (open question 9).
- **Fast**: a script is compiled, not interpreted, when it loads: to JVM bytecode on the JVM, and through an
  interpreter on a native image, where nothing can be generated at run time (open question 13). Its pure functions
  (a curve, a shape, a field) may lower to vastir instead, and then run on the GPU as well as the CPU, as shadelets do.
- **The editor's triggers are scripts**: the event, condition, action tables of a map editor are a view of the same
  thing, so a map's logic made by clicking and one typed by hand are the same file.

### The editor (game-editor)

Inspired by the TES Construction Set and the Warcraft and StarCraft map editors: **a world you edit is a world that
runs**. The editor is a vexelray-gui application with the world in a game-pane, and every edit is a message to the
world, recorded so it can be undone and saved as assets.

- **Placing and inspecting**: drag assets in, select, move with gizmos that snap by icosian steps (*Transforms*), a
  property panel generated from a part's record.
- **Topology** in the manner of ProBuilder: meshes as editable half-edge data, extrude, bevel, inset, loop cut, and
  boolean shapes made as SDF brushes, a box minus a Menger sponge. Because a brush is a field, it is also drawable as is
  and collidable as is.
- **Regions, portals, reverb zones and ambience** are drawn as volumes in the world and edited as such.
- **The timeline** edits clips: bones, a fractal's parameters, a camera, events at a time, each on its tempo.
- **Triggers** as tables of event, condition and action, written as scripts.
- **Play in place**: the world runs from where the editor stands, on its own clock, and stops back to the edited state.

The editor is the largest of these and depends on most of them, so it comes last, and starts as an inspector that only
reads a running world.

## What the basics left out

Added 2026-12-21, from a review of the plan for what was missing. The first four shape how the world stores its
entities, so they are **settled before the columns are built**, even where what they lead to comes much later.

### Identity and saves

- **`EntityId` does not survive a reload.** It is a slot and a generation, right inside one run and meaningless in the
  next. An entity a save, a scene, a script or another machine must name also has a **lasting id**, given when it is
  authored or spawned, and a column like any other part. **Built 2026-12-22**: the `Lasting` part, by which the world
  finds its entity.
- **A save is a difference from the scene**: what was made, destroyed and changed since the scene's own files. Saves
  stay small, and a patched scene still opens under an old save. World timers, clocks, the random state and scripts'
  parts are in it, or a door closing in three seconds never closes after a load.
- **Built 2026-12-22**: `Save`, the whole world as a value, from which a restored world steps to the same snapshots.
  Within it `EntityId`s do survive, since every slot and generation is kept. The difference from a scene needs scenes
  (step 7), and bytes need `.vxa` (docs/TODO.md).
- **Parts change shape.** A part's record has a name and a version, and a save reads forward by intrabuf's FULL rules,
  as `.vxa` does. What growing at the end cannot express needs a migration the game supplies, tested against old saves
  kept in the repo, as `golden/sampler-1.0.vxa` is kept.
- **A region that unloads keeps its changes**: the same difference, held for that region.

### Determinism

**Proposed: the same build, given the same start and the same input, steps to the same snapshots.** That buys replays,
bugs that reproduce, tests of whole games, and keeps prediction and rollback possible. Step 1 has it, because entities
step in id order. Columns lose it unless it is kept on purpose, since a row's place depends on what came and went.
**Built 2026-12-22**, for one build on one machine: `SaveTest` replays a world, and goes on from a save of it, to equal snapshots.

- Systems run in a declared order, and what a system does may not depend on row order, or it visits in id order.
- Randomness is the world's, seeded, and part of its state. Nothing in a step reads the wall clock.
- **Nothing in gameplay reads the GPU.** The CPU twin answers, and the picture agrees with it to a tolerance.
- **Across different machines** is a stronger promise and is not made yet. Java's arithmetic is the same everywhere,
  but `Math.sin` and its kind need not be, and whether vast's CPU code is has to be checked (open question 17).

### Networking

Nothing is built for it yet, but the world is kept ready: input is already messages, a step is a function of state and
input, and a server is a headless host. The plan assumed is **a server that decides**: clients send input, the server
sends changed columns for the regions a client is near, and the client predicts its own player and corrects. Lockstep
would need determinism across machines. Which, or neither, is open question 18.

### Hierarchy and prefabs

- **A parent is a part**, naming an entity and optionally a bone: a sword in a hand, a lamp on a train. Placements
  are resolved from the root down, by depth, once per step. Destroying a parent destroys its children unless detached.
  **Built 2026-12-22** except the bone and the placements: `Parent`, always alive and never in a loop.
- **A prefab is entities as an asset**, and an instance is a reference to it with its **overrides**, by part and field.
  Prefabs nest. A change to a prefab reaches every instance except where one overrides it, so overrides are kept as
  such in scenes, saves and the editor, and never flattened.

### What most games need

- **A character controller, early.** Walking on a fractal is the headline meeting gameplay, and it is hard: the surface
  has no smallest feature and no dependable normal. Proposed: a body meets the fractal at a **fixed detail of its own
  size**, not at the detail drawn, so the ground does not change as the camera nears. Then what is stood on and what is
  seen differ by a known amount.
  **Built 2026-12-22**: `Walking`, a behaviour over three parts (`Walker`, `Steer`, `Stance`), on a `Ground` asked of the
  twin. A body is a column of balls, and a place is kept only if they fit there by the ground's distance.
  On the sponge **the fixed detail comes by itself**: a hole narrower than the body does not change the distance at the
  body's radius, so sponges of 3 and 8 levels were walked to the last bit alike by a body wider than the fourth level's
  holes. Such ground needs no coarser copy. On a source whose distance is an estimate (the bulb) only the middles of the
  balls are proved to stay out. No normal is trusted: one suggests a way out, and whether a body stands is found by
  letting it down a little and seeing whether it sinks.
- **Cameras**: follow, orbit, first person, cuts and blends, kept out of walls by the CPU twin.
- **Shadows and indirect light**: a mesh shadows a fractal and the reverse. Shadow maps with shells and marched soft
  shadows are both possible, and ambient occlusion comes cheaply from a distance field. It is a pass and a role, and
  must be in the first pipeline's shape even if the first picture has none.
- **Navigation and AI**: paths through spaces with no navmesh to bake. A sparse grid of walkable cells sampled per
  region from the CPU twin is the start; it is a loading job.
- **Particles, decals, sky, weather, terrain and water**: particles and water on the GPU through a feed; terrain is a
  field with fractal detail (*Fractals*).
- **Import**: glTF for meshes, materials, armatures and clips, into `.vxa`. vexelray-codec-mesh reads OBJ, PLY, STL and
  OFF, geometry only. Import happens in the editor or a build tool, never in a running game.

### What shipping needs

- **Performance as a promise**: a frame budget per pass with GPU timings against it, dynamic resolution, and quality
  settings that bound iterations and march steps. Marching makes this urgent, since a fractal's cost follows the
  camera, so the timings start with step 4.
- **Hot reload** of shadelets, scripts and assets in a running world, which the editor depends on.
- **Localization**: text by key, fonts per script, and voices as assets by language.
- **Accessibility**: remapping, which *Gamepads* has; subtitles and visual cues for sound, which the audio's emitters
  can drive; colour-blind safe palettes; reduced motion, which fractals that breathe make necessary.

### The first game

**The engine needs a game to be judged by**, and nothing in the order of work made one. It is small: one fractal cave,
a door, a sound behind it, something to pick up and a gamepad to walk with. It is `vexelray-game-demo`, begun with the
first picture at step 4, and each later step ends in it. What it does not need is not built yet.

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
   **Built 2026-12-21**: `WorldShadelet` (the roles; a modifier either moves the point or changes the distance),
   `WorldLook` and `Environment` (an object's parts; the world's lights and composites), `WorldComposition` (the
   dispatcher as functions: `distanceAt`, `normalAt`, `shade`, and one for the air and one for the display), `WorldTable`, and `CoreWorld`'s
   starting set. Sphere and box agree with arithmetic written out in the test, with vexelray-surface's fields and, where
   there is a device, with the GPU. A step factor is a promise, `distance * step` never passes the surface, and a
   twist is held to it. It needed vast to let a kernel's functions read its buffers (supirvast 0.2.5). Marching, and
   more than one object to a ray, wait for step 4 (open question 4). What it found is in docs/TODO.md.
3. **game-fractal: one fractal, both ways.** A Menger sponge and a Mandelbulb as sources, with step factors and an
   orbit trap; the CPU twin answering where the surface is, judged against known geometry.
   **Built 2026-12-22**: `Fractals` (`MENGER`, `MANDELBULB`, and `ORBIT`, a material that reads their traps) and `Twin`
   (an object's distance, normal and a ray's first hit, over the tables the GPU is given). A fractal here is **a solid
   with an exact definition at a stated detail**, so the tests ask the definition: the sponge against a grid of little
   cubes, the bulb against its orbit in doubles. The sponge's distance never overshoots. The bulb's step is proved at
   each point, by bounding how far a ball about it can spread through the iteration. CPU and GPU agree to 5e-6 on the
   sponge and 5e-3 on a power 8 bulb of 6 iterations. What it found is in docs/TODO.md.
4. **game-render and game-pane: the first picture.** The composition lowered to SPIR-V at build time, marched by a
   technique in a `TechniquePane` in a small framework application; the camera through `@Draw`.
   **Built 2026-12-22**: in game-render `Camera` (a motor and a lens; its ray on the CPU), `WorldShader` (one march over
   every object in the list, stopping within half a pixel; a game subclasses it and its build lowers it), `March` (the
   step cap and the finest detail, the marcher's to choose) and `WorldTechnique` (both are passes since 2026-12-23,
   [pipeline.md](pipeline.md): `WorldShaders` is what a game subclasses, `WorldPipeline` what it draws with); in game-pane `WorldPane`; and
   `vexelray-game-demo`, a sponge to walk through. The picture is held to the CPU twin: along the camera's ray through a
   pixel the twin meets what was drawn there, at the distance it was drawn, and a second technique's wall hides exactly
   what is behind it. On an RTX 5070 Ti Laptop at 1920 x 1080, offscreen, the sponge costs about 2.5 ms a frame from any
   of three places, and a Mandelbulb filling the view 44. What it found is in docs/TODO.md.
5. **Any shape, carved by any fractal.** The headline feature: an object is **a shape, a fractal, the materials of its
   cut faces and those of its inside**, sharing the world's light and depth, and the engine draws it the cheapest way
   that looks right from where the eye is. In three parts, each ending in the demo:
   1. **Clip shells.** The shape is a convex mesh; the rasteriser finds it, and a ray marches only between where it goes
      in and where it comes out. **Built 2026-12-22**: `Shell` (planes and the faces between them, from planes, points,
      a box or a ball), `WorldLook.cut`, `WorldTables.shelled`, and in game-render the pass `shells`.
      The shell is in the world's tables, so the CPU twin is cut by the same planes, and an object can be met **as it is
      carved or as its shell whole** (`FullStyle` in the same shell). Drawn through its shell an object is what the
      march draws of it whole, from outside and from inside it, and its materials are where the twin says. At
      1920 x 1080 on an RTX 5070 Ti Laptop the demo's four add 0.2 to 2.3 ms to a frame, and 10 with a Mandelbulb gem 2 m
      away. That gem took `March.trust`: a picture may move by more of an estimate than is proved, a body never does.
      A cut face may have **relief from the fractal's own field** (`ReliefStyle`): its traps are a height, and their
      slope at that very point leans the normal it is lit by.
      **A surface is lit whole, 2026-12-23**: `light.svl`, in the shader language, has GGX with its lost bounces put back,
      metal, a clear coat (`CoatStyle`, which lies flat over relief) and a thin film (`FilmStyle`), and a sky
      (`SkyStyle`) it mirrors. Its tests add the light up: no surface sends on more than reaches it, a white one nearly
      all, at any roughness, on the CPU and the GPU. It costs the demo's frames less than 0.3 ms.
      **Mirrors see the world, 2026-12-23**: a ray from every surface smooth enough (`mirror.svl`, the answer
      `mirror-ray`), over everything however it is drawn, widening as the mirror is rough; what it meets is lit in full
      and mirrors the sky. On a flat mirror it is held to a ball's own equation, on the CPU and the GPU. At 1920 x 1080
      the demo's frames went from 4.4 to 7.2 ms at the door and from 7 to 16 with the gem filling the view.
      **Lights throw shadows, and a cave is dark, 2026-12-23** (`shadow.svl` and `openness.svl`, the answers `shadow-ray` and `sky-cones`): a ray to
      each light that has a place to come from (`WorldShadelet.Cast`), softer the wider the lamp and the farther what casts it;
      and six cones that ask the distance how much of the sky is left, each with the sky of its own direction. All of it over
      everything, however it is drawn, and in mirrors too, there with one cone. The shadow of a ball is held to its equation, and
      the sky by a wall and under a ball to their solid angles, on the CPU and the GPU. It is dear: at 1920 x 1080 the demo's
      frames went from 7 to 30 ms at the door, from 8 to 37 by the ball and from 16 to 39 with the gem filling the view.
   2. **On the surface only.** The fractal evaluated where the shape's surface is and nowhere else, no march: inlay,
      etching, cross-sections, and what a carved object is far off. Filtered by the pixel's footprint
      (`vexelray-fields-fractal`'s `Coverage`), and compared with part 1 on the same objects, look and cost.
   3. **Through the lattice.** A Menger sponge and its kind stepped cell by cell, with a bound on the steps and exact
      edges, measured against the march.

   Left for after them: shapes with hollows, meshes with normals of their own and textures (`vexelray-technique-mesh`
   draws them, in its own light), the switch between ways hidden, and shadows.
6. **game-window (plan 1): a game with an overlay.** A full-bleed pane, a HUD and a menu over it, driven by
   `ottermate`.
7. **game-scene: a world bigger than memory.** Regions, residency and budgets, judged headless first: a camera flown
   through a scene in a test, asserting what was resident when, and that the budgets held. Then on the device, with
   loading jobs, the upload source and a scene swap behind a loading screen.
8. **Level of detail and motion.** Footprint-driven iterations, a shell's far texture baked by a job, a fractal whose
   parameters move on its own clock.
9. **The physics bridge**, once vexelray-sim-physics' boundary contract exists.

Where *The engine's basics* fall in it:

- **game-math** before step 4, which needs a camera: rotors and motors, with property tests. **Built 2026-12-22**
  (*Transforms*). The icosian snaps come with the editor, or with the first fractal folded by them.
- **Entities as parts and columns** right after step 2, before a world holds anything heavy; step 1's tests are
  rewritten against it. Lasting ids, determinism, and parents and prefabs are settled first, and a save and a replay
  are among its tests. **Built 2026-12-22**, prefabs excepted: a part's fields have names an override can use
  (`position.x`), and the rest waits for assets.
- **The character controller** right after step 3, as a headless test: a body walks a Menger sponge and does not fall
  through, stick or jitter. **Built 2026-12-22** (*What most games need*): held to the sponge's own definition, not to the
  distance it walks by. What it found is in docs/TODO.md.
- **The first game** from step 4, and every step after it ends in it. **GPU timings** and the pipeline's place for
  shadows start there too.
- **Instance batching** and **the pipeline as data** with steps 4 and 5, since the first picture is drawn through them.
- **Gamepads** with step 6: tactroller's `Gamepad` on Windows first, then actions and prompts in the overlay.
- **Animation** after step 5: one skinned mesh beside a fractal, both on one clip.
- **Audio** after step 7, since propagation needs regions and portals: first a mixer and HRTF in a test, then
  occlusion through a door.
- **Assets**: `.vxa` meshes from step 5, the manifest and per-region files with step 7's loading; glTF import with
  animation. **Scripts** after them, with their budgets from the first one.
- **The editor** last, beginning as an inspector of a running world.

## Open questions

1. **Where the 3D shadelet host lives.** Here first, then the shared machinery lifted into `vexelray-canvas` or
   `vastir` once there are two hosts. Or generalise canvas `Composition` now, before there is a second host to
   generalise from.
2. **An engine-owned frame (window plan 2).** It needs a `Gui` tree driven by a host other than `GuiApp`; that is
   vexelray-gui's to plan, and only worth it if the sampling pass costs.
3. **Per-frame numbers.** Settled at step 4: a camera is a motor, 7 of the 32 floats of `TechniqueView.PARAMS`, its lens
   is fixed in the shader, and lights are in the world's tables. What moves by the hundred goes in a bound buffer.
4. **A technique of many objects.** Step 4 took one march over every object, each asked at every step of every ray: right
   for a few. Culling by bounds, and where the bounding structure is built (a job, the world lane, the GPU), are open.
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
13. **The scripting language.** A language of the stack's own, an existing one embedded, or Java itself loaded as
    content. It must compile fast on the JVM, still run in a native image (where no bytecode can be made at run time,
    so an interpreter or an ahead-of-time step), have no ambient authority, and lower its pure parts to vastir.
14. **How far propagation goes.** Direct path, occluders and portal paths are the plan. Diffraction around edges,
    early reflections traced through the field, and impulse responses baked per region are each a cost to measure
    before it is promised.
15. **Where the editor's state lives.** Edits as messages to a running world, saved as assets, is the plan. Whether an
    edited world and a played one are the same world with play paused, or the editor holds a model the world is built
    from, decides undo and play in place.
16. **Loose files or one archive.** A game's `.vxa` files shipped as they are, beside a manifest, or packed in one
    archive with an index so a region is read from the middle of it. Loose is simplest and suits downloads and patches.
    An archive opens faster and is tidier to ship, and would be a thin index around whole `.vxa` files.
17. **How far determinism goes.** The same build on the same machine is proposed. Across machines needs every function a
    step calls to give the same bits everywhere, vast's CPU code included, and is what lockstep and shared replays want.
18. **Whether the engine is for multiplayer.** A server that decides, lockstep, or single-player only. The first two
    ask different things of the world, and ruling multiplayer out would drop what is kept for it.
