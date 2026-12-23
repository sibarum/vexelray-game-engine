# The render pipeline

Status: **step 1 of 4 built** (2026-12-23), in vexelray. It details [architecture.md](architecture.md), *A graphics pipeline the game
can replace*. The ask, the author's: the whole render pipeline modular, and its architecture in place before anything is
made fast.

## Where it stands

A world is two techniques drawn into one target, and each does everything: finds the surface, works out its material,
marches its mirrors, its shadows and its sky, lights it, adds fog, tone and sRGB, and writes the pixel. So:

- **Nothing in between can be replaced or reused.** `WorldShader` and `ShellShader` each end in the same five steps, written
  twice. A mesh would write them a third time.
- **How a question is answered is fixed where it is asked.** `WorldComposition.shade` calls the shadow ray, the sky's cones and
  the mirror's ray by name. A shadow map, or a sky found at half the pixels, has no place to go.
- **Light is thrown away.** Fog, tone and 8 bits come before the next thing is drawn, so nothing can bloom, blend in linear
  light, or go between the light and the fog.
- **The host allows one render pass.** A technique is recorded inside a pass already begun, over one RGBA8 colour and
  one depth, and cannot begin another.

## The idea: two kinds of joint

**Passes** are the coarse joint: what is drawn, into which picture, in what order. **Roles** are the fine one: a pure function
at a named place, as today. Everything the renderer does is behind one or the other, and the engine's own parts have no
door a game's do not.

```
 seen ──────────▶ gather ───────────▶ light ─────────▶ air ──────────▶ display
 what is at       shadow, sky, mirror surfaces lit,    fog, volumes    exposure, tone, sRGB,
 each pixel       (each its own pass, linear HDR;                      into the host's target
 march│shells│mesh or none: see below) then glass…
```

### Passes

A pass has a name, what it reads, what it writes and what it draws.

```java
Pipeline pipeline = Pipeline.standard(world)              // seen, light, air, display
        .before("light", new SkyPass().at(Scale.HALF))   // writes SKY, which light reads if it is there
        .replace("display", new NightVision())
        .after("light", new Outline());                  // a game's own
```

- **A picture is a value**: a name, a format, a scale of the frame (`FULL`, `HALF`, a size), and whether last frame's is kept.
  Passes meet only through pictures. Nobody holds another pass.
- **The order is the list's**, as written. It is checked when the pipeline is built, and an error names the passes: a picture
  read before it is written, written by nobody, written by two that do not say they add to it, or read as another
  format. Nothing is reordered, so nothing needs a cycle check, and what is drawn is what is written down.
- **A read may be optional.** A pass says what it does without it, so taking a pass out is a lawful pipeline, not a broken one.
- **A pass nobody reads from is left out**, and said once.
- **A pipeline is an immutable value**, made and realised at load as a composition is. Changing one is another pipeline; what
  changes in a frame is numbers in tables, as it is now.
- **What all passes share is given once**: the world's tables, the camera's numbers, the frame's size and time. Today each
  technique uploads its own copy of the tables.

