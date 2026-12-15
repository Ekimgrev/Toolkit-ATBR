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
            """)
    );
}
