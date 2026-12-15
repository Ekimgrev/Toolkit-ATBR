package toolkit.lsharp;

import java.util.List;

/** The built-in example scripts (Examples menu, LSHARP.md and the combined test mod). */
public final class Examples
{
    public record Example(String title, String source) { }

    private Examples() { }

    public static final List<Example> ALL = List.of(
        new Example("L# 1 AND gate lamp", """
            # The lamp is on only while both inputs are on.
            # Wire two buttons to the chip's inputs and a light to its output.
            item "L# 1 AND gate lamp"
            input a, b
            output lamp
            lamp = a and b
            """),
        new Example("L# 2 Timer blink", """
            # Blinks forever: wire the output to a light.
            # The timer runs from 'on' and resets itself, so 'tick' is a short pulse
            # every second; the toggle flips the light on each pulse.
            item "L# 2 Timer blink"
            output light
            tick = timer(1, on, tick)
            light = toggle(tick)
            """),
        new Example("L# 3 Toggle", """
            # Press once for on, press again for off.
            item "L# 3 Toggle"
            input press
            output state
            state = toggle(press)
            """),
        new Example("L# 4 Chip with 2 outputs", """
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
            """),
        new Example("L# 5 Sequence A-B-C", """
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
            """),
        new Example("L# 6 Counter 3 presses", """
            # Turns on after 'press' has turned on 3 times; 'reset' starts over.
            item "L# 6 Counter 3 presses"
            input press, reset
            output done
            done = counter(3, press, reset)
            """),
        new Example("L# 7 Randomizer", """
            # Lights one of three outputs at random: each stays on 1 second, then
            # all are off for half a second. Wire lights to a, b and c.
            output a, b, c
            r = random(3, 1, 0.5)
            a = r.out0
            b = r.out1
            c = r.out2
            item "L# 7 Randomizer"
            """),
        new Example("L# 8 Analog add", """
            # Adds two analog signals (eg. two batteries or controller sticks).
            # The result goes from -100% to 100%.
            input a, b
            output sum
            sum = a + b
            item "L# 8 Analog add"
            """),
        new Example("L# 9 Analog subtract and reverse", """
            # diff = a minus b; back = a reversed (100% becomes -100%).
            input a, b
            output diff, back
            diff = a - b
            back = -a
            item "L# 9 Analog subtract and reverse"
            """),
        new Example("L# 10 Batteries", """
            # Constant analog signals: half power forwards and a quarter backwards.
            output half, quarter_back
            half = battery(50)
            quarter_back = battery(-25)
            item "L# 10 Batteries"
            """),
        new Example("L# 11 Min and max", """
            # LBP's AND gives the smallest input and OR the largest, for analog signals too.
            input a, b
            output low, high
            low = min(a, b)
            high = max(a, b)
            item "L# 11 Min and max"
            """),
        new Example("L# 12 Splitter", """
            # Splits a signal into its positive and negative parts,
            # eg. a stick into right and left.
            input stick
            output right, left
            s = split(stick)
            right = s.pos
            left = s.neg
            item "L# 12 Splitter"
            """),
        new Example("L# 13 Rotator", """
            # Spins the object the chip is on at 90 degrees a second while 'go' is on
            # (an analog signal scales the speed; a negative one spins it backwards).
            input go
            rotator(90, go)
            item "L# 13 Rotator"
            """),
        new Example("L# 14 Mover", """
            # Moves the object the chip is on 2 grid squares a second to the right
            # while 'go' is on (an analog signal scales the speed).
            input go
            mover(2, 0, go)
            item "L# 14 Mover"
            """),
        new Example("L# 15 Player sensor", """
            # On while a player is within 4 grid squares of the chip's object.
            output near
            near = proximity(4)
            item "L# 15 Player sensor"
            """),
        new Example("L# 16 XOR gate", """
            # On while exactly one of the inputs is on (the game's XOR gate).
            input a, b
            output one
            one = a xor b
            item "L# 16 XOR gate"
            """)
    );
}
