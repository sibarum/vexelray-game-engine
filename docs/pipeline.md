# The render pipeline

Status: **built**, all four steps (2026-12-23). It details [architecture.md](architecture.md), *A graphics pipeline the game
can replace*. The ask, the author's: the whole render pipeline modular, and its architecture in place before anything is
made fast.

## Where it stood

Before step 2, which is why there is one. A world is two techniques drawn into one target, and each does everything: finds the surface, works out its material,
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
 march, shells ─▶ gather ───────────▶ light ─────────▶ air ──────────▶ display
 what is at       shadow, sky, mirror surfaces lit,    fog, volumes    exposure, tone, sRGB,
 each pixel       (each its own pass, linear HDR;                      into the host's target
 march│shells│mesh or none: see below) then glass…
```

### Passes

A pass has a name, what it reads, what it writes and what it draws.

```java
WorldPipeline world = new WorldPipeline(shaders, tables, camera);
world.standard()                                         // march, shells, light, air, display
        .before("light", world.pass(HALF_SKY))           // answers the sky, at half the size, so that light need not ask
        .replace("display", world.pass(NIGHT))
        .after("light", world.pass(OUTLINE))             // stages of the game's own
        .technique();                                    // what any host draws
```

- **A picture is a value**: a name, a format and a scale of the frame (`FULL`, `HALF`, a size). Keeping last frame's waits for
  a pass that wants it.
  Passes meet only through pictures. Nobody holds another pass.
- **The order is the list's**, as written. It is checked when the pipeline is built, and an error names the passes: a picture
  read before it is written, written by nobody, begun by two and not drawn over by the second (`Write.over`), or read as another
  format. Nothing is reordered, so nothing needs a cycle check, and what is drawn is what is written down.
- **A read may be optional.** A pass says what it does without it, so taking a pass out is a lawful pipeline, not a broken one.
- **A pass nobody reads from is left out**, and said once.
- **A pipeline is an immutable value**, made and realised at load as a composition is. Changing one is another pipeline; what
  changes in a frame is numbers in tables, as it is now.
- **What all passes share is made once** (`Pass.Shared`): the world's tables and the camera's numbers. The first pass to ask makes
  it, and it hears of each frame before any pass does.
- **Every way of drawing a thing is a pass of its own**: `march` and `shells` both write `SEEN` over what is there, tested by one
  depth, and a game's meshes would be a third.

Under it, one **surface contract**, the picture `SEEN`: RGBA32F, one a pixel, of *object, distance along the ray, and
the normal in two*. Whatever can write that is a way to draw things: a march, a shell, a mesh, a surface-only fractal, a
lattice (step 5's parts 2 and 3). The rest is worked out from it by the same functions the march calls today, so
lighting is written once and each pixel is lit once. An object's id is a whole number in a float to 2^24, as in the
tables. One attachment is enough for now; textures and skinned meshes will want a second (uv, a material).

### Roles, and who answers

The surface model asks the world three things: *how much of this light gets here*, *what is there of the sky*, *what does this mirror
find*. Each is a role with an answer that is chosen, not called by name:

| Question | Answers |
| --- | --- |
| **shadow** of a light | none; a marched ray (today's); a shadow map; a picture |
| **sky** over a surface | all of it; cones (today's); a picture; later, probes |
| **mirror** along a ray | the sky; a marched ray (today's); a picture |

- **An answer is a shadelet** (`WorldShadelet.Shadow`, `Openness`, `Mirror`), so it is pure, is in the composition, runs on the CPU and is
  tested there. A game adds its own, in the shader language: what it may ask of the world is what it declares `extern` (`Space`).
- **A picture is an answer too.** The pass samples it and hands the value to the pure function as an argument. No role ever reads a
  picture itself: the CPU backend has none (vast refuses `SampleTexture`), and it would tie a function to a pass.
- **The same shadelet serves both ways**: called in line by the light pass, or by a pass of its own that writes its picture at another
  scale. So "the sky at half the pixels" is a line in the pipeline, and no new shader function.
- **What a mirror meets has no pixel**, so it is lit by in-line answers always. An environment may name others for it
  (`Environment.mirroring`), and an answer knows as its code is made if it is asked there (`Asker.mirrored`).
- **An environment names the answers**, each with its style, as it names a sun: `shadow-ray`, `sky-cones` and `mirror-ray` are the
  engine's. Where it names nobody, a light goes through everything, all of the sky is there, and a mirror finds the sky.

Materials, lights, skies and composites stay as they are. Composites divide by what they are: fog belongs to `air`, tone to
`display`. That is also what a reflection lacks today (docs/TODO.md): air without tone.

## Where it runs

**A pipeline is one `RenderTechnique`.** Its passes before the last draw into pictures of its own; the last draws into the
host's target and writes the scene's depth there. So:

- Neither host learns of it. `TechniquePane`, `GuiApp` and a window of the engine's own run it as they run any technique.
- Techniques that exist (`technique-panel`, `-mesh`, `-canvas`) are listed after it, are hidden by its depth, and need no
  change. They write display colours, so they are not in the world's light or fog until they write `SEEN` or linear light.

It needs one thing the contract did not have: **a place to record before the host's pass begins**. All of
these are built (vexelray's `docs/techniques.md`, *Passes of its own*).

| Where | What is needed |
| --- | --- |
| vexelray-engine-api | `RenderTechnique.prepare(FrameContext)`: the same command buffer, outside any render pass; by default nothing. Both hosts call it for every technique before they begin |
| vexelray-vulkan | `PassImage`, `ImagePass`, `ImageSet`: any colour formats (R8, RGBA16F, RGBA32F) and a depth, each sampled later, loaded or cleared; several colours in one pipeline (`withColours`); adding as a blend (`toAdd`); nearest sampling, since a 32-bit float need not filter |
| vexelray-engine-embedded | `DrawTimes` told of a technique's own passes (`passes()`, `passDone`), so each is timed by name |
| supirvast | `ShaderBundle`, a class that lists several `ShaderSource`s: a game's build lowers every pass from one subclass of `WorldShaders` |

Pictures are used within a frame, on one queue, with barriers between passes, so one of each is enough however many frames are in
flight. Only a resize has to wait before it frees them, and a kept picture has two.

**The runner knows nothing of worlds**: `Pipeline`, `Pass` and `Picture` are in game-render in a package of their own with no
import from the rest, held by a test. When something else wants it, it moves to vexelray whole.

Compute passes have the same shape (reads, writes, a name) and are left out until something needs one: culling, most likely.

## The order of work

Each step leaves the demo's picture as it is, and a test says so. None is for speed, though the second should bring some.

1. **The hook** (built). vexelray: `prepare`, targets with formats, their timings. A test technique draws into float pictures
   and shows them, under both hosts (`OwnPassesTest`).
2. **The runner and the split** (built). In game-render, `pipeline` is the runner (`Pipeline`, a `Plan` of it that is checked with
   no device, `Pass`, `Picture`), and `WorldPipeline.standard` the engine's own: `march` and `shells` into `SEEN`, `light`, `air`,
   `display`. `Seen` is the surface contract (`seen.svl`), and a composite says if it is of the air or of the display. The
   renderer as it was, one shader that does it all, is in the tests (`InOneShader`), and no pixel of 540,000 is more than one level
   of 255 from it. In five views of the demo, drawn before and after, 99.9 percent of the pixels or more are within a level; the
   rest are along a fractal's edges, where a last bit decides.
3. **The questions as roles** (built). The three roles, the engine's answers to them, and `Question`: a function that answers each by
   itself, for a pass that does so ahead, and a `shade` that is handed the answers (`WorldComposition.functions(tables, given)`).
   In the demo's five views 2 pixels of 3,100,000 changed, by one level. `AnswersTest` has a game's own answers, nobody's, and
   answers handed in, which light a surface as those asked in line do. 4. **The proof** (built). Three changes made as a game makes them, in the demo (`Looks`, `-Dlook=half-sky,outline,night`): the
   sky's cones in a pass at half the size, an outline from `SEEN`, and another `display`. They did need changes below, so the
   design had been wrong there, in one place: **a game could write a pass, but not one over a world**. The tables, a pixel's ray
   and the frame's numbers were the engine's alone, its shaders could not be compiled with the engine's, and `light` could not
   be handed an answer. What was opened:
   - `WorldStage`, a pass over the whole picture: a name, what it reads and writes, and its code for a `Pixel`, which has the
     ray, the pictures and the world, and calls into the game's own `.svl`. A game gives its stages to its `WorldShaders`,
     which compiles them, and `WorldPipeline.pass` puts one in a pipeline.
   - **A stage that draws `WorldPipeline.answer(question)`** answers it for `light`, at any size. One smaller than the frame is
     taken back by those of the four texels around that saw the same surface, and where none did it is asked in line
     (`nearby.svl`), so no edge has a halo.

   The engine's own picture and its time are as they were, to the byte. An answer at the frame's size gives the light in line to a
   level. The half-size sky keeps all but 1 or 2 percent of the demo's pixels within 8 levels, and softens its finest creases.

After it, each a pass or an answer and not a rewrite: meshes with textures, glass, bloom, edges smoothed over frames (a kept picture
and motion), shadow maps, a pass that culls.

## What it costs

- **Memory**: `SEEN`, its depth, and the light and the air in 16F are 36 bytes a pixel, 75 MB at 1920 x 1080.
- **Time**: less than it was, since what is drawn over is no longer lit first. Whole frames of the demo at 1920 x 1080 on an RTX 5070 Ti
  Laptop, offscreen, before and after step 2: 28.8 and 21.5 ms at the door, 34.7 and 22.5 by the ball, 39.5 and 36 a way off
  the gem, 38 and 30.5 with it filling the view, 10.8 and 8.4 from afar.
- **What each question costs**, as its answer is taken away, in the same frames at 1920 x 1080 in ms. The sky's cones are most of it, but
  for a mirror that fills the view:

  | | all | no shadows | whole sky | sky in mirrors | nobody asked |
  | --- | --- | --- | --- | --- | --- |
  | the door | 22.8 | 20.0 | 10.6 | 21.9 | 6.0 |
  | by the ball | 24.3 | 22.5 | 10.4 | 23.3 | 7.0 |
  | a way off the gem | 37.0 | 35.6 | 23.1 | 31.3 | 16.3 |
  | the gem filling the view | 32.4 | 31.1 | 20.2 | 15.9 | 9.7 |
  | from afar | 8.6 | 7.7 | 5.6 | 8.5 | 4.5 |

- **The sky at half the size** takes these frames from 22.8 to 18.7 ms at the door, 24 to 19 by the ball, 36.5 to 31.5 a way off the
  gem, 32.5 to 27.5 with it filling the view, and 8.8 to 7.8 from afar. It is not the demo's own picture. What is seen in mirrors still
  asks in line.
- **Shaders multiply**: `light` is compiled with and without each answer some stage draws, so up to eight of it.
- **The choice itself** costs 2 to 6 percent: step 3 made these frames 0.6 to 1.5 ms longer, but not the one from afar, and why is not known (docs/TODO.md).
- **Some work twice**: the light pass asks for the material's traps again at the point it is given, one question a pixel against the
  hundred or so of its march and its rays.
- **Glass and smoke** do not fit one surface a pixel. They are drawn after `light`, lit in line.

## Open

1. **Is the order given or found?** Given, here: a list is read top to bottom and a wrong one is refused. A graph that finds its own
   order suits a pipeline put together by strangers, such as mods.
2. **How a mod adds a pass** to a pipeline it did not write: by the names of the standard one, which are then a promise.
3. **Switching at run time** (a quality menu): several pipelines made at load, or one made in a loading job as compositions are.