Under it, one **surface contract**, the picture `SEEN`: RGBA32F, one a pixel, of *object, distance along the ray, and
the normal in two*. Whatever can write that is a way to draw things: a march, a shell, a mesh, a surface-only fractal, a
lattice (step 5's parts 2 and 3). The rest is worked out from it by the same functions the march calls today, so
lighting is written once and each pixel is lit once. An object's id is a whole number in a float to 2^24, as in the
tables. One attachment is enough for now; textures and skinned meshes will want a second (uv, a material).

### Roles, and who answers

The surface model asks the world three things: *how much of this light gets here*, *what is there of the sky*, *what does this mirror
find*. Each becomes a role with an answer that is chosen, not called by name:

| Question | Answers |
| --- | --- |
| **shadow** of a light | none; a marched ray (today's); a shadow map; a picture |
| **sky** over a surface | all of it; cones (today's); a picture; later, probes |
| **mirror** along a ray | the sky; a marched ray (today's); a picture |

- **An answer is a shadelet**, so it is pure, is in the composition, runs on the CPU and is tested there. A game adds its own.
- **A picture is an answer too.** The pass samples it and hands the value to the pure function as an argument. No role ever reads a
  picture itself: the CPU backend has none (vast refuses `SampleTexture`), and it would tie a function to a pass.
- **The same shadelet serves both ways**: called in line by the light pass, or by a pass of its own that writes its picture at another
  scale. So "the sky at half the pixels" is a line in the pipeline, and no new shader function.
- **What a mirror meets has no pixel**, so it is lit by in-line answers always, and a pipeline names which: the cheap ones.
- `Mirrors`, `Shadows` and `Openness` leave the fixed environment record and become their shadelets' styles, as a sun's numbers are.

Materials, lights, skies and composites stay as they are. Composites divide by what they are: fog belongs to `air`, tone to
`display`. That is also what a reflection lacks today (docs/TODO.md): air without tone.

## Where it runs

**A pipeline is one `RenderTechnique`.** Its passes before the last draw into pictures of its own; the last draws into the
host's target and writes the scene's depth there. So:

- Neither host learns of it. `TechniquePane`, `GuiApp` and a window of the engine's own run it as they run any technique.
- Techniques that exist (`technique-panel`, `-mesh`, `-canvas`) are listed after it, are hidden by its depth, and need no
  change. They write display colours, so they are not in the world's light or fog until they write `SEEN` or linear light.

It needs one thing the contract did not have: **a place to record before the host's pass begins**. All but the last of
these are built (vexelray's `docs/techniques.md`, *Passes of its own*).

| Where | What is needed |
| --- | --- |
| vexelray-engine-api | `RenderTechnique.prepare(FrameContext)`: the same command buffer, outside any render pass; by default nothing. Both hosts call it for every technique before they begin |
| vexelray-vulkan | `PassImage`, `ImagePass`, `ImageSet`: any colour formats (R8, RGBA16F, RGBA32F) and a depth, each sampled later, loaded or cleared; several colours in one pipeline (`withColours`); adding as a blend (`toAdd`); nearest sampling, since a 32-bit float need not filter |
| vexelray-engine-embedded | `DrawTimes` told of a technique's own passes (`passes()`, `passDone`), so each is timed by name |
| supirvast-maven-plugin | a class that lists several `ShaderSource`s, so a game names its pipeline once and not a subclass a pass |

Pictures are used within a frame, on one queue, with barriers between passes, so one of each is enough however many frames are in
flight. Only a resize has to wait before it frees them, and a kept picture has two.

**The runner knows nothing of worlds**: `Pipeline`, `Pass` and `Picture` are in game-render in a package of their own with no
import from the rest, held by a test. When something else wants it, it moves to vexelray whole.

Compute passes have the same shape (reads, writes, a name) and are left out until something needs one: culling, most likely.

## The order of work

Each step leaves the demo's picture as it is, and a test says so. None is for speed, though the second should bring some.

1. **The hook** (built). vexelray: `prepare`, targets with formats, their timings. A test technique draws into float pictures
   and shows them, under both hosts (`OwnPassesTest`).
2. **The runner and the split.** `Pipeline`, `Pass`, `Picture` and their checks, tested with no device. The standard pipeline: `seen`
   (march and shells), `light`, `air`, `display`. Judged against today's picture, pixel by pixel, and by the twin as now.
   `WorldTechnique` and `ShellTechnique` become two ways of drawing `SEEN`.
3. **The questions as roles.** Shadow, sky and mirror answered by shadelets; the same picture again. Then with each answer
   swapped for its simplest.
4. **The proof.** Three changes made as a game would make them, without touching the engine: the sky's cones in a pass at half the
   pixels, an outline from `SEEN`, and another `display`. If one needs a change below, the design was wrong there.

After it, each a pass or an answer and not a rewrite: meshes with textures, glass, bloom, edges smoothed over frames (a kept picture
and motion), shadow maps, a pass that culls.

## What it costs

- **Memory**: `SEEN` and the light in 16F are 24 bytes a pixel, 50 MB at 1920 x 1080.
- **Some work twice**: the light pass asks for the material's traps again at the point it is given, one question a pixel against the
  hundred or so of its march and its rays.
- **Glass and smoke** do not fit one surface a pixel. They are drawn after `light`, lit in line.

## Open

1. **Is the order given or found?** Given, here: a list is read top to bottom and a wrong one is refused. A graph that finds its own
   order suits a pipeline put together by strangers, such as mods.
2. **How a mod adds a pass** to a pipeline it did not write: by the names of the standard one, which are then a promise.
3. **Switching at run time** (a quality menu): several pipelines made at load, or one made in a loading job as compositions are.
