# L# (L-sharp): text logic for LittleBigPlanet 3

L# is a small scripting language that Toolkit-ATBR compiles into LBP3 **wired logic**: gates, timers, counters, selectors and microchips, laid out neatly on a microchip's circuit board and saved as a **PS4 plan inside a .mod**. Install the .mod the usual way (for example the Discord bot that turns a mod into a level backup); the item appears as a microchip you can place and wire to buttons, lights, emitters and so on.

Open it with **Tools > L# Logic Editor...** or run it on its own:

```
java -cp toolkit-atbr-windows-amd64.jar executables.LSharp                 # open the editor
java -cp toolkit-atbr-windows-amd64.jar executables.LSharp door.ls         # open a script in the editor
java -cp toolkit-atbr-windows-amd64.jar executables.LSharp --compile a.ls b.ls -o out.mod [--title "My logic"] [--author PSN_ID]
java -cp toolkit-atbr-windows-amd64.jar executables.LSharp --examples -o lsharp-tests.mod [--author PSN_ID]
```

The editor has syntax highlighting, line numbers, **Compile** (Ctrl+Enter or F5), an error list (double-click an error to jump to its line), a 2D preview of the circuit board (double-click a microchip to look inside it, double-click empty space to go back) and **Export as Plan (.mod, PS4)...**, which asks for the item name, description and your PSN ID. Each export gets a fresh GUID, so exporting again never overwrites an earlier item.

## The language

A script describes **one microchip**. Its `input`s become the chip's input ports, its `output`s become the chip's output ports, and every line in between becomes parts on its circuit board. Indentation works like Python (4 spaces; a tab counts as 4). `#` starts a comment.

```python
item "My door logic"          # the inventory name (optional; the editor asks too)
input open_btn, close_btn     # chip input ports, top to bottom
output opened                 # chip output ports
opened = latch(open_btn, close_btn)
```

