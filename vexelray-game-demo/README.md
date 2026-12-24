# vexelray-game-demo

The first game: a Menger sponge 21.6 m across, sunk in level ground, and a person 1.8 m tall who walks through it. What
they collide with is the CPU twin of what is drawn: the same function over the same tables.

```bash
mvn install                                   # in the parent, once
cd vexelray-game-demo && mvn exec:exec
mvn exec:exec "-Dapp.jvmArgs=-Dlook=outline,night"     # drawn another way: half-sky, outline, night, or some of them
```

| Does | |
| --- | --- |
| W A S D, or the arrows | walk |
| drag | look |
| Space | jump |

In the first hall stand four things drawn through their shells: a ball and a tilted block carved from the sponge, a gem
cut from a Mandelbulb, and a plain polygon solid. The grain on the gem's flat faces is the slope of the bulb's own orbit
traps there. The ball is met as its shell, whole, so nobody falls into its holes; the
others as they are carved.

`Sponge` is the place: what is in it, its light, and the shader the build lowers to SPIR-V. `WorldLane` holds the world and
steps it sixty times a second on a thread of its own. `Screen` is the window: it turns the camera itself, in the frame the
pointer moved, and draws the eye between two of the world's steps.

## Driving it

`ottermate` drives it (vexelray-gui's `docs/guides/ottermate.md`). The landmark `where` says where the person stands and
`world` is the picture. A key is held with `keydown` and `keyup` **in one session**, since a connection that closes lets go
of what it held:

```bash
(sleep 9; echo "keydown W"; sleep 3; echo "keyup W"; sleep 1; echo "get where name"; echo "shot walk.png") |
    ottermate --script - --launch mvn.cmd exec:exec -Dautomation=0
```