Lines can be in any order: a name may be used before the line that defines it, and a signal may feed back into itself (that's how a self-resetting timer works). Each name is defined once.

### Expressions

| Write | Means |
|---|---|
| `a and b` | on while both are on |
| `a or b` | on while either is on |
| `not a` | on while `a` is off |
| `a xor b` | on while exactly one is on |
| `if c then a else b` | `a` while `c` is on, otherwise `b` |
| `(a or b) and c` | parentheses group |
| `on` | always on |

Precedence, loosest first: `if`, `or`, `xor`, `and`, `not`. A chain like `a and b and c` becomes **one** gate with three inputs.

### Built-ins

| Call | Part it makes | Value |
|---|---|---|
| `toggle(x)` | 2-output Selector, `x` on its cycle port | flips each time `x` turns on |
| `latch(set, reset)` | 2-output Selector | turns on when `set` turns on, off when `reset` turns on |
| `timer(seconds, start[, reset])` (also `wait`) | Timer | turns on once `start` has been on for `seconds` |
| `counter(target, up[, reset])` | Counter | turns on after `up` has turned on `target` times |
| `selector(n, next)` | Selector with `n` outputs | `s = selector(3, b)` then `s.out0`, `s.out1`, `s.out2` |
| `tag_sensor("label"[, colour])` | Tag Sensor | on while a matching tag is in range |

Timer seconds are rounded to whole frames (30 per second; you get a warning when that changes the value).

### Tags

```python
tag "door open", 3 = opened    # a Tag part labelled "door open" (colour 0-15) switched by 'opened'
```

### Chips (functions)

```python
chip name(in1, in2) -> (out1, out2):
    out1 = ...
    out2 = ...
```

Each call places its **own copy** as a microchip with named ports. Use the result as `d = name(x, y)` then `d.out1`, or `a, b = name(x, y)`; a chip with one output can be used directly in an expression: `lamp = blink(on) and b`. Chips may call other chips, but not themselves, directly or through a circle (a chip can't contain a copy of itself).

### Sequences

```python
s = sequence:
    A: wait 1              # step A lasts 1 second
    B: until done_btn      # step B lasts until done_btn turns on
    C: wait 0.5
    loop                   # after the last step, start again (without it, the last step stays on)
a = s.A                    # on while step A is active
```

Steps: `wait seconds`, `until expression`. 2 to 10 steps.

### Errors

Errors and warnings come with line and column and try to say how to fix it, for example:

```
error at line 3, column 11: 'lamp' isn't defined in this script.
error at line 3, column 5: This '(' is never closed. Add a ')' to match it.
error at line 3, column 7: Unexpected '&&'. Use 'and' instead.
error at line 4, column 9: Chips call each other in a circle (f -> g -> f). ...
warning at line 2, column 7: Input 'b' is never used.
```

Misspelled names get a "Did you mean ...?" suggestion. Wrong argument counts, names defined twice, assigning to an input or `on`, an output never given a value and a step that can never finish are all errors.

## How constructs map to game parts

| L# | Game part | Wiring |
|---|---|---|
| `input x` | microchip input port (named) | the chip's circuit board feeds it inward |
| `output y` | microchip output port (named) | parts target (board, port k) |
| `and` / `or` / `not` / `xor` | AND / OR / NOT / XOR gate, one input per operand | |
| `on` | Always On (one per chip) | |
| `timer(s, start, reset)` | Timer, frames = s x 30, Input Action **Start Counting Forwards** | start on port 0, reset on port 1 |
| `counter(n, up, reset)` | Counter, target n | up on port 0, reset on port 1 |
| `toggle(x)` | Selector, 2 outputs | x on the cycle port; value = output 1 |
| `latch(set, reset)` | Selector, 2 outputs | set selects output 1, reset selects output 0 |
| `selector(n, next)` | Selector, n outputs | next on the cycle port |
| `if c then a else b` | (c AND a) OR (NOT c AND b) | |
| `sequence` | Selector (one output per step) + a Timer per `wait` step + an AND per `until` step + an OR of the step-done signals into the cycle port | each timer starts while its step is active and resets itself |
| `tag_sensor(...)` / `tag ... =` | Tag Sensor / Tag | |
| `chip` call | microchip (named, ports named) placed on the parent board | |
| output = input | a 1-input OR between them | |

**Layout:** parts are placed in columns by signal depth (feedback loops are found and drawn backwards), rows ordered to keep wires short, snapped to the game's 52.5-unit grid with the game's own spacing (157.5 between columns), inputs on the left edge and outputs on the right; the board is sized to fit.

## Examples

These are the items in `lsharp-tests.mod` (made with `--examples`), each a separately named item. The same scripts are in the editor's **Examples** menu.

### L# 1 AND gate lamp

```python
# The lamp is on only while both inputs are on.
# Wire two buttons to the chip's inputs and a light to its output.
item "L# 1 AND gate lamp"
input a, b
output lamp
lamp = a and b
```

### L# 2 Timer blink

```python
# Blinks forever: wire the output to a light.
# The timer runs from 'on' and resets itself, so 'tick' is a short pulse
# every second; the toggle flips the light on each pulse.
item "L# 2 Timer blink"
output light
tick = timer(1, on, tick)
light = toggle(tick)
```

### L# 3 Toggle

```python
# Press once for on, press again for off.
item "L# 3 Toggle"
input press
output state
state = toggle(press)
```

### L# 4 Chip with 2 outputs

```python
# A chip (function) with two outputs, placed as its own microchip.
chip door(open_btn, close_btn) -> (is_open, is_closed):
    is_open = latch(open_btn, close_btn)
    is_closed = not is_open

item "L# 4 Chip with 2 outputs"
input open_btn, close_btn
output opened, closed
d = door(open_btn, close_btn)
opened = d.is_open
closed = d.is_closed
```

### L# 5 Sequence A-B-C

```python
# Turns on output a, then b, then c, one second each, forever.
item "L# 5 Sequence A-B-C"
output a, b, c
s = sequence:
    A: wait 1
    B: wait 1
    C: wait 1
    loop
a = s.A
b = s.B
c = s.C
```

### L# 6 Counter 3 presses

```python
# Turns on after 'press' has turned on 3 times; 'reset' starts over.
item "L# 6 Counter 3 presses"
input press, reset
output done
done = counter(3, press, reset)
```

## What's checked against real data, and what's a guess

Checked against real PS4 data (a game-saved LBP3 logic plan, a game-saved LBP3 microchip gadget, and "The Creator's Toolkit" community logic pack, LBP2-era data in a PS4 mod), field by field where the revision matches (`tests/LSharpTest.java` does this when given the files; none of them is in the repo):

- Plan GUIDs of Microchip, AND, OR, NOT, Timer, Counter, Selector, Tag Sensor, Tag and Always On.
- How wires are stored (on the source part's output, a target thing and port), microchip ports (port 0 is the chip's on/off input, chip input k is port k+1, the board's outputs feed the inputs inward, parts reach an output port by targeting the board), parts on a board (no position of their own, placed by the microchip's component list).
- Gate input counts, timer frames, counter target and selector output count (all in `bulletsRequired`), timer reset on port 1 and the self-resetting timer pattern, the selected selector output, Always On settings, chip names in the microchip, empty gate names.
- Part sizes and spacing, the grid, board size; the standalone microchip plan layout (group, creator, inventory details) and the PS4 plan revision.
- There are no wire colour or wire bend fields in the format: wires are straight.

**Confirmed in game** (PS4, December 2026): all 6 example items in `lsharp-tests.mod` work. The first test showed L#'s timers counting down; they now use the Timer's Input Action **Start Counting Forwards** (switch `behavior` value 2, direction +1) instead of value 3 (Start Counting Backwards). This applies to every timer L# writes: `timer`/`wait`, the self-resetting blink, and sequence `wait` steps.

Not verified yet (please report what happens in game):

- **XOR**: no real XOR gate in the reference data; its plan GUID is unknown, so it's written without one. Avoid `xor` until it's confirmed (`(a or b) and not (a and b)` does the same with verified parts).
- Counter port 1 = reset (assumed) and how named ports display.

## Roadmap

- Outputs that drive things directly: emitters, movers, lights, sound, and buttons/controller inputs as `input` sources.
- Analog signals and comparisons (`speed > 0.5`), battery/value parts, and counter/timer modes (count down, speed scale).
- Naming gates in game, verified XOR, randomiser, and more sensors.
- Import: read an existing microchip back into L# text.
- Editor: auto-complete, rename, and dragging parts in the preview.

Wire colours can't be added: the save format has no field for them.
